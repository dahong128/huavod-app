use std::collections::HashMap;
use std::sync::mpsc::{self, Receiver};
use std::sync::OnceLock;
use std::time::{Duration, Instant};

use gpui::{
    div, img, px, rgb, rgba, AppContext, Context, Entity, FocusHandle, Focusable,
    InteractiveElement, IntoElement, KeyDownEvent, MouseDownEvent, ObjectFit, ParentElement,
    Render, StatefulInteractiveElement, Styled, StyledImage, Subscription, Window,
    WindowControlArea,
};
use gpui_component::input::{Input, InputEvent, InputState};
use raw_window_handle::{HasWindowHandle, RawWindowHandle};
use tokio::runtime::Runtime;
use tokio::sync::oneshot;

use crate::api::HuavodApi;
use crate::history::HistoryStore;
use crate::image_cache::ImageCache;
use crate::models::{PagedList, PlaySource, Section, Vod, VodDetail};
use crate::mpv::{self, HostMouseEvent, MpvPlayer};
use crate::ui::cards::{
    poster_card, rank_card, wide_card, ACCENT_RED, BG_CARD, BG_CARD_HOVER, BG_DARK, BG_SURFACE,
    BORDER_SUBTLE, GOLD, POSTER_H, POSTER_W, TEXT_ERROR, TEXT_MUTED, TEXT_PRIMARY, TEXT_SECONDARY,
    WIDE_H, WIDE_W,
};

fn tokio_rt() -> &'static Runtime {
    static RT: OnceLock<Runtime> = OnceLock::new();
    RT.get_or_init(|| {
        tokio::runtime::Builder::new_multi_thread()
            .worker_threads(4)
            .enable_all()
            .build()
            .expect("failed to build tokio runtime")
    })
}

const TABS: &[(&str, Option<i32>)] = &[
    ("首页", None),
    ("电影", Some(1)),
    ("电视剧", Some(2)),
    ("综艺", Some(3)),
    ("动漫", Some(4)),
    ("短剧", Some(5)),
    ("纪录片", Some(42)),
    ("4K", Some(53)),
];

const SPEEDS: &[f64] = &[1.0, 1.25, 1.5, 2.0];

/// 播放页轮询间隔：同时驱动进度刷新、全屏鼠标唤醒与自动隐藏判定
const PLAYER_POLL_INTERVAL: Duration = Duration::from_millis(100);
/// 全屏播放时无交互多久后隐藏控制条与鼠标指针（YouTube / VLC / mpv OSC 等主流播放器的 3 秒惯例）
const FULLSCREEN_IDLE_HIDE: Duration = Duration::from_secs(3);
/// 全屏播放页顶栏高度（逻辑像素），与 `render_player` 布局及 mpv 子窗口留白共用
const CHROME_TOP_H: f32 = 48.0;
/// 全屏播放页底部控制条高度（逻辑像素）
const CHROME_BOTTOM_H: f32 = 76.0;

#[derive(Clone, Debug, PartialEq, Eq)]
enum Page {
    Home,
    Category(i32),
    Search,
    Detail(String),
    Player,
}

#[derive(Clone)]
enum LoadState<T> {
    Loading,
    Error(String),
    Ready(T),
}

#[derive(Clone)]
struct ListState {
    items: Vec<Vod>,
    page: usize,
    total_pages: usize,
    loading: bool,
    loading_more: bool,
    error: Option<String>,
    end_reached: bool,
}

impl Default for ListState {
    fn default() -> Self {
        Self {
            items: Vec::new(),
            page: 0,
            total_pages: 1,
            loading: false,
            loading_more: false,
            error: None,
            end_reached: false,
        }
    }
}

#[derive(Clone, Debug)]
enum PlayerPhase {
    ResolvingConfig,
    AdWait {
        has_video: bool,
        remain_sec: u64,
        waiting_ad_end: bool,
    },
    Playing,
    Error(String),
}

#[derive(Clone)]
struct PlayerSession {
    vod_id: String,
    vod_title: String,
    vod_poster: Option<String>,
    sid: i32,
    nid: i32,
    ep_names: Vec<String>,
    ep_nids: Vec<i32>,
    display_name: String,
    phase: PlayerPhase,
    generation: u64,
    time_pos: f64,
    duration: f64,
    paused: bool,
    speed_idx: usize,
    volume: f64,
    muted: bool,
    controls_visible: bool,
    /// 最近一次用户交互（鼠标移动 / 点击 / 滚轮 / 按键）的时间，用于全屏自动隐藏
    last_activity: Instant,
    resume_pending: Option<f64>,
    notice: Option<(String, Instant)>,
    last_pos_save: Instant,
    progress_width_px: f32,
    /// 最近一次绘制时的窗口缩放因子，供无窗口引用的轮询逻辑做逻辑像素换算
    viewport_scale: f32,
}

impl PlayerSession {
    fn current_ep_name(&self) -> String {
        self.ep_nids
            .iter()
            .position(|&n| n == self.nid)
            .and_then(|i| self.ep_names.get(i))
            .cloned()
            .unwrap_or_else(|| format!("第{}集", self.nid))
    }

    fn is_ad_locked(&self) -> bool {
        matches!(self.phase, PlayerPhase::AdWait { .. })
    }

    /// 是否应显示播放页顶栏与底部控制条。
    /// 窗口模式下常显；全屏模式下由交互唤醒、贴片广告期间强制显示、出错时强制显示以便重试 / 返回。
    fn chrome_visible(&self, is_fullscreen: bool) -> bool {
        !is_fullscreen
            || self.controls_visible
            || self.is_ad_locked()
            || matches!(self.phase, PlayerPhase::Error(_))
    }

    /// 记录一次用户交互：显示控制条并重新开始自动隐藏计时
    fn wake_controls(&mut self) {
        self.controls_visible = true;
        self.last_activity = Instant::now();
    }
}

struct PendingAdState {
    start_at: Instant,
    wait_ms: u64,
    has_video: bool,
    resolved_url: Option<Result<String, String>>,
    ad_ended: bool,
}

pub struct HuavodApp {
    page: Page,
    prev_page_before_detail: Page,
    selected_tab: usize,
    search_input: Entity<InputState>,
    search_query: String,
    _input_sub: Subscription,

    home_state: LoadState<Vec<Section>>,
    category_states: HashMap<i32, ListState>,
    search_state: ListState,
    detail_state: LoadState<VodDetail>,
    detail_source_idx: usize,
    detail_reversed: bool,

    history: HistoryStore,
    images: ImageCache,

    mpv: Option<MpvPlayer>,
    mpv_mouse_rx: Option<Receiver<HostMouseEvent>>,
    mpv_init_error: Option<String>,
    player: Option<PlayerSession>,
    pending_ad: Option<PendingAdState>,
    player_focus: FocusHandle,
    polling_active: bool,
    is_fullscreen: bool,
    /// 上一轮轮询时的鼠标客户区坐标，用于检测移动并唤醒全屏控制条 / 指针
    last_cursor_pos: Option<(i32, i32)>,
    /// 双击 mpv 子窗口触发的全屏切换请求，在下一帧拿到 `Window` 后执行
    pending_fullscreen_toggle: bool,
}

impl HuavodApp {
    pub fn new(window: &mut Window, cx: &mut Context<Self>) -> Self {
        let search_input = cx.new(|cx| InputState::new(window, cx).placeholder("搜索片名、演员..."));
        let _input_sub = cx.subscribe(&search_input, |this, state, event: &InputEvent, cx| {
            if matches!(event, InputEvent::PressEnter { .. }) {
                let q = state.read(cx).value().to_string();
                this.submit_search(q, cx);
            }
        });

        let mut app = Self {
            page: Page::Home,
            prev_page_before_detail: Page::Home,
            selected_tab: 0,
            search_input,
            search_query: String::new(),
            _input_sub,
            home_state: LoadState::Loading,
            category_states: HashMap::new(),
            search_state: ListState::default(),
            detail_state: LoadState::Loading,
            detail_source_idx: 0,
            detail_reversed: false,
            history: HistoryStore::load(),
            images: ImageCache::new(),
            mpv: None,
            mpv_mouse_rx: None,
            mpv_init_error: None,
            player: None,
            pending_ad: None,
            player_focus: cx.focus_handle(),
            polling_active: false,
            is_fullscreen: false,
            last_cursor_pos: None,
            pending_fullscreen_toggle: false,
        };

        app.load_home(cx);
        app
    }

    fn ensure_image(&self, url: &str, w: u32, h: u32, cx: &mut Context<Self>) {
        if !self.images.request_load(url, w, h) {
            return;
        }
        let cache = self.images.clone();
        let url_owned = url.to_string();
        let (tx, rx) = oneshot::channel();
        tokio_rt().spawn(async move {
            let res = cache.fetch_and_store(url_owned, w, h).await;
            let _ = tx.send(res.is_some());
        });
        cx.spawn(async move |this, cx| {
            if let Ok(true) = rx.await {
                let _ = this.update(cx, |_, cx| {
                    cx.notify();
                });
            }
        })
        .detach();
    }

    fn load_home(&mut self, cx: &mut Context<Self>) {
        self.home_state = LoadState::Loading;
        cx.notify();
        let (tx, rx) = oneshot::channel();
        tokio_rt().spawn(async move {
            let res = HuavodApi::global().home().await.map_err(|e| e.to_string());
            let _ = tx.send(res);
        });
        cx.spawn(async move |this, cx| {
            if let Ok(res) = rx.await {
                let _ = this.update(cx, |app, cx| {
                    app.home_state = match res {
                        Ok(sections) if !sections.is_empty() => LoadState::Ready(sections),
                        Ok(_) => LoadState::Error("未解析到首页内容".to_string()),
                        Err(e) => LoadState::Error(e),
                    };
                    cx.notify();
                });
            }
        })
        .detach();
    }

    fn ensure_category(&mut self, type_id: i32, cx: &mut Context<Self>) {
        if let Some(st) = self.category_states.get(&type_id) {
            if !st.items.is_empty() || st.loading {
                return;
            }
        }
        self.load_category_page(type_id, 1, true, cx);
    }

    fn load_category_page(&mut self, type_id: i32, page: usize, reset: bool, cx: &mut Context<Self>) {
        let entry = self.category_states.entry(type_id).or_default();
        if reset {
            *entry = ListState {
                loading: true,
                ..Default::default()
            };
        } else {
            entry.loading_more = true;
            entry.error = None;
        }
        cx.notify();

        let (tx, rx) = oneshot::channel();
        tokio_rt().spawn(async move {
            let res = HuavodApi::global()
                .category(type_id, page)
                .await
                .map_err(|e| e.to_string());
            let _ = tx.send(res);
        });
        cx.spawn(async move |this, cx| {
            if let Ok(res) = rx.await {
                let _ = this.update(cx, |app, cx| {
                    app.apply_category_result(type_id, page, reset, res);
                    cx.notify();
                });
            }
        })
        .detach();
    }

    fn apply_category_result(
        &mut self,
        type_id: i32,
        page: usize,
        reset: bool,
        res: Result<PagedList, String>,
    ) {
        let entry = self.category_states.entry(type_id).or_default();
        entry.loading = false;
        entry.loading_more = false;
        match res {
            Ok(list) => {
                if reset {
                    entry.items = list.items;
                } else {
                    let existing: std::collections::HashSet<String> =
                        entry.items.iter().map(|v| v.id.clone()).collect();
                    for item in list.items {
                        if !existing.contains(&item.id) {
                            entry.items.push(item);
                        }
                    }
                }
                entry.page = page;
                entry.total_pages = list.total_pages.max(1);
                entry.end_reached = entry.items.is_empty() || page >= entry.total_pages;
                entry.error = None;
            }
            Err(e) => {
                entry.error = Some(e);
            }
        }
    }

    fn submit_search(&mut self, query: String, cx: &mut Context<Self>) {
        let q = query.trim().to_string();
        if q.is_empty() {
            return;
        }
        self.hide_mpv();
        self.search_query = q.clone();
        self.page = Page::Search;
        self.search_state = ListState {
            loading: true,
            ..Default::default()
        };
        cx.notify();
        self.load_search_page(q, 1, true, cx);
    }

    fn load_search_page(&mut self, query: String, page: usize, reset: bool, cx: &mut Context<Self>) {
        if !reset {
            self.search_state.loading_more = true;
            self.search_state.error = None;
            cx.notify();
        }
        let expected = query.clone();
        let (tx, rx) = oneshot::channel();
        tokio_rt().spawn(async move {
            let res = HuavodApi::global()
                .search(&query, page)
                .await
                .map_err(|e| e.to_string());
            let _ = tx.send(res);
        });
        cx.spawn(async move |this, cx| {
            if let Ok(res) = rx.await {
                let _ = this.update(cx, |app, cx| {
                    if app.search_query != expected {
                        return;
                    }
                    let st = &mut app.search_state;
                    st.loading = false;
                    st.loading_more = false;
                    match res {
                        Ok(list) => {
                            let is_empty = list.items.is_empty();
                            if reset {
                                st.items = list.items;
                            } else {
                                let existing: std::collections::HashSet<String> =
                                    st.items.iter().map(|v| v.id.clone()).collect();
                                for item in list.items {
                                    if !existing.contains(&item.id) {
                                        st.items.push(item);
                                    }
                                }
                            }
                            st.page = page;
                            st.total_pages = list.total_pages.max(1);
                            st.end_reached = is_empty || page >= st.total_pages;
                            st.error = None;
                        }
                        Err(e) => {
                            st.error = Some(e);
                        }
                    }
                    cx.notify();
                });
            }
        })
        .detach();
    }

    fn open_detail(&mut self, id: String, cx: &mut Context<Self>) {
        self.hide_mpv();
        if !matches!(self.page, Page::Detail(_) | Page::Player) {
            self.prev_page_before_detail = self.page.clone();
        }
        self.page = Page::Detail(id.clone());
        self.detail_state = LoadState::Loading;
        self.detail_source_idx = 0;
        self.detail_reversed = false;
        cx.notify();

        let (tx, rx) = oneshot::channel();
        tokio_rt().spawn(async move {
            let res = HuavodApi::global().detail(&id).await.map_err(|e| e.to_string());
            let _ = tx.send(res);
        });
        cx.spawn(async move |this, cx| {
            if let Ok(res) = rx.await {
                let _ = this.update(cx, |app, cx| {
                    match res {
                        Ok(detail) => {
                            if let Some(h) = app.history.get(&detail.id) {
                                if let Some(idx) = detail
                                    .sources
                                    .iter()
                                    .position(|s| s.episodes.iter().any(|e| e.sid == h.sid))
                                {
                                    app.detail_source_idx = idx;
                                }
                            }
                            app.detail_state = LoadState::Ready(detail);
                        }
                        Err(e) => {
                            app.detail_state = LoadState::Error(e);
                        }
                    }
                    cx.notify();
                });
            }
        })
        .detach();
    }

    fn ensure_mpv(&mut self, window: &Window) -> Result<(), String> {
        if self.mpv.is_some() {
            return Ok(());
        }
        if let Some(ref err) = self.mpv_init_error {
            return Err(err.clone());
        }
        let handle = HasWindowHandle::window_handle(window).map_err(|e| e.to_string())?;
        let hwnd = match handle.as_raw() {
            RawWindowHandle::Win32(h) => h.hwnd.get(),
            _ => return Err("当前平台不是 Win32 窗口".to_string()),
        };
        let (tx, rx) = mpsc::channel();
        match MpvPlayer::new(hwnd, tx) {
            Ok(player) => {
                self.mpv = Some(player);
                self.mpv_mouse_rx = Some(rx);
                Ok(())
            }
            Err(e) => {
                let msg = e.to_string();
                self.mpv_init_error = Some(msg.clone());
                Err(msg)
            }
        }
    }

    fn hide_mpv(&mut self) {
        // 离开播放页时务必恢复系统鼠标指针，避免残留隐藏状态
        mpv::set_cursor_hidden(false);
        self.last_cursor_pos = None;
        self.pending_fullscreen_toggle = false;
        if let Some(ref mut mpv) = self.mpv {
            mpv.set_visible(false);
        }
    }

    /// 切换窗口全屏状态，并统一重置交互计时（进入 / 退出全屏都先展示控制条与指针）
    fn set_fullscreen(&mut self, fullscreen: bool, window: &mut Window, cx: &mut Context<Self>) {
        if self.is_fullscreen == fullscreen {
            return;
        }
        window.toggle_fullscreen();
        self.is_fullscreen = fullscreen;
        self.last_cursor_pos = None;
        self.pending_fullscreen_toggle = false;
        mpv::set_cursor_hidden(false);
        if let Some(ref mut sess) = self.player {
            sess.wake_controls();
        }
        cx.notify();
    }

    fn toggle_fullscreen(&mut self, window: &mut Window, cx: &mut Context<Self>) {
        let target = !self.is_fullscreen;
        self.set_fullscreen(target, window, cx);
    }

    fn player_chrome_visible(&self) -> bool {
        let fs = self.is_fullscreen;
        self.player
            .as_ref()
            .map(|sess| sess.chrome_visible(fs))
            .unwrap_or(false)
    }

    /// 播放器内发生用户交互（点击 / 滚轮 / 按键）：唤出控制条与鼠标指针并重置隐藏计时
    fn note_player_activity(&mut self, cx: &mut Context<Self>) {
        mpv::set_cursor_hidden(false);
        if let Some(ref mut sess) = self.player {
            sess.wake_controls();
        }
        cx.notify();
    }

    fn save_current_player_pos(&mut self) {
        if let Some(ref mut sess) = self.player {
            if !sess.is_ad_locked() && sess.time_pos > 1.0 {
                self.history
                    .save_pos(&sess.vod_id, sess.sid, sess.nid, sess.time_pos);
                sess.last_pos_save = Instant::now();
            }
        }
    }

    fn exit_player(&mut self, window: &mut Window, cx: &mut Context<Self>) {
        self.save_current_player_pos();
        if self.is_fullscreen {
            self.set_fullscreen(false, window, cx);
        }
        mpv::set_cursor_hidden(false);
        self.last_cursor_pos = None;
        self.pending_fullscreen_toggle = false;
        if let Some(ref mut mpv) = self.mpv {
            mpv.stop();
            mpv.set_visible(false);
        }
        self.pending_ad = None;
        let back_id = self.player.as_ref().map(|p| p.vod_id.clone());
        self.player = None;
        self.page = match back_id {
            Some(id) => Page::Detail(id),
            None => Page::Home,
        };
        cx.notify();
    }

    fn start_play(
        &mut self,
        vod_id: String,
        title: String,
        poster: Option<String>,
        sid: i32,
        nid: i32,
        source: &PlaySource,
        window: &mut Window,
        cx: &mut Context<Self>,
    ) {
        let ep_names: Vec<String> = source.episodes.iter().map(|e| e.name.clone()).collect();
        let ep_nids: Vec<i32> = source.episodes.iter().map(|e| e.nid).collect();
        let ep_name = ep_nids
            .iter()
            .position(|&n| n == nid)
            .and_then(|i| ep_names.get(i))
            .cloned()
            .unwrap_or_else(|| format!("第{nid}集"));

        self.history
            .save(&vod_id, &title, poster.as_deref(), sid, nid, &ep_name);

        let generation = self
            .player
            .as_ref()
            .map(|p| p.generation + 1)
            .unwrap_or(1);

        let session = PlayerSession {
            vod_id: vod_id.clone(),
            vod_title: title.clone(),
            vod_poster: poster,
            sid,
            nid,
            ep_names,
            ep_nids,
            display_name: format!("{title} - {ep_name}"),
            phase: PlayerPhase::ResolvingConfig,
            generation,
            time_pos: 0.0,
            duration: 0.0,
            paused: false,
            speed_idx: 0,
            volume: 100.0,
            muted: false,
            controls_visible: true,
            last_activity: Instant::now(),
            resume_pending: None,
            notice: None,
            last_pos_save: Instant::now(),
            progress_width_px: 800.0,
            viewport_scale: 1.0,
        };

        self.player = Some(session);
        self.pending_ad = None;
        self.page = Page::Player;
        self.last_cursor_pos = None;
        self.pending_fullscreen_toggle = false;
        mpv::set_cursor_hidden(false);
        self.player_focus.focus(window, cx);

        if let Err(err) = self.ensure_mpv(window) {
            if let Some(ref mut s) = self.player {
                s.phase = PlayerPhase::Error(err);
            }
            cx.notify();
            return;
        }
        if let Some(ref mut mpv) = self.mpv {
            mpv.stop();
            mpv.set_visible(false);
        }

        self.ensure_poll_loop(cx);
        self.begin_episode_resolve(generation, vod_id, sid, nid, cx);
        cx.notify();
    }

    fn retry_current_episode(&mut self, cx: &mut Context<Self>) {
        let Some((gen, vod_id, sid, nid)) = self.player.as_mut().map(|p| {
            p.generation += 1;
            p.phase = PlayerPhase::ResolvingConfig;
            p.wake_controls();
            (p.generation, p.vod_id.clone(), p.sid, p.nid)
        }) else {
            return;
        };
        self.pending_ad = None;
        if let Some(ref mut mpv) = self.mpv {
            mpv.stop();
            mpv.set_visible(false);
        }
        self.begin_episode_resolve(gen, vod_id, sid, nid, cx);
        cx.notify();
    }

    fn switch_episode(&mut self, target_nid: i32, cx: &mut Context<Self>) {
        self.save_current_player_pos();
        let Some((gen, vod_id, title, poster, sid, ep_name)) = self.player.as_mut().map(|p| {
            p.generation += 1;
            p.nid = target_nid;
            let name = p.current_ep_name();
            p.display_name = format!("{} - {name}", p.vod_title);
            p.phase = PlayerPhase::ResolvingConfig;
            p.time_pos = 0.0;
            p.duration = 0.0;
            p.paused = false;
            p.resume_pending = None;
            p.wake_controls();
            (
                p.generation,
                p.vod_id.clone(),
                p.vod_title.clone(),
                p.vod_poster.clone(),
                p.sid,
                name,
            )
        }) else {
            return;
        };
        self.history
            .save(&vod_id, &title, poster.as_deref(), sid, target_nid, &ep_name);
        self.pending_ad = None;
        if let Some(ref mut mpv) = self.mpv {
            mpv.stop();
            mpv.set_visible(false);
        }
        self.begin_episode_resolve(gen, vod_id, sid, target_nid, cx);
        cx.notify();
    }

    fn begin_episode_resolve(
        &mut self,
        generation: u64,
        vod_id: String,
        sid: i32,
        nid: i32,
        cx: &mut Context<Self>,
    ) {
        let (tx, rx) = oneshot::channel();
        tokio_rt().spawn(async move {
            let res = HuavodApi::global()
                .player_config(&vod_id, sid, nid)
                .await
                .map_err(|e| e.to_string());
            let _ = tx.send(res);
        });

        cx.spawn(async move |this, cx| {
            let Ok(res) = rx.await else { return };
            let _ = this.update(cx, |app, cx| {
                let Some(sess) = app.player.as_mut() else {
                    return;
                };
                if sess.generation != generation {
                    return;
                }
                match res {
                    Err(e) => {
                        sess.phase = PlayerPhase::Error(e);
                    }
                    Ok(cfg) => {
                        if !cfg.name.is_empty() {
                            sess.display_name = cfg.name;
                        }
                        if let Some(inline_url) = cfg.inline_url {
                            app.start_main_video(&inline_url);
                            return;
                        }
                        let Some(mt) = cfg.mt else {
                            sess.phase = PlayerPhase::Error("未获取到播放凭证".to_string());
                            return;
                        };
                        let wait_ms = if cfg.ad_duration_ms > 0 {
                            cfg.ad_duration_ms + 500
                        } else {
                            0
                        };
                        let has_video = cfg.preroll_url.is_some();
                        let ep_key = format!("{}-{}-{}", sess.vod_id, sess.sid, sess.nid);

                        if has_video || wait_ms > 0 {
                            if let Some(ref preroll_url) = cfg.preroll_url {
                                if let Some(ref mut mpv) = app.mpv {
                                    mpv.set_mute(false);
                                    mpv.set_volume(100.0);
                                    mpv.set_speed(1.0);
                                    if mpv.load_url(preroll_url).is_ok() {
                                        mpv.set_visible(true);
                                    }
                                }
                            }
                            let remain_sec = (wait_ms + 999) / 1000;
                            sess.phase = PlayerPhase::AdWait {
                                has_video,
                                remain_sec,
                                waiting_ad_end: false,
                            };
                            app.pending_ad = Some(PendingAdState {
                                start_at: Instant::now(),
                                wait_ms,
                                has_video,
                                resolved_url: None,
                                ad_ended: !has_video,
                            });
                            app.schedule_resolve_url(generation, mt, ep_key, wait_ms, cx);
                        } else {
                            app.schedule_resolve_url(generation, mt, ep_key, 0, cx);
                        }
                    }
                }
                cx.notify();
            });
        })
        .detach();
    }

    fn schedule_resolve_url(
        &mut self,
        generation: u64,
        mt: String,
        episode_key: String,
        wait_ms: u64,
        cx: &mut Context<Self>,
    ) {
        let (tx, rx) = oneshot::channel();
        tokio_rt().spawn(async move {
            if wait_ms > 0 {
                tokio::time::sleep(Duration::from_millis(wait_ms)).await;
            }
            let res = HuavodApi::global()
                .resolve_url(&mt, &episode_key)
                .await
                .map_err(|e| e.to_string());
            let _ = tx.send(res);
        });

        cx.spawn(async move |this, cx| {
            let Ok(res) = rx.await else { return };
            let _ = this.update(cx, |app, cx| {
                let Some(sess) = app.player.as_mut() else {
                    return;
                };
                if sess.generation != generation {
                    return;
                }
                if let Some(ref mut ad) = app.pending_ad {
                    ad.resolved_url = Some(res);
                    app.try_finish_ad();
                } else {
                    match res {
                        Ok(url) => app.start_main_video(&url),
                        Err(e) => sess.phase = PlayerPhase::Error(e),
                    }
                }
                cx.notify();
            });
        })
        .detach();
    }

    fn try_finish_ad(&mut self) {
        let Some(ad) = self.pending_ad.as_ref() else {
            return;
        };
        let elapsed_ms = ad.start_at.elapsed().as_millis() as u64;
        if elapsed_ms < ad.wait_ms {
            return;
        }
        let Some(resolved) = ad.resolved_url.clone() else {
            return;
        };
        if let Err(e) = resolved {
            self.pending_ad = None;
            if let Some(ref mut mpv) = self.mpv {
                mpv.stop();
                mpv.set_visible(false);
            }
            if let Some(ref mut sess) = self.player {
                sess.phase = PlayerPhase::Error(e);
            }
            return;
        }
        if ad.has_video && !ad.ad_ended {
            if let Some(ref mut sess) = self.player {
                sess.phase = PlayerPhase::AdWait {
                    has_video: true,
                    remain_sec: 0,
                    waiting_ad_end: true,
                };
            }
            return;
        }
        self.pending_ad = None;
        if let Ok(url) = resolved {
            self.start_main_video(&url);
        }
    }

    fn start_main_video(&mut self, url: &str) {
        let saved_pos = self
            .player
            .as_ref()
            .map(|p| self.history.get_pos(&p.vod_id, p.sid, p.nid))
            .unwrap_or(0.0);

        if let Some(ref mut sess) = self.player {
            let vol = sess.volume;
            let muted = sess.muted;
            let speed = SPEEDS[sess.speed_idx];
            if let Some(ref mut mpv) = self.mpv {
                mpv.set_volume(vol);
                mpv.set_mute(muted);
                mpv.set_speed(speed);
                if let Err(e) = mpv.load_url(url) {
                    sess.phase = PlayerPhase::Error(e.to_string());
                    return;
                }
                mpv.set_visible(true);
            }
            sess.phase = PlayerPhase::Playing;
            sess.time_pos = 0.0;
            sess.duration = 0.0;
            sess.paused = false;
            // 正片开始时短暂展示控制条，静置超时后在全屏下自动隐藏
            sess.wake_controls();
            sess.resume_pending = if saved_pos > 30.0 {
                Some(saved_pos)
            } else {
                None
            };
        }
    }

    fn ensure_poll_loop(&mut self, cx: &mut Context<Self>) {
        if self.polling_active {
            return;
        }
        self.polling_active = true;
        cx.spawn(async move |this, cx| {
            loop {
                cx.background_executor()
                    .timer(PLAYER_POLL_INTERVAL)
                    .await;
                let keep_going = this
                    .update(cx, |app, cx| {
                        if app.page != Page::Player {
                            app.polling_active = false;
                            return false;
                        }
                        app.poll_player_tick(cx);
                        true
                    })
                    .unwrap_or(false);
                if !keep_going {
                    break;
                }
            }
        })
        .detach();
    }

    fn poll_player_tick(&mut self, cx: &mut Context<Self>) {
        // Drain Win32 mouse events from video child HWND
        let mut mouse_events = Vec::new();
        if let Some(ref rx) = self.mpv_mouse_rx {
            while let Ok(ev) = rx.try_recv() {
                mouse_events.push(ev);
            }
        }
        for ev in mouse_events {
            let locked = self
                .player
                .as_ref()
                .map(PlayerSession::is_ad_locked)
                .unwrap_or(true);
            if locked {
                continue;
            }
            match ev {
                HostMouseEvent::Click => {
                    // 点击视频：先唤醒控制条 / 指针，再切换播放暂停
                    self.note_player_activity(cx);
                    if let Some(ref mpv) = self.mpv {
                        mpv.toggle_pause();
                    }
                }
                HostMouseEvent::DoubleClick => {
                    // 轮询里拿不到 Window，交给下一帧 render_player 执行真实的全屏切换
                    self.pending_fullscreen_toggle = true;
                    cx.notify();
                }
                HostMouseEvent::Wheel(delta) => {
                    self.note_player_activity(cx);
                    if let Some(ref mut s) = self.player {
                        let step = if delta > 0 { 5.0 } else { -5.0 };
                        s.volume = (s.volume + step).clamp(0.0, 130.0);
                        s.muted = false;
                        if let Some(ref mpv) = self.mpv {
                            mpv.set_mute(false);
                            mpv.set_volume(s.volume);
                        }
                    }
                }
            }
        }

        // Snapshot mpv state
        let snap = self.mpv.as_ref().map(MpvPlayer::snapshot_state);

        // Update ad countdown
        if self.pending_ad.is_some() {
            let mut should_try_finish = false;
            if let Some(ref mut ad) = self.pending_ad {
                if let Some(ref st) = snap {
                    if st.eof_reached {
                        ad.ad_ended = true;
                    }
                }
                let elapsed_ms = ad.start_at.elapsed().as_millis() as u64;
                let remain_sec = if elapsed_ms >= ad.wait_ms {
                    0
                } else {
                    (ad.wait_ms - elapsed_ms + 999) / 1000
                };
                let has_video = ad.has_video;
                let waiting_ad_end = elapsed_ms >= ad.wait_ms && has_video && !ad.ad_ended;
                if let Some(ref mut sess) = self.player {
                    sess.phase = PlayerPhase::AdWait {
                        has_video,
                        remain_sec,
                        waiting_ad_end,
                    };
                }
                if elapsed_ms >= ad.wait_ms {
                    should_try_finish = true;
                }
            }
            if should_try_finish {
                self.try_finish_ad();
            }
            self.tick_fullscreen_activity(cx);
            cx.notify();
            return;
        }

        // Update main video state
        let mut next_ep: Option<i32> = None;
        let mut save_info: Option<(String, i32, i32, f64)> = None;
        if let (Some(st), Some(sess)) = (snap, self.player.as_mut()) {
            if matches!(sess.phase, PlayerPhase::Playing) {
                sess.time_pos = st.time_pos;
                sess.duration = st.duration;
                sess.paused = st.paused;

                // Resume position once duration is known
                if let Some(target) = sess.resume_pending {
                    if st.duration > 90.0 {
                        sess.resume_pending = None;
                        if target < st.duration - 60.0 {
                            if let Some(ref mpv) = self.mpv {
                                mpv.seek_absolute(target);
                            }
                            sess.notice = Some((
                                format!("已从 {} 继续", format_time(target)),
                                Instant::now(),
                            ));
                        }
                    }
                }

                // Clear notice after 3s
                if let Some((_, at)) = sess.notice {
                    if at.elapsed() > Duration::from_secs(3) {
                        sess.notice = None;
                    }
                }

                // Save position every 10s
                if sess.last_pos_save.elapsed() >= Duration::from_secs(10) && st.time_pos > 1.0 {
                    sess.last_pos_save = Instant::now();
                    save_info = Some((sess.vod_id.clone(), sess.sid, sess.nid, st.time_pos));
                }

                // Auto-play next episode on EOF
                if st.eof_reached && st.duration > 10.0 {
                    if let Some(idx) = sess.ep_nids.iter().position(|&n| n == sess.nid) {
                        if idx + 1 < sess.ep_nids.len() {
                            next_ep = Some(sess.ep_nids[idx + 1]);
                            save_info = Some((sess.vod_id.clone(), sess.sid, sess.nid, 0.0));
                        }
                    }
                }
            }
        }
        if let Some((id, sid, nid, pos)) = save_info {
            self.history.save_pos(&id, sid, nid, pos);
        }
        if let Some(nid) = next_ep {
            self.switch_episode(nid, cx);
        }
        self.tick_fullscreen_activity(cx);
        cx.notify();
    }

    /// 全屏沉浸态的空闲检测（随播放轮询运行）：
    /// - 鼠标移动进入窗口 / 在窗口内移动 / 悬停在顶栏或底部控制条上 → 唤出控制条与指针并重置计时；
    /// - 静止达到 `FULLSCREEN_IDLE_HIDE` → 隐藏鼠标指针；正在播放时同时收起控制条；
    /// - 暂停、贴片广告、出错时保持控制条可见，仅自动隐藏指针。
    fn tick_fullscreen_activity(&mut self, cx: &mut Context<Self>) {
        if !self.is_fullscreen {
            self.last_cursor_pos = None;
            if mpv::is_cursor_hidden() {
                mpv::set_cursor_hidden(false);
            }
            return;
        }

        let cursor = self.mpv.as_ref().and_then(MpvPlayer::cursor_in_parent);
        let client = self.mpv.as_ref().and_then(MpvPlayer::parent_client_size);

        let mut moved = false;
        let mut over_chrome = false;
        if let (Some(pos), Some((cw, ch))) = (cursor, client) {
            let inside = pos.0 >= 0 && pos.1 >= 0 && pos.0 < cw && pos.1 < ch;
            if inside {
                moved = self.last_cursor_pos != Some(pos);
                self.last_cursor_pos = Some(pos);
                if !moved {
                    over_chrome = self.player.as_ref().is_some_and(|sess| {
                        if !sess.chrome_visible(true) {
                            return false;
                        }
                        let scale = sess.viewport_scale.max(0.1);
                        let logical_y = pos.1 as f32 / scale;
                        let logical_h = ch as f32 / scale;
                        point_over_chrome_band(logical_y, logical_h)
                    });
                }
            } else {
                // 指针离开窗口（如多显示器场景）时不视为交互，但仍继续走空闲隐藏计时
                self.last_cursor_pos = None;
            }
        }

        if moved || over_chrome {
            if mpv::is_cursor_hidden() {
                mpv::set_cursor_hidden(false);
            }
            if let Some(ref mut sess) = self.player {
                sess.wake_controls();
            }
            return;
        }

        let Some(sess) = self.player.as_mut() else {
            return;
        };
        if sess.last_activity.elapsed() < FULLSCREEN_IDLE_HIDE {
            return;
        }

        let keep_chrome = sess.is_ad_locked()
            || sess.paused
            || matches!(sess.phase, PlayerPhase::Error(_));
        if keep_chrome && !sess.controls_visible {
            sess.controls_visible = true;
            cx.notify();
        } else if !keep_chrome && sess.controls_visible {
            sess.controls_visible = false;
            cx.notify();
        }
        if !mpv::is_cursor_hidden() {
            mpv::set_cursor_hidden(true);
        }
    }

    fn sync_mpv_bounds(&mut self, window: &Window) {
        let show_chrome = self.player_chrome_visible();
        let Some(ref mut mpv) = self.mpv else {
            return;
        };
        let show = matches!(
            self.player.as_ref().map(|p| &p.phase),
            Some(PlayerPhase::Playing) | Some(PlayerPhase::AdWait { has_video: true, .. })
        ) && self.page == Page::Player;

        if !show {
            mpv.set_visible(false);
            return;
        }

        let vp = window.viewport_size();
        let scale = window.scale_factor();
        let top_px = if show_chrome { CHROME_TOP_H } else { 0.0 };
        let bottom_px = if show_chrome { CHROME_BOTTOM_H } else { 0.0 };

        let x = 0;
        let y = (top_px * scale) as i32;
        let w = (f32::from(vp.width) * scale).max(1.0) as i32;
        let h = ((f32::from(vp.height) - top_px - bottom_px) * scale).max(1.0) as i32;

        if let Some(ref mut sess) = self.player {
            sess.progress_width_px = (f32::from(vp.width) - 48.0).max(120.0);
            sess.viewport_scale = scale;
        }

        mpv.set_bounds(x, y, w, h);
        mpv.set_visible(true);
    }

    fn handle_player_key(
        &mut self,
        event: &KeyDownEvent,
        window: &mut Window,
        cx: &mut Context<Self>,
    ) {
        let key = event.keystroke.key.as_str();
        if key == "escape" {
            if self.is_fullscreen {
                // 退出全屏回到窗口模式：控制条与指针保持显示
                self.set_fullscreen(false, window, cx);
            } else {
                self.exit_player(window, cx);
            }
            return;
        }

        let Some(phase) = self.player.as_ref().map(|p| p.phase.clone()) else {
            return;
        };
        if matches!(phase, PlayerPhase::Error(_)) {
            if key == "enter" || key == "space" {
                self.retry_current_episode(cx);
                self.note_player_activity(cx);
            }
            return;
        }
        if self.player.as_ref().is_some_and(PlayerSession::is_ad_locked) {
            return;
        }

        match key {
            "space" => {
                if let Some(ref mpv) = self.mpv {
                    mpv.toggle_pause();
                }
            }
            "left" => {
                if let Some(ref mpv) = self.mpv {
                    mpv.seek_relative(-10.0);
                }
            }
            "right" => {
                if let Some(ref mpv) = self.mpv {
                    mpv.seek_relative(10.0);
                }
            }
            "up" | "down" => {
                let step = if key == "up" { 5.0 } else { -5.0 };
                if let Some(ref mut sess) = self.player {
                    sess.volume = (sess.volume + step).clamp(0.0, 130.0);
                    sess.muted = false;
                }
                if let Some(ref mpv) = self.mpv {
                    mpv.set_mute(false);
                    if let Some(ref sess) = self.player {
                        mpv.set_volume(sess.volume);
                    }
                }
            }
            "f" | "f11" => {
                // 进入全屏后先展示控制条与指针，空闲 3 秒再自动隐藏
                self.toggle_fullscreen(window, cx);
                return;
            }
            "m" => {
                if let Some(ref mut sess) = self.player {
                    sess.muted = !sess.muted;
                }
                if let Some(ref mpv) = self.mpv {
                    if let Some(ref sess) = self.player {
                        mpv.set_mute(sess.muted);
                    }
                }
            }
            _ => return,
        }
        self.note_player_activity(cx);
    }

    fn render_navbar(&mut self, window: &Window, _cx: &mut Context<Self>) -> impl IntoElement {
        let selected = self.selected_tab;
        let is_search_page = self.page == Page::Search;
        let is_maximized = window.is_maximized();

        div()
            .w_full()
            .h(px(54.))
            .flex_shrink_0()
            .pl(px(22.))
            .pr_0()
            .bg(rgb(BG_SURFACE))
            .border_b_1()
            .border_color(rgb(BORDER_SUBTLE))
            .flex()
            .items_center()
            .gap(px(16.))
            .child(
                div()
                    .id("nav-brand-drag")
                    .h_full()
                    .flex()
                    .items_center()
                    .flex_shrink_0()
                    .window_control_area(WindowControlArea::Drag)
                    .text_size(px(19.))
                    .text_color(rgb(ACCENT_RED))
                    .child("华视影院"),
            )
            .child(
                div().flex().items_center().gap(px(4.)).flex_shrink_0().children(
                    TABS.iter().enumerate().map(|(idx, (label, type_id))| {
                        let active = !is_search_page && idx == selected;
                        let type_id = *type_id;
                        div()
                            .id(("nav-tab", idx))
                            .px(px(13.))
                            .py(px(6.))
                            .rounded(px(15.))
                            .cursor_pointer()
                            .bg(if active {
                                rgb(ACCENT_RED)
                            } else {
                                rgba(0x00000000)
                            })
                            .hover(|s| {
                                if active {
                                    s
                                } else {
                                    s.bg(rgb(BG_CARD_HOVER))
                                }
                            })
                            .text_size(px(14.))
                            .text_color(if active {
                                rgb(TEXT_PRIMARY)
                            } else {
                                rgb(TEXT_SECONDARY)
                            })
                            .on_click(_cx.listener(move |this, _, _, cx| {
                                this.hide_mpv();
                                this.selected_tab = idx;
                                match type_id {
                                    None => {
                                        this.page = Page::Home;
                                    }
                                    Some(tid) => {
                                        this.page = Page::Category(tid);
                                        this.ensure_category(tid, cx);
                                    }
                                }
                                cx.notify();
                            }))
                            .child(*label)
                    }),
                ),
            )
            .child(
                div()
                    .id("nav-drag-spacer")
                    .flex_1()
                    .min_w(px(16.))
                    .h_full()
                    .window_control_area(WindowControlArea::Drag),
            )
            .child(
                div()
                    .flex()
                    .items_center()
                    .gap(px(8.))
                    .flex_shrink_0()
                    .pr(px(6.))
                    .child(div().w(px(210.)).child(Input::new(&self.search_input)))
                    .child(
                        div()
                            .id("nav-search-btn")
                            .px(px(14.))
                            .py(px(6.))
                            .rounded(px(6.))
                            .bg(rgb(BG_CARD))
                            .hover(|s| s.bg(rgb(ACCENT_RED)))
                            .cursor_pointer()
                            .text_size(px(14.))
                            .text_color(rgb(TEXT_PRIMARY))
                            .on_click(_cx.listener(|this, _, _, cx| {
                                let q = this.search_input.read(cx).value().to_string();
                                this.submit_search(q, cx);
                            }))
                            .child("搜索"),
                    ),
            )
            .child(render_window_controls(is_maximized))
    }

    fn render_home(&mut self, cx: &mut Context<Self>) -> impl IntoElement {
        let state = self.home_state.clone();
        match state {
            LoadState::Loading => div()
                .flex_1()
                .flex()
                .items_center()
                .justify_center()
                .text_color(rgb(TEXT_SECONDARY))
                .child("加载中...")
                .into_any_element(),
            LoadState::Error(msg) => self.render_error_box(msg, cx, |this, cx| {
                this.load_home(cx);
            }),
            LoadState::Ready(sections) => {
                let history = self.history.list();
                let mut rows = Vec::new();

                if !history.is_empty() {
                    let h_vods: Vec<Vod> = history
                        .into_iter()
                        .map(|h| Vod {
                            id: h.id,
                            title: h.title,
                            poster: h.poster,
                            remark: (!h.ep_name.is_empty()).then_some(h.ep_name),
                        })
                        .collect();
                    rows.push(self.render_section_row("继续观看", &h_vods, false, "sec-history", cx));
                }

                for (s_idx, sec) in sections.iter().enumerate() {
                    let row_key = format!("sec-{s_idx}");
                    rows.push(self.render_section_row(&sec.title, &sec.items, sec.wide, &row_key, cx));
                }

                div()
                    .id("home-scroll")
                    .flex_1()
                    .overflow_y_scroll()
                    .px(px(28.))
                    .py(px(20.))
                    .flex()
                    .flex_col()
                    .gap(px(24.))
                    .children(rows)
                    .into_any_element()
            }
        }
    }

    fn render_section_row(
        &self,
        title: &str,
        items: &[Vod],
        wide: bool,
        row_key: &str,
        cx: &mut Context<Self>,
    ) -> gpui::Div {
        let is_rank = !wide && items.iter().all(|v| v.poster.is_none());

        let cards: Vec<gpui::AnyElement> = items
            .iter()
            .enumerate()
            .map(|(i, vod)| {
                let vod_id = vod.id.clone();
                let card_id = format!("{row_key}-{i}");
                if wide {
                    let img_opt = vod.poster.as_deref().and_then(|u| {
                        let cached = self.images.get_cached(u, WIDE_W, WIDE_H);
                        if cached.is_none() {
                            self.ensure_image(u, WIDE_W, WIDE_H, cx);
                        }
                        cached
                    });
                    wide_card(card_id, vod, img_opt)
                        .on_click(cx.listener(move |this, _, _, cx| {
                            this.open_detail(vod_id.clone(), cx);
                        }))
                        .into_any_element()
                } else if is_rank {
                    rank_card(card_id, i + 1, vod)
                        .on_click(cx.listener(move |this, _, _, cx| {
                            this.open_detail(vod_id.clone(), cx);
                        }))
                        .into_any_element()
                } else {
                    let img_opt = vod.poster.as_deref().and_then(|u| {
                        let cached = self.images.get_cached(u, POSTER_W, POSTER_H);
                        if cached.is_none() {
                            self.ensure_image(u, POSTER_W, POSTER_H, cx);
                        }
                        cached
                    });
                    poster_card(card_id, vod, img_opt)
                        .on_click(cx.listener(move |this, _, _, cx| {
                            this.open_detail(vod_id.clone(), cx);
                        }))
                        .into_any_element()
                }
            })
            .collect();

        let scroll_id = format!("{row_key}-scroll");
        div()
            .w_full()
            .flex()
            .flex_col()
            .gap(px(10.))
            .child(
                div()
                    .text_size(px(18.))
                    .text_color(rgb(TEXT_PRIMARY))
                    .child(title.to_string()),
            )
            .child(
                div()
                    .id(scroll_id)
                    .w_full()
                    .overflow_x_scroll()
                    .pb(px(6.))
                    .flex()
                    .flex_row()
                    .gap(px(14.))
                    .children(cards),
            )
    }

    fn render_grid_page(
        &self,
        title: String,
        st: ListState,
        key_prefix: &'static str,
        on_retry: impl Fn(&mut Self, &mut Context<Self>) + 'static,
        on_load_more: impl Fn(&mut Self, &mut Context<Self>) + 'static,
        cx: &mut Context<Self>,
    ) -> gpui::AnyElement {
        if st.loading && st.items.is_empty() {
            return div()
                .flex_1()
                .flex()
                .items_center()
                .justify_center()
                .text_color(rgb(TEXT_SECONDARY))
                .child("加载中...")
                .into_any_element();
        }
        if let Some(err) = st.error.clone().filter(|_| st.items.is_empty()) {
            return self.render_error_box(err, cx, on_retry);
        }
        if st.items.is_empty() {
            return div()
                .flex_1()
                .flex()
                .items_center()
                .justify_center()
                .text_color(rgb(TEXT_MUTED))
                .child("暂无内容")
                .into_any_element();
        }

        let cards: Vec<_> = st
            .items
            .iter()
            .enumerate()
            .map(|(i, vod)| {
                let vod_id = vod.id.clone();
                let img_opt = vod.poster.as_deref().and_then(|u| {
                    let cached = self.images.get_cached(u, POSTER_W, POSTER_H);
                    if cached.is_none() {
                        self.ensure_image(u, POSTER_W, POSTER_H, cx);
                    }
                    cached
                });
                poster_card(format!("{key_prefix}-{i}"), vod, img_opt).on_click(cx.listener(
                    move |this, _, _, cx| {
                        this.open_detail(vod_id.clone(), cx);
                    },
                ))
            })
            .collect();

        let footer_text = if st.loading_more {
            "正在加载更多...".to_string()
        } else if st.end_reached {
            format!("已加载全部（第 {}/{} 页，共 {} 条）", st.page, st.total_pages, st.items.len())
        } else {
            format!("加载更多（第 {}/{} 页）", st.page, st.total_pages)
        };

        div()
            .id(format!("{key_prefix}-scroll"))
            .flex_1()
            .overflow_y_scroll()
            .px(px(28.))
            .py(px(20.))
            .flex()
            .flex_col()
            .gap(px(18.))
            .child(
                div()
                    .text_size(px(18.))
                    .text_color(rgb(TEXT_PRIMARY))
                    .child(title),
            )
            .child(
                div()
                    .w_full()
                    .flex()
                    .flex_wrap()
                    .gap(px(16.))
                    .children(cards),
            )
            .child(
                div()
                    .w_full()
                    .py(px(12.))
                    .flex()
                    .items_center()
                    .justify_center()
                    .child(
                        div()
                            .id(format!("{key_prefix}-more"))
                            .px(px(22.))
                            .py(px(10.))
                            .rounded(px(8.))
                            .bg(rgb(BG_CARD))
                            .when(!st.end_reached && !st.loading_more, |d| {
                                d.cursor_pointer()
                                    .hover(|s| s.bg(rgb(ACCENT_RED)))
                                    .on_click(cx.listener(move |this, _, _, cx| {
                                        on_load_more(this, cx);
                                    }))
                            })
                            .text_size(px(14.))
                            .text_color(rgb(TEXT_SECONDARY))
                            .child(footer_text),
                    ),
            )
            .into_any_element()
    }

    fn render_detail(&self, id: String, cx: &mut Context<Self>) -> impl IntoElement {
        match self.detail_state.clone() {
            LoadState::Loading => div()
                .flex_1()
                .flex()
                .items_center()
                .justify_center()
                .text_color(rgb(TEXT_SECONDARY))
                .child("加载详情中...")
                .into_any_element(),
            LoadState::Error(msg) => self.render_error_box(msg, cx, move |this, cx| {
                this.open_detail(id.clone(), cx);
            }),
            LoadState::Ready(detail) => {
                let history = self.history.get(&detail.id);
                let poster_img = detail.poster.as_deref().and_then(|u| {
                    let cached = self.images.get_cached(u, POSTER_W, POSTER_H);
                    if cached.is_none() {
                        self.ensure_image(u, POSTER_W, POSTER_H, cx);
                    }
                    cached
                });

                let selected_src_idx = self
                    .detail_source_idx
                    .min(detail.sources.len().saturating_sub(1));
                let current_src = detail.sources.get(selected_src_idx).cloned();
                let mut eps = current_src
                    .as_ref()
                    .map(|s| s.episodes.clone())
                    .unwrap_or_default();
                if self.detail_reversed {
                    eps.reverse();
                }

                let resume_target = history
                    .as_ref()
                    .and_then(|h| {
                        detail.sources.iter().find_map(|s| {
                            s.episodes
                                .iter()
                                .find(|e| e.sid == h.sid && e.nid == h.nid)
                                .map(|e| (s.clone(), e.clone()))
                        })
                    })
                    .or_else(|| {
                        let s = detail.sources.first()?.clone();
                        let e = s.episodes.first()?.clone();
                        Some((s, e))
                    });

                let play_label = match (&history, &resume_target) {
                    (Some(h), Some(_)) if !h.ep_name.is_empty() => {
                        format!("▶ 继续播放 · {}", h.ep_name)
                    }
                    _ => "▶ 播放第一集".to_string(),
                };

                let detail_for_play = detail.clone();
                let reversed = self.detail_reversed;

                div()
                    .id("detail-scroll")
                    .flex_1()
                    .overflow_y_scroll()
                    .px(px(32.))
                    .py(px(20.))
                    .flex()
                    .flex_col()
                    .gap(px(20.))
                    .child(
                        div()
                            .id("detail-back")
                            .self_start()
                            .px(px(14.))
                            .py(px(6.))
                            .rounded(px(6.))
                            .bg(rgb(BG_CARD))
                            .hover(|s| s.bg(rgb(BG_CARD_HOVER)))
                            .cursor_pointer()
                            .text_size(px(14.))
                            .text_color(rgb(TEXT_PRIMARY))
                            .on_click(cx.listener(|this, _, _, cx| {
                                this.page = this.prev_page_before_detail.clone();
                                cx.notify();
                            }))
                            .child("← 返回"),
                    )
                    .child(
                        div()
                            .flex()
                            .flex_row()
                            .gap(px(28.))
                            .child(
                                div()
                                    .w(px(200.))
                                    .h(px(290.))
                                    .flex_shrink_0()
                                    .rounded(px(10.))
                                    .overflow_hidden()
                                    .bg(rgb(BG_CARD))
                                    .child(if let Some(p) = poster_img {
                                        img(p)
                                            .size_full()
                                            .object_fit(ObjectFit::Cover)
                                            .into_any_element()
                                    } else {
                                        div().size_full().into_any_element()
                                    }),
                            )
                            .child(
                                div()
                                    .flex_1()
                                    .flex()
                                    .flex_col()
                                    .gap(px(10.))
                                    .child(
                                        div()
                                            .flex()
                                            .items_center()
                                            .gap(px(12.))
                                            .child(
                                                div()
                                                    .text_size(px(28.))
                                                    .text_color(rgb(TEXT_PRIMARY))
                                                    .child(detail.title.clone()),
                                            )
                                            .when_some(detail.score.clone(), |el, score| {
                                                el.child(
                                                    div()
                                                        .text_size(px(18.))
                                                        .text_color(rgb(GOLD))
                                                        .child(format!("★ {score}")),
                                                )
                                            }),
                                    )
                                    .children(detail.info_lines.iter().take(4).map(|line| {
                                        div()
                                            .text_size(px(14.))
                                            .text_color(rgb(TEXT_SECONDARY))
                                            .child(line.clone())
                                    }))
                                    .when_some(detail.desc.clone(), |el, desc| {
                                        el.child(
                                            div()
                                                .pt(px(4.))
                                                .text_size(px(14.))
                                                .text_color(rgb(TEXT_MUTED))
                                                .child(desc),
                                        )
                                    })
                                    .child(
                                        div()
                                            .pt(px(10.))
                                            .flex()
                                            .items_center()
                                            .gap(px(12.))
                                            .child(
                                                div()
                                                    .id("detail-play-btn")
                                                    .px(px(22.))
                                                    .py(px(10.))
                                                    .rounded(px(8.))
                                                    .bg(rgb(ACCENT_RED))
                                                    .hover(|s| s.opacity(0.9))
                                                    .cursor_pointer()
                                                    .text_size(px(15.))
                                                    .text_color(rgb(TEXT_PRIMARY))
                                                    .on_click(cx.listener(
                                                        move |this, _, window, cx| {
                                                            if let Some((ref src, ref ep)) =
                                                                resume_target
                                                            {
                                                                this.start_play(
                                                                    detail_for_play.id.clone(),
                                                                    detail_for_play.title.clone(),
                                                                    detail_for_play.poster.clone(),
                                                                    ep.sid,
                                                                    ep.nid,
                                                                    src,
                                                                    window,
                                                                    cx,
                                                                );
                                                            }
                                                        },
                                                    ))
                                                    .child(play_label),
                                            )
                                            .child(
                                                div()
                                                    .id("detail-sort-btn")
                                                    .px(px(16.))
                                                    .py(px(10.))
                                                    .rounded(px(8.))
                                                    .bg(rgb(BG_CARD))
                                                    .hover(|s| s.bg(rgb(BG_CARD_HOVER)))
                                                    .cursor_pointer()
                                                    .text_size(px(14.))
                                                    .text_color(rgb(TEXT_SECONDARY))
                                                    .on_click(cx.listener(|this, _, _, cx| {
                                                        this.detail_reversed =
                                                            !this.detail_reversed;
                                                        cx.notify();
                                                    }))
                                                    .child(if reversed {
                                                        "正序"
                                                    } else {
                                                        "倒序"
                                                    }),
                                            ),
                                    ),
                            ),
                    )
                    .child(
                        div()
                            .flex()
                            .flex_wrap()
                            .gap(px(10.))
                            .children(detail.sources.iter().enumerate().map(|(idx, src)| {
                                let active = idx == selected_src_idx;
                                div()
                                    .id(("src-chip", idx))
                                    .px(px(14.))
                                    .py(px(7.))
                                    .rounded(px(16.))
                                    .cursor_pointer()
                                    .border_1()
                                    .border_color(if active {
                                        rgb(ACCENT_RED)
                                    } else {
                                        rgb(BORDER_SUBTLE)
                                    })
                                    .bg(if active {
                                        rgb(0x3A161A)
                                    } else {
                                        rgb(BG_CARD)
                                    })
                                    .text_size(px(13.))
                                    .text_color(if active {
                                        rgb(TEXT_PRIMARY)
                                    } else {
                                        rgb(TEXT_SECONDARY)
                                    })
                                    .on_click(cx.listener(move |this, _, _, cx| {
                                        this.detail_source_idx = idx;
                                        cx.notify();
                                    }))
                                    .child(format!("{} ({})", src.name, src.episodes.len()))
                            })),
                    )
                    .child(
                        div().flex().flex_wrap().gap(px(10.)).children(
                            eps.into_iter().enumerate().map(|(i, ep)| {
                                let d = detail.clone();
                                let src = current_src.clone();
                                div()
                                    .id(("ep-btn", i))
                                    .min_w(px(110.))
                                    .max_w(px(260.))
                                    .px(px(14.))
                                    .py(px(9.))
                                    .rounded(px(8.))
                                    .bg(rgb(BG_CARD))
                                    .hover(|s| s.bg(rgb(ACCENT_RED)))
                                    .cursor_pointer()
                                    .text_size(px(13.))
                                    .text_color(rgb(TEXT_PRIMARY))
                                    .truncate()
                                    .on_click(cx.listener(move |this, _, window, cx| {
                                        if let Some(ref s) = src {
                                            this.start_play(
                                                d.id.clone(),
                                                d.title.clone(),
                                                d.poster.clone(),
                                                ep.sid,
                                                ep.nid,
                                                s,
                                                window,
                                                cx,
                                            );
                                        }
                                    }))
                                    .child(ep.name)
                            }),
                        ),
                    )
                    .into_any_element()
            }
        }
    }

    fn render_player(&mut self, window: &mut Window, cx: &mut Context<Self>) -> impl IntoElement {
        // 双击 mpv 画面触发的全屏切换请求在此落地（轮询阶段没有 Window 句柄）
        if self.pending_fullscreen_toggle {
            self.pending_fullscreen_toggle = false;
            self.toggle_fullscreen(window, cx);
        }
        self.sync_mpv_bounds(window);

        let Some(sess) = self.player.as_ref() else {
            return div().size_full().bg(rgb(0x000000)).into_any_element();
        };

        let display_name = sess.display_name.clone();
        let phase = sess.phase.clone();
        let is_ad = sess.is_ad_locked();
        let time_pos = sess.time_pos;
        let duration = sess.duration;
        let paused = sess.paused;
        let speed = SPEEDS[sess.speed_idx];
        let volume = sess.volume;
        let muted = sess.muted;
        let notice = sess.notice.as_ref().map(|(s, _)| s.clone());
        let progress_ratio = if duration > 0.0 {
            (time_pos / duration).clamp(0.0, 1.0)
        } else {
            0.0
        };
        let progress_w = sess.progress_width_px;
        let ep_idx = sess.ep_nids.iter().position(|&n| n == sess.nid);
        let prev_nid = ep_idx.and_then(|i| (i > 0).then(|| sess.ep_nids[i - 1]));
        let next_nid = ep_idx.and_then(|i| sess.ep_nids.get(i + 1).copied());
        let is_fs = self.is_fullscreen;
        let show_chrome = self.player_chrome_visible();

        let badge_text = match &phase {
            PlayerPhase::ResolvingConfig => Some("正在解析地址...".to_string()),
            PlayerPhase::AdWait {
                has_video: true,
                waiting_ad_end: true,
                ..
            } => Some("广告即将结束...".to_string()),
            PlayerPhase::AdWait {
                has_video: true,
                remain_sec,
                ..
            } => Some(format!("广告 · {remain_sec} 秒")),
            PlayerPhase::AdWait {
                has_video: false,
                remain_sec,
                ..
            } => Some(format!("加载中 {remain_sec} 秒")),
            PlayerPhase::Playing => notice,
            PlayerPhase::Error(_) => None,
        };

        div()
            .id("player-root")
            .track_focus(&self.player_focus)
            .on_key_down(cx.listener(|this, event: &KeyDownEvent, window, cx| {
                this.handle_player_key(event, window, cx);
            }))
            .size_full()
            .bg(rgb(0x000000))
            .flex()
            .flex_col()
            .when(show_chrome, |root| {
                let is_maximized = window.is_maximized();
                root.child(
                    div()
                        .w_full()
                        .h(px(CHROME_TOP_H))
                        .flex_shrink_0()
                        .pl(px(16.))
                        .pr_0()
                        .bg(rgb(BG_SURFACE))
                        .border_b_1()
                        .border_color(rgb(BORDER_SUBTLE))
                        .flex()
                        .items_center()
                        .gap(px(12.))
                        .child(
                            div()
                                .flex()
                                .items_center()
                                .gap(px(12.))
                                .flex_shrink_0()
                                .child(
                                    div()
                                        .id("player-back")
                                        .px(px(12.))
                                        .py(px(5.))
                                        .rounded(px(6.))
                                        .bg(rgb(BG_CARD))
                                        .hover(|s| s.bg(rgb(BG_CARD_HOVER)))
                                        .cursor_pointer()
                                        .text_size(px(13.))
                                        .text_color(rgb(TEXT_PRIMARY))
                                        .on_click(cx.listener(|this, _, window, cx| {
                                            this.exit_player(window, cx);
                                        }))
                                        .child("← 返回"),
                                )
                                .child(
                                    div()
                                        .text_size(px(15.))
                                        .text_color(rgb(TEXT_PRIMARY))
                                        .child(display_name),
                                ),
                        )
                        .child(
                            div()
                                .id("player-drag-spacer")
                                .flex_1()
                                .h_full()
                                .when(!is_fs, |d| {
                                    d.window_control_area(WindowControlArea::Drag)
                                }),
                        )
                        .child(
                            div()
                                .flex()
                                .items_center()
                                .gap(px(10.))
                                .flex_shrink_0()
                                .when(is_fs, |d| d.pr(px(16.)))
                                .when_some(badge_text, |el, txt| {
                                    el.child(
                                        div()
                                            .px(px(12.))
                                            .py(px(4.))
                                            .rounded(px(12.))
                                            .bg(rgb(0x2E3446))
                                            .text_size(px(13.))
                                            .text_color(rgb(GOLD))
                                            .child(txt),
                                    )
                                })
                                .child(
                                    div()
                                        .id("player-fs")
                                        .px(px(12.))
                                        .py(px(5.))
                                        .rounded(px(6.))
                                        .bg(rgb(BG_CARD))
                                        .hover(|s| s.bg(rgb(BG_CARD_HOVER)))
                                        .cursor_pointer()
                                        .text_size(px(13.))
                                        .text_color(rgb(TEXT_PRIMARY))
                                        .on_click(cx.listener(|this, _, window, cx| {
                                            this.toggle_fullscreen(window, cx);
                                        }))
                                        .child(if is_fs { "退出全屏" } else { "全屏" }),
                                ),
                        )
                        .when(!is_fs, |bar| bar.child(render_window_controls(is_maximized))),
                )
            })
            .child(
                div()
                    .flex_1()
                    .w_full()
                    .bg(rgb(0x000000))
                    .flex()
                    .items_center()
                    .justify_center()
                    .child(match phase {
                        PlayerPhase::ResolvingConfig => div()
                            .text_size(px(16.))
                            .text_color(rgb(TEXT_SECONDARY))
                            .child("正在获取播放地址...")
                            .into_any_element(),
                        PlayerPhase::AdWait {
                            has_video: false,
                            remain_sec,
                            ..
                        } => div()
                            .text_size(px(18.))
                            .text_color(rgb(GOLD))
                            .child(format!("加载中 {remain_sec} 秒..."))
                            .into_any_element(),
                        PlayerPhase::Error(err) => div()
                            .flex()
                            .flex_col()
                            .items_center()
                            .gap(px(14.))
                            .child(
                                div()
                                    .text_size(px(16.))
                                    .text_color(rgb(TEXT_ERROR))
                                    .child(format!("播放失败：{err}")),
                            )
                            .child(
                                div()
                                    .id("player-retry")
                                    .px(px(20.))
                                    .py(px(8.))
                                    .rounded(px(8.))
                                    .bg(rgb(ACCENT_RED))
                                    .cursor_pointer()
                                    .text_size(px(14.))
                                    .text_color(rgb(TEXT_PRIMARY))
                                    .on_click(cx.listener(|this, _, _, cx| {
                                        this.retry_current_episode(cx);
                                    }))
                                    .child("重试"),
                            )
                            .into_any_element(),
                        _ => div().into_any_element(),
                    }),
            )
            .when(show_chrome, |root| {
                root.child(
                    div()
                        .w_full()
                        .h(px(CHROME_BOTTOM_H))
                        .flex_shrink_0()
                        .px(px(24.))
                        .py(px(10.))
                        .bg(rgb(BG_SURFACE))
                        .border_t_1()
                        .border_color(rgb(BORDER_SUBTLE))
                        .flex()
                        .flex_col()
                        .justify_between()
                        .child(
                            div()
                                .id("player-progress")
                                .w_full()
                                .h(px(10.))
                                .rounded(px(5.))
                                .bg(rgb(0x2E3446))
                                .overflow_hidden()
                                .when(!is_ad && duration > 0.0, |bar| {
                                    bar.cursor_pointer().on_mouse_down(
                                        gpui::MouseButton::Left,
                                        cx.listener(move |this, ev: &MouseDownEvent, _, cx| {
                                            let x_rel = f32::from(ev.position.x) - 24.0;
                                            let ratio = (x_rel / progress_w).clamp(0.0, 1.0);
                                            if let Some(ref mpv) = this.mpv {
                                                mpv.seek_absolute(duration * ratio as f64);
                                            }
                                            cx.notify();
                                        }),
                                    )
                                })
                                .child(
                                    div()
                                        .h_full()
                                        .w(px(progress_w * progress_ratio as f32))
                                        .bg(rgb(if is_ad { GOLD } else { ACCENT_RED })),
                                ),
                        )
                        .child(if is_ad {
                            div()
                                .w_full()
                                .flex()
                                .items_center()
                                .justify_center()
                                .text_size(px(13.))
                                .text_color(rgb(TEXT_MUTED))
                                .child("贴片广告为网站原有机制，倒计时结束后将自动开始正片")
                                .into_any_element()
                        } else {
                            div()
                                .w_full()
                                .flex()
                                .items_center()
                                .justify_between()
                                .child(
                                    div()
                                        .flex()
                                        .items_center()
                                        .gap(px(8.))
                                        .child(ctrl_btn(
                                            "ctrl-play",
                                            if paused { "播放" } else { "暂停" },
                                            cx.listener(|this, _, _, cx| {
                                                if let Some(ref mpv) = this.mpv {
                                                    mpv.toggle_pause();
                                                }
                                                cx.notify();
                                            }),
                                        ))
                                        .child(ctrl_btn(
                                            "ctrl-back10",
                                            "-10s",
                                            cx.listener(|this, _, _, cx| {
                                                if let Some(ref mpv) = this.mpv {
                                                    mpv.seek_relative(-10.0);
                                                }
                                                cx.notify();
                                            }),
                                        ))
                                        .child(ctrl_btn(
                                            "ctrl-fwd10",
                                            "+10s",
                                            cx.listener(|this, _, _, cx| {
                                                if let Some(ref mpv) = this.mpv {
                                                    mpv.seek_relative(10.0);
                                                }
                                                cx.notify();
                                            }),
                                        ))
                                        .when_some(prev_nid, |el, nid| {
                                            el.child(ctrl_btn(
                                                "ctrl-prev",
                                                "上一集",
                                                cx.listener(move |this, _, _, cx| {
                                                    this.switch_episode(nid, cx);
                                                }),
                                            ))
                                        })
                                        .when_some(next_nid, |el, nid| {
                                            el.child(ctrl_btn(
                                                "ctrl-next",
                                                "下一集",
                                                cx.listener(move |this, _, _, cx| {
                                                    this.switch_episode(nid, cx);
                                                }),
                                            ))
                                        })
                                        .child(
                                            div()
                                                .pl(px(8.))
                                                .text_size(px(13.))
                                                .text_color(rgb(TEXT_SECONDARY))
                                                .child(format!(
                                                    "{} / {}",
                                                    format_time(time_pos),
                                                    format_time(duration)
                                                )),
                                        ),
                                )
                                .child(
                                    div()
                                        .flex()
                                        .items_center()
                                        .gap(px(8.))
                                        .child(ctrl_btn(
                                            "ctrl-speed",
                                            &format!("{speed:.2}x"),
                                            cx.listener(|this, _, _, cx| {
                                                if let Some(ref mut s) = this.player {
                                                    s.speed_idx = (s.speed_idx + 1) % SPEEDS.len();
                                                    if let Some(ref mpv) = this.mpv {
                                                        mpv.set_speed(SPEEDS[s.speed_idx]);
                                                    }
                                                }
                                                cx.notify();
                                            }),
                                        ))
                                        .child(ctrl_btn(
                                            "ctrl-mute",
                                            if muted { "取消静音" } else { "静音" },
                                            cx.listener(|this, _, _, cx| {
                                                if let Some(ref mut s) = this.player {
                                                    s.muted = !s.muted;
                                                    if let Some(ref mpv) = this.mpv {
                                                        mpv.set_mute(s.muted);
                                                    }
                                                }
                                                cx.notify();
                                            }),
                                        ))
                                        .child(ctrl_btn(
                                            "ctrl-vdown",
                                            "音量-",
                                            cx.listener(|this, _, _, cx| {
                                                if let Some(ref mut s) = this.player {
                                                    s.volume = (s.volume - 10.0).clamp(0.0, 130.0);
                                                    s.muted = false;
                                                    if let Some(ref mpv) = this.mpv {
                                                        mpv.set_mute(false);
                                                        mpv.set_volume(s.volume);
                                                    }
                                                }
                                                cx.notify();
                                            }),
                                        ))
                                        .child(
                                            div()
                                                .min_w(px(40.))
                                                .text_size(px(13.))
                                                .text_color(rgb(TEXT_SECONDARY))
                                                .child(format!("{volume:.0}%")),
                                        )
                                        .child(ctrl_btn(
                                            "ctrl-vup",
                                            "音量+",
                                            cx.listener(|this, _, _, cx| {
                                                if let Some(ref mut s) = this.player {
                                                    s.volume = (s.volume + 10.0).clamp(0.0, 130.0);
                                                    s.muted = false;
                                                    if let Some(ref mpv) = this.mpv {
                                                        mpv.set_mute(false);
                                                        mpv.set_volume(s.volume);
                                                    }
                                                }
                                                cx.notify();
                                            }),
                                        )),
                                )
                                .into_any_element()
                        }),
                )
            })
            .into_any_element()
    }

    fn render_error_box(
        &self,
        message: String,
        cx: &mut Context<Self>,
        on_retry: impl Fn(&mut Self, &mut Context<Self>) + 'static,
    ) -> gpui::AnyElement {
        div()
            .flex_1()
            .flex()
            .flex_col()
            .items_center()
            .justify_center()
            .gap(px(16.))
            .child(
                div()
                    .text_size(px(16.))
                    .text_color(rgb(TEXT_ERROR))
                    .child(message),
            )
            .child(
                div()
                    .id("error-retry-btn")
                    .px(px(20.))
                    .py(px(9.))
                    .rounded(px(8.))
                    .bg(rgb(ACCENT_RED))
                    .cursor_pointer()
                    .text_size(px(14.))
                    .text_color(rgb(TEXT_PRIMARY))
                    .on_click(cx.listener(move |this, _, _, cx| {
                        on_retry(this, cx);
                    }))
                    .child("重试"),
            )
            .into_any_element()
    }
}

impl Focusable for HuavodApp {
    fn focus_handle(&self, _cx: &gpui::App) -> FocusHandle {
        self.player_focus.clone()
    }
}

impl Render for HuavodApp {
    fn render(&mut self, window: &mut Window, cx: &mut Context<Self>) -> impl IntoElement {
        if self.page == Page::Player {
            return self.render_player(window, cx).into_any_element();
        }
        self.hide_mpv();

        let page = self.page.clone();
        let body: gpui::AnyElement = match page {
            Page::Home => self.render_home(cx).into_any_element(),
            Page::Category(tid) => {
                let st = self.category_states.get(&tid).cloned().unwrap_or_default();
                let label = TABS
                    .iter()
                    .find(|(_, id)| *id == Some(tid))
                    .map(|(l, _)| l.to_string())
                    .unwrap_or_else(|| "分类".to_string());
                self.render_grid_page(
                    label,
                    st,
                    "cat",
                    move |this, cx| this.load_category_page(tid, 1, true, cx),
                    move |this, cx| {
                        let next_page = this
                            .category_states
                            .get(&tid)
                            .map(|s| s.page + 1)
                            .unwrap_or(1);
                        this.load_category_page(tid, next_page, false, cx);
                    },
                    cx,
                )
            }
            Page::Search => {
                let q = self.search_query.clone();
                let title = if q.is_empty() {
                    "搜索".to_string()
                } else {
                    format!("搜索：{q}")
                };
                let q_retry = q.clone();
                let q_more = q;
                self.render_grid_page(
                    title,
                    self.search_state.clone(),
                    "search",
                    move |this, cx| this.load_search_page(q_retry.clone(), 1, true, cx),
                    move |this, cx| {
                        let next_page = this.search_state.page + 1;
                        this.load_search_page(q_more.clone(), next_page, false, cx);
                    },
                    cx,
                )
            }
            Page::Detail(id) => self.render_detail(id, cx).into_any_element(),
            Page::Player => unreachable!(),
        };

        div()
            .size_full()
            .bg(rgb(BG_DARK))
            .text_color(rgb(TEXT_PRIMARY))
            .flex()
            .flex_col()
            .child(self.render_navbar(window, cx))
            .child(body)
            .into_any_element()
    }
}

fn render_window_controls(is_maximized: bool) -> gpui::Div {
    div()
        .h_full()
        .flex()
        .items_center()
        .flex_shrink_0()
        .child(
            div()
                .id("win-ctrl-min")
                .w(px(42.))
                .h_full()
                .flex()
                .items_center()
                .justify_center()
                .window_control_area(WindowControlArea::Min)
                .hover(|s| s.bg(rgb(BG_CARD_HOVER)))
                .text_size(px(13.))
                .text_color(rgb(TEXT_SECONDARY))
                .child("—"),
        )
        .child(
            div()
                .id("win-ctrl-max")
                .w(px(42.))
                .h_full()
                .flex()
                .items_center()
                .justify_center()
                .window_control_area(WindowControlArea::Max)
                .hover(|s| s.bg(rgb(BG_CARD_HOVER)))
                .text_size(px(13.))
                .text_color(rgb(TEXT_SECONDARY))
                .child(if is_maximized { "❐" } else { "□" }),
        )
        .child(
            div()
                .id("win-ctrl-close")
                .w(px(44.))
                .h_full()
                .flex()
                .items_center()
                .justify_center()
                .window_control_area(WindowControlArea::Close)
                .hover(|s| s.bg(rgb(ACCENT_RED)).text_color(rgb(TEXT_PRIMARY)))
                .text_size(px(13.))
                .text_color(rgb(TEXT_SECONDARY))
                .child("✕"),
        )
}

fn ctrl_btn(
    id: &'static str,
    label: &str,
    on_click: impl Fn(&gpui::ClickEvent, &mut Window, &mut gpui::App) + 'static,
) -> gpui::Stateful<gpui::Div> {
    div()
        .id(id)
        .px(px(11.))
        .py(px(5.))
        .rounded(px(6.))
        .bg(rgb(BG_CARD))
        .hover(|s| s.bg(rgb(BG_CARD_HOVER)))
        .cursor_pointer()
        .text_size(px(13.))
        .text_color(rgb(TEXT_PRIMARY))
        .on_click(on_click)
        .child(label.to_string())
}

/// 全屏播放时鼠标是否悬停在顶栏或底部控制条所在的条带内（逻辑像素）。
/// 悬停在控制条上时不触发自动隐藏，避免用户正准备拖动进度条时控件消失。
fn point_over_chrome_band(logical_y: f32, logical_h: f32) -> bool {
    logical_y < CHROME_TOP_H || logical_y >= logical_h - CHROME_BOTTOM_H
}

fn format_time(sec: f64) -> String {
    let total = sec.max(0.0) as u64;
    let m = total / 60;
    let s = total % 60;
    format!("{m:02}:{s:02}")
}

trait WhenExt: Sized {
    fn when(self, cond: bool, f: impl FnOnce(Self) -> Self) -> Self {
        if cond { f(self) } else { self }
    }
    fn when_some<T>(self, opt: Option<T>, f: impl FnOnce(Self, T) -> Self) -> Self {
        match opt {
            Some(v) => f(self, v),
            None => self,
        }
    }
}

impl<E: Sized> WhenExt for E {}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn chrome_band_matches_top_bar_video_area_and_bottom_bar() {
        let h = 800.0;
        assert!(point_over_chrome_band(0.0, h));
        assert!(point_over_chrome_band(47.9, h));
        assert!(!point_over_chrome_band(48.0, h));
        assert!(!point_over_chrome_band(400.0, h));
        assert!(!point_over_chrome_band(723.9, h));
        assert!(point_over_chrome_band(724.0, h));
        assert!(point_over_chrome_band(799.0, h));
    }

    #[test]
    fn player_session_chrome_visibility_rules() {
        let base = PlayerSession {
            vod_id: String::new(),
            vod_title: String::new(),
            vod_poster: None,
            sid: 0,
            nid: 1,
            ep_names: Vec::new(),
            ep_nids: Vec::new(),
            display_name: String::new(),
            phase: PlayerPhase::Playing,
            generation: 1,
            time_pos: 0.0,
            duration: 0.0,
            paused: false,
            speed_idx: 0,
            volume: 100.0,
            muted: false,
            controls_visible: false,
            last_activity: Instant::now(),
            resume_pending: None,
            notice: None,
            last_pos_save: Instant::now(),
            progress_width_px: 800.0,
            viewport_scale: 1.0,
        };

        // 窗口模式始终显示顶栏 / 控制条
        assert!(base.chrome_visible(false));
        // 全屏且控制条已收起时隐藏
        assert!(!base.chrome_visible(true));
        // 全屏交互后显示
        let mut woken = base.clone();
        woken.wake_controls();
        assert!(woken.chrome_visible(true));
        // 全屏贴片广告阶段强制显示（倒计时可见）
        let mut ad = base.clone();
        ad.phase = PlayerPhase::AdWait {
            has_video: false,
            remain_sec: 5,
            waiting_ad_end: false,
        };
        assert!(ad.chrome_visible(true));
        // 出错阶段强制显示，便于点击重试 / 返回
        let mut err = base;
        err.phase = PlayerPhase::Error("network".to_string());
        assert!(err.chrome_visible(true));
    }
}

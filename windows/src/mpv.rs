use std::ffi::{c_char, c_int, c_void, CStr, CString};
use std::path::PathBuf;
use std::sync::atomic::{AtomicBool, Ordering};
use std::sync::mpsc::Sender;
use std::sync::Once;

use anyhow::{anyhow, Result};
use libloading::{Library, Symbol};
use windows::core::PCWSTR;
use windows::Win32::Foundation::{HINSTANCE, HWND, LPARAM, LRESULT, POINT, RECT, WPARAM};
use windows::Win32::Graphics::Gdi::{GetStockObject, ScreenToClient, BLACK_BRUSH, HBRUSH};
use windows::Win32::System::LibraryLoader::GetModuleHandleW;
use windows::Win32::UI::Input::KeyboardAndMouse::SetFocus;
use windows::Win32::UI::WindowsAndMessaging::{
    CreateWindowExW, DefWindowProcW, DestroyWindow, GetClientRect, GetCursorPos, GetWindowLongPtrW,
    LoadCursorW, RegisterClassW, SetCursor, SetWindowLongPtrW, SetWindowPos, ShowCursor,
    ShowWindow, CS_DBLCLKS, GWLP_USERDATA, IDC_ARROW, SWP_NOACTIVATE, SWP_NOZORDER, SW_HIDE,
    SW_SHOW, WM_LBUTTONDBLCLK, WM_LBUTTONDOWN, WM_MOUSEWHEEL, WM_NCDESTROY, WM_SETCURSOR,
    WNDCLASSW, WS_CHILD, WS_CLIPCHILDREN, WS_CLIPSIBLINGS,
};

#[allow(non_camel_case_types)]
type mpv_handle = c_void;

const MPV_FORMAT_FLAG: c_int = 3;
const MPV_FORMAT_INT64: c_int = 4;
const MPV_FORMAT_DOUBLE: c_int = 5;

#[derive(Clone, Debug)]
pub enum HostMouseEvent {
    Click,
    DoubleClick,
    Wheel(i32),
}

#[derive(Clone, Debug, Default)]
pub struct PlaybackState {
    pub time_pos: f64,
    pub duration: f64,
    pub paused: bool,
    pub eof_reached: bool,
    pub core_idle: bool,
}

struct HostCallbackData {
    parent_hwnd: isize,
    tx: Sender<HostMouseEvent>,
}

type FnMpvCreate = unsafe extern "C" fn() -> *mut mpv_handle;
type FnMpvInitialize = unsafe extern "C" fn(*mut mpv_handle) -> c_int;
type FnMpvSetOptionString =
    unsafe extern "C" fn(*mut mpv_handle, *const c_char, *const c_char) -> c_int;
type FnMpvSetOption =
    unsafe extern "C" fn(*mut mpv_handle, *const c_char, c_int, *mut c_void) -> c_int;
type FnMpvCommand = unsafe extern "C" fn(*mut mpv_handle, *mut *const c_char) -> c_int;
type FnMpvSetPropertyString =
    unsafe extern "C" fn(*mut mpv_handle, *const c_char, *const c_char) -> c_int;
type FnMpvGetProperty =
    unsafe extern "C" fn(*mut mpv_handle, *const c_char, c_int, *mut c_void) -> c_int;
type FnMpvTerminateDestroy = unsafe extern "C" fn(*mut mpv_handle);

struct MpvFns {
    _lib: Library,
    create: FnMpvCreate,
    initialize: FnMpvInitialize,
    set_option_string: FnMpvSetOptionString,
    set_option: FnMpvSetOption,
    command: FnMpvCommand,
    set_property_string: FnMpvSetPropertyString,
    get_property: FnMpvGetProperty,
    terminate_destroy: FnMpvTerminateDestroy,
}

impl MpvFns {
    fn load() -> Result<Self> {
        let mut candidates: Vec<PathBuf> = Vec::new();
        if let Ok(exe) = std::env::current_exe() {
            if let Some(dir) = exe.parent() {
                candidates.push(dir.join("libmpv-2.dll"));
            }
        }
        candidates.push(PathBuf::from("libs/libmpv-2.dll"));
        candidates.push(
            PathBuf::from(env!("CARGO_MANIFEST_DIR"))
                .join("libs")
                .join("libmpv-2.dll"),
        );
        candidates.push(PathBuf::from("libmpv-2.dll"));

        let mut loaded: Option<Library> = None;
        for cand in &candidates {
            if let Ok(lib) = unsafe { Library::new(cand) } {
                loaded = Some(lib);
                break;
            }
        }

        let lib = loaded.ok_or_else(|| {
            anyhow!("未找到 libmpv-2.dll，请先运行 windows/scripts/download-libmpv.ps1 或将其放在程序同目录")
        })?;

        unsafe {
            let create: Symbol<FnMpvCreate> = lib.get(b"mpv_create\0")?;
            let initialize: Symbol<FnMpvInitialize> = lib.get(b"mpv_initialize\0")?;
            let set_option_string: Symbol<FnMpvSetOptionString> =
                lib.get(b"mpv_set_option_string\0")?;
            let set_option: Symbol<FnMpvSetOption> = lib.get(b"mpv_set_option\0")?;
            let command: Symbol<FnMpvCommand> = lib.get(b"mpv_command\0")?;
            let set_property_string: Symbol<FnMpvSetPropertyString> =
                lib.get(b"mpv_set_property_string\0")?;
            let get_property: Symbol<FnMpvGetProperty> = lib.get(b"mpv_get_property\0")?;
            let terminate_destroy: Symbol<FnMpvTerminateDestroy> =
                lib.get(b"mpv_terminate_destroy\0")?;

            Ok(Self {
                create: *create,
                initialize: *initialize,
                set_option_string: *set_option_string,
                set_option: *set_option,
                command: *command,
                set_property_string: *set_property_string,
                get_property: *get_property,
                terminate_destroy: *terminate_destroy,
                _lib: lib,
            })
        }
    }
}

fn to_wide_null(s: &str) -> Vec<u16> {
    s.encode_utf16().chain(std::iter::once(0)).collect()
}

const HOST_CLASS_NAME: &str = "HuavodMpvHost";
static REGISTER_CLASS: Once = Once::new();

/// 全屏沉浸播放时是否隐藏系统鼠标指针。
///
/// mpv 画面承载在独立的原生子窗口上，GPUI 的光标管理覆盖不到它，
/// 因此统一由宿主线程通过 Win32 光标显示计数 + `WM_SETCURSOR` 控制。
static CURSOR_HIDDEN: AtomicBool = AtomicBool::new(false);

/// 隐藏 / 恢复播放器宿主线程的鼠标指针（幂等，内部保证显示计数成对调整）。
pub fn set_cursor_hidden(hidden: bool) {
    if CURSOR_HIDDEN.swap(hidden, Ordering::SeqCst) == hidden {
        return;
    }
    unsafe {
        if hidden {
            // 把线程光标显示计数归一化到 < 0，确保无论此前计数如何都能隐藏
            for _ in 0..16 {
                if ShowCursor(false) < 0 {
                    break;
                }
            }
        } else {
            for _ in 0..16 {
                if ShowCursor(true) >= 0 {
                    break;
                }
            }
            // 子窗口在被隐藏期间曾被 SetCursor(NULL)，恢复时先补回标准箭头，
            // 后续进入按钮区域时 GPUI 的 WM_SETCURSOR 会再切到手型光标。
            if let Ok(arrow) = LoadCursorW(None, IDC_ARROW) {
                SetCursor(Some(arrow));
            }
        }
    }
}

/// 当前是否处于自动隐藏鼠标状态。
pub fn is_cursor_hidden() -> bool {
    CURSOR_HIDDEN.load(Ordering::SeqCst)
}

unsafe extern "system" fn host_wnd_proc(
    hwnd: HWND,
    msg: u32,
    wparam: WPARAM,
    lparam: LPARAM,
) -> LRESULT {
    let ptr = GetWindowLongPtrW(hwnd, GWLP_USERDATA) as *mut HostCallbackData;

    match msg {
        WM_SETCURSOR => {
            if CURSOR_HIDDEN.load(Ordering::SeqCst) {
                unsafe { SetCursor(None) };
            } else if let Ok(arrow) = unsafe { LoadCursorW(None, IDC_ARROW) } {
                unsafe { SetCursor(Some(arrow)) };
            }
            LRESULT(1)
        }
        WM_LBUTTONDOWN => {
            if !ptr.is_null() {
                let data = &*ptr;
                let _ = SetFocus(Some(HWND(data.parent_hwnd as *mut c_void)));
                let _ = data.tx.send(HostMouseEvent::Click);
            }
            LRESULT(0)
        }
        WM_LBUTTONDBLCLK => {
            if !ptr.is_null() {
                let data = &*ptr;
                let _ = SetFocus(Some(HWND(data.parent_hwnd as *mut c_void)));
                let _ = data.tx.send(HostMouseEvent::DoubleClick);
            }
            LRESULT(0)
        }
        WM_MOUSEWHEEL => {
            if !ptr.is_null() {
                let delta = ((wparam.0 >> 16) & 0xffff) as u16 as i16;
                let _ = (*ptr).tx.send(HostMouseEvent::Wheel(delta as i32));
            }
            LRESULT(0)
        }
        WM_NCDESTROY => {
            if !ptr.is_null() {
                let _ = Box::from_raw(ptr);
                SetWindowLongPtrW(hwnd, GWLP_USERDATA, 0);
            }
            DefWindowProcW(hwnd, msg, wparam, lparam)
        }
        _ => DefWindowProcW(hwnd, msg, wparam, lparam),
    }
}

fn ensure_host_class_registered() -> Result<HINSTANCE> {
    let hmodule = unsafe { GetModuleHandleW(None)? };
    let hinstance = HINSTANCE(hmodule.0);

    REGISTER_CLASS.call_once(|| {
        let class_name = to_wide_null(HOST_CLASS_NAME);
        unsafe {
            let brush = HBRUSH(GetStockObject(BLACK_BRUSH).0);
            let wc = WNDCLASSW {
                style: CS_DBLCLKS,
                lpfnWndProc: Some(host_wnd_proc),
                hInstance: hinstance,
                hbrBackground: brush,
                lpszClassName: PCWSTR(class_name.as_ptr()),
                ..Default::default()
            };
            let _ = RegisterClassW(&wc);
        }
    });

    Ok(hinstance)
}

pub struct MpvPlayer {
    fns: MpvFns,
    ctx: *mut mpv_handle,
    host_hwnd: HWND,
    parent_hwnd: HWND,
    visible: bool,
}

impl MpvPlayer {
    pub fn new(parent_hwnd: isize, mouse_tx: Sender<HostMouseEvent>) -> Result<Self> {
        let fns = MpvFns::load()?;
        let hinstance = ensure_host_class_registered()?;

        let class_name = to_wide_null(HOST_CLASS_NAME);
        let window_name = to_wide_null("HuavodVideo");
        let parent = HWND(parent_hwnd as *mut c_void);

        let host_hwnd = unsafe {
            CreateWindowExW(
                Default::default(),
                PCWSTR(class_name.as_ptr()),
                PCWSTR(window_name.as_ptr()),
                WS_CHILD | WS_CLIPSIBLINGS | WS_CLIPCHILDREN,
                0,
                0,
                1,
                1,
                Some(parent),
                None,
                Some(hinstance),
                None,
            )?
        };

        let cb_data = Box::new(HostCallbackData {
            parent_hwnd,
            tx: mouse_tx,
        });
        unsafe {
            SetWindowLongPtrW(host_hwnd, GWLP_USERDATA, Box::into_raw(cb_data) as isize);
        }

        let ctx = unsafe { (fns.create)() };
        if ctx.is_null() {
            unsafe {
                let _ = DestroyWindow(host_hwnd);
            }
            return Err(anyhow!("mpv_create 失败"));
        }

        let mut wid: i64 = host_hwnd.0 as isize as i64;
        let wid_name = CString::new("wid")?;
        unsafe {
            let rc = (fns.set_option)(
                ctx,
                wid_name.as_ptr(),
                MPV_FORMAT_INT64,
                (&mut wid as *mut i64).cast(),
            );
            if rc < 0 {
                (fns.terminate_destroy)(ctx);
                let _ = DestroyWindow(host_hwnd);
                return Err(anyhow!("设置 mpv wid 失败: {rc}"));
            }
        }

        let options = [
            ("hwdec", "auto-safe"),
            ("vo", "gpu"),
            ("keep-open", "yes"),
            ("osc", "no"),
            ("input-default-bindings", "no"),
            ("input-vo-keyboard", "no"),
            ("user-agent", crate::api::DESKTOP_USER_AGENT),
            ("referrer", "https://huavod.com/"),
            ("cache", "yes"),
            ("demuxer-max-bytes", "64MiB"),
            ("volume", "100"),
        ];
        for (k, v) in options {
            if let (Ok(ck), Ok(cv)) = (CString::new(k), CString::new(v)) {
                unsafe {
                    let _ = (fns.set_option_string)(ctx, ck.as_ptr(), cv.as_ptr());
                }
            }
        }

        let init_rc = unsafe { (fns.initialize)(ctx) };
        if init_rc < 0 {
            unsafe {
                (fns.terminate_destroy)(ctx);
                let _ = DestroyWindow(host_hwnd);
            }
            return Err(anyhow!("mpv_initialize 失败: {init_rc}"));
        }

        Ok(Self {
            fns,
            ctx,
            host_hwnd,
            parent_hwnd: parent,
            visible: false,
        })
    }

    fn command(&self, args: &[&str]) -> Result<()> {
        let cargs: Vec<CString> = args
            .iter()
            .map(|s| CString::new(*s))
            .collect::<std::result::Result<_, _>>()?;
        let mut ptrs: Vec<*const c_char> = cargs.iter().map(|s| s.as_ptr()).collect();
        ptrs.push(std::ptr::null());
        let rc = unsafe { (self.fns.command)(self.ctx, ptrs.as_mut_ptr()) };
        if rc < 0 {
            Err(anyhow!("mpv 命令 {:?} 失败: {rc}", args))
        } else {
            Ok(())
        }
    }

    fn set_prop(&self, key: &str, value: &str) {
        if let (Ok(ck), Ok(cv)) = (CString::new(key), CString::new(value)) {
            unsafe {
                let _ = (self.fns.set_property_string)(self.ctx, ck.as_ptr(), cv.as_ptr());
            }
        }
    }

    fn get_double(&self, key: &str) -> Option<f64> {
        let ck = CString::new(key).ok()?;
        let mut val = 0.0f64;
        let rc = unsafe {
            (self.fns.get_property)(
                self.ctx,
                ck.as_ptr(),
                MPV_FORMAT_DOUBLE,
                (&mut val as *mut f64).cast(),
            )
        };
        if rc >= 0 { Some(val) } else { None }
    }

    fn get_flag(&self, key: &str) -> bool {
        let Ok(ck) = CString::new(key) else {
            return false;
        };
        let mut val: c_int = 0;
        let rc = unsafe {
            (self.fns.get_property)(
                self.ctx,
                ck.as_ptr(),
                MPV_FORMAT_FLAG,
                (&mut val as *mut c_int).cast(),
            )
        };
        rc >= 0 && val != 0
    }

    pub fn load_url(&self, url: &str) -> Result<()> {
        let _ = CStr::from_bytes_with_nul(b"\0");
        self.set_prop("pause", "no");
        self.command(&["loadfile", url, "replace"])
    }

    pub fn stop(&self) {
        let _ = self.command(&["stop"]);
    }

    pub fn set_pause(&self, paused: bool) {
        self.set_prop("pause", if paused { "yes" } else { "no" });
    }

    pub fn toggle_pause(&self) {
        let paused = self.get_flag("pause");
        self.set_pause(!paused);
    }

    pub fn seek_absolute(&self, seconds: f64) {
        let s = format!("{:.2}", seconds.max(0.0));
        let _ = self.command(&["seek", &s, "absolute"]);
    }

    pub fn seek_relative(&self, delta: f64) {
        let s = format!("{delta:.2}");
        let _ = self.command(&["seek", &s, "relative"]);
    }

    pub fn set_speed(&self, speed: f64) {
        self.set_prop("speed", &format!("{speed:.2}"));
    }

    pub fn set_volume(&self, vol: f64) {
        let clamped = vol.clamp(0.0, 130.0);
        self.set_prop("volume", &format!("{clamped:.0}"));
    }

    pub fn set_mute(&self, muted: bool) {
        self.set_prop("mute", if muted { "yes" } else { "no" });
    }

    pub fn set_bounds(&self, x: i32, y: i32, w: i32, h: i32) {
        unsafe {
            let _ = SetWindowPos(
                self.host_hwnd,
                None,
                x,
                y,
                w.max(1),
                h.max(1),
                SWP_NOZORDER | SWP_NOACTIVATE,
            );
        }
    }

    pub fn set_visible(&mut self, visible: bool) {
        if self.visible == visible {
            return;
        }
        self.visible = visible;
        unsafe {
            let _ = ShowWindow(self.host_hwnd, if visible { SW_SHOW } else { SW_HIDE });
        }
    }

    /// 鼠标指针相对主窗口客户区的位置（物理像素，可为负值/超出客户区）。
    pub fn cursor_in_parent(&self) -> Option<(i32, i32)> {
        let mut pt = POINT::default();
        unsafe {
            GetCursorPos(&mut pt).ok()?;
            if !ScreenToClient(self.parent_hwnd, &mut pt).as_bool() {
                return None;
            }
        }
        Some((pt.x, pt.y))
    }

    /// 主窗口客户区尺寸（物理像素）。
    pub fn parent_client_size(&self) -> Option<(i32, i32)> {
        let mut rc = RECT::default();
        unsafe {
            GetClientRect(self.parent_hwnd, &mut rc).ok()?;
        }
        Some((rc.right - rc.left, rc.bottom - rc.top))
    }

    pub fn snapshot_state(&self) -> PlaybackState {
        PlaybackState {
            time_pos: self.get_double("time-pos").unwrap_or(0.0),
            duration: self.get_double("duration").unwrap_or(0.0),
            paused: self.get_flag("pause"),
            eof_reached: self.get_flag("eof-reached"),
            core_idle: self.get_flag("core-idle"),
        }
    }
}

impl Drop for MpvPlayer {
    fn drop(&mut self) {
        set_cursor_hidden(false);
        unsafe {
            let _ = ShowWindow(self.host_hwnd, SW_HIDE);
            if !self.ctx.is_null() {
                (self.fns.terminate_destroy)(self.ctx);
                self.ctx = std::ptr::null_mut();
            }
            let _ = DestroyWindow(self.host_hwnd);
        }
    }
}

#![cfg_attr(not(debug_assertions), windows_subsystem = "windows")]

mod api;
mod history;
mod image_cache;
mod models;
mod mpv;
mod parser;
mod ui;

use gpui::{px, size, AppContext, Bounds, WindowBounds, WindowOptions};
use gpui_component::theme::{Theme, ThemeMode};
use gpui_component::Root;
use ui::HuavodApp;

fn main() {
    gpui_platform::application().run(|cx| {
        gpui_component::init(cx);
        Theme::change(ThemeMode::Dark, None, cx);

        let bounds = Bounds::centered(None, size(px(1280.), px(800.)), cx);
        let options = WindowOptions {
            window_bounds: Some(WindowBounds::Windowed(bounds)),
            titlebar: Some(gpui::TitlebarOptions {
                title: Some("华视影院".into()),
                appears_transparent: true,
                traffic_light_position: None,
            }),
            ..Default::default()
        };

        cx.open_window(options, |window, cx| {
            let app = cx.new(|cx| HuavodApp::new(window, cx));
            cx.new(|cx| Root::new(app, window, cx))
        })
        .detach();
    });
}

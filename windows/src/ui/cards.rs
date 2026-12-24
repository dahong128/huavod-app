use std::sync::Arc;

use gpui::{
    div, img, px, rgb, rgba, ElementId, InteractiveElement, IntoElement, ObjectFit, ParentElement,
    RenderImage, Styled, StyledImage,
};

use crate::models::Vod;

pub const BG_DARK: u32 = 0x0E1016;
pub const BG_SURFACE: u32 = 0x151822;
pub const BG_CARD: u32 = 0x1E222E;
pub const BG_CARD_HOVER: u32 = 0x2A3042;
pub const BORDER_SUBTLE: u32 = 0x2A3040;
pub const ACCENT_RED: u32 = 0xE50914;
pub const GOLD: u32 = 0xFFD166;
pub const TEXT_PRIMARY: u32 = 0xFFFFFF;
pub const TEXT_SECONDARY: u32 = 0xB8BDC9;
pub const TEXT_MUTED: u32 = 0x8C93A4;
pub const TEXT_ERROR: u32 = 0xFF8A80;

pub const POSTER_W: u32 = 300;
pub const POSTER_H: u32 = 450;
pub const WIDE_W: u32 = 560;
pub const WIDE_H: u32 = 316;

pub fn poster_card(
    id: impl Into<ElementId>,
    vod: &Vod,
    image: Option<Arc<RenderImage>>,
) -> gpui::Stateful<gpui::Div> {
    div()
        .id(id)
        .w(px(150.))
        .flex_shrink_0()
        .flex()
        .flex_col()
        .gap(px(6.))
        .cursor_pointer()
        .group("poster-card")
        .child(
            div()
                .relative()
                .w(px(150.))
                .h(px(225.))
                .rounded(px(8.))
                .overflow_hidden()
                .bg(rgb(BG_CARD))
                .border_2()
                .border_color(rgba(0x00000000))
                .group_hover("poster-card", |s| s.border_color(rgb(ACCENT_RED)))
                .child(if let Some(render_img) = image {
                    img(render_img)
                        .size_full()
                        .object_fit(ObjectFit::Cover)
                        .into_any_element()
                } else {
                    div()
                        .size_full()
                        .p(px(12.))
                        .flex()
                        .items_center()
                        .justify_center()
                        .text_sm()
                        .text_color(rgb(TEXT_SECONDARY))
                        .child(vod.title.clone())
                        .into_any_element()
                })
                .when_some(vod.remark.clone(), |el, remark| {
                    el.child(
                        div()
                            .absolute()
                            .bottom(px(6.))
                            .right(px(6.))
                            .px(px(6.))
                            .py(px(2.))
                            .rounded(px(4.))
                            .bg(rgba(0x000000CC))
                            .text_size(px(11.))
                            .text_color(rgb(GOLD))
                            .child(remark),
                    )
                }),
        )
        .child(
            div()
                .w_full()
                .text_size(px(13.))
                .text_color(rgb(TEXT_SECONDARY))
                .truncate()
                .group_hover("poster-card", |s| s.text_color(rgb(TEXT_PRIMARY)))
                .child(vod.title.clone()),
        )
}

pub fn wide_card(
    id: impl Into<ElementId>,
    vod: &Vod,
    image: Option<Arc<RenderImage>>,
) -> gpui::Stateful<gpui::Div> {
    div()
        .id(id)
        .w(px(280.))
        .flex_shrink_0()
        .flex()
        .flex_col()
        .gap(px(6.))
        .cursor_pointer()
        .group("wide-card")
        .child(
            div()
                .relative()
                .w(px(280.))
                .h(px(158.))
                .rounded(px(10.))
                .overflow_hidden()
                .bg(rgb(BG_CARD))
                .border_2()
                .border_color(rgba(0x00000000))
                .group_hover("wide-card", |s| s.border_color(rgb(ACCENT_RED)))
                .child(if let Some(render_img) = image {
                    img(render_img)
                        .size_full()
                        .object_fit(ObjectFit::Cover)
                        .into_any_element()
                } else {
                    div()
                        .size_full()
                        .flex()
                        .items_center()
                        .justify_center()
                        .text_sm()
                        .text_color(rgb(TEXT_SECONDARY))
                        .child(vod.title.clone())
                        .into_any_element()
                })
                .child(
                    div()
                        .absolute()
                        .bottom_0()
                        .left_0()
                        .right_0()
                        .px(px(10.))
                        .py(px(8.))
                        .bg(rgba(0x000000B0))
                        .text_size(px(14.))
                        .text_color(rgb(TEXT_PRIMARY))
                        .truncate()
                        .child(vod.title.clone()),
                )
                .when_some(vod.remark.clone(), |el, remark| {
                    el.child(
                        div()
                            .absolute()
                            .top(px(8.))
                            .right(px(8.))
                            .px(px(6.))
                            .py(px(2.))
                            .rounded(px(4.))
                            .bg(rgba(0x000000CC))
                            .text_size(px(11.))
                            .text_color(rgb(GOLD))
                            .child(remark),
                    )
                }),
        )
        .child(
            div()
                .w_full()
                .text_size(px(13.))
                .text_color(rgb(TEXT_SECONDARY))
                .truncate()
                .group_hover("wide-card", |s| s.text_color(rgb(TEXT_PRIMARY)))
                .child(vod.title.clone()),
        )
}

pub fn rank_card(
    id: impl Into<ElementId>,
    rank: usize,
    vod: &Vod,
) -> gpui::Stateful<gpui::Div> {
    let badge_color = match rank {
        1 => 0xE50914,
        2 => 0xD97706,
        3 => 0x0284C7,
        _ => 0x2E3446,
    };

    div()
        .id(id)
        .w(px(230.))
        .h(px(74.))
        .flex_shrink_0()
        .px(px(14.))
        .py(px(10.))
        .rounded(px(10.))
        .bg(rgb(BG_CARD))
        .border_2()
        .border_color(rgba(0x00000000))
        .hover(|s| s.bg(rgb(BG_CARD_HOVER)).border_color(rgb(ACCENT_RED)))
        .cursor_pointer()
        .flex()
        .items_center()
        .gap(px(12.))
        .child(
            div()
                .w(px(48.))
                .h(px(32.))
                .flex_shrink_0()
                .rounded(px(6.))
                .bg(rgb(badge_color))
                .flex()
                .items_center()
                .justify_center()
                .text_size(px(13.))
                .text_color(rgb(TEXT_PRIMARY))
                .child(format!("NO.{rank}")),
        )
        .child(
            div()
                .flex_1()
                .overflow_hidden()
                .flex()
                .flex_col()
                .gap(px(3.))
                .child(
                    div()
                        .text_size(px(14.))
                        .text_color(rgb(TEXT_PRIMARY))
                        .truncate()
                        .child(vod.title.clone()),
                )
                .when_some(vod.remark.clone(), |el, remark| {
                    el.child(
                        div()
                            .text_size(px(12.))
                            .text_color(rgb(TEXT_MUTED))
                            .truncate()
                            .child(remark),
                    )
                }),
        )
}

trait WhenSomeExt: Sized {
    fn when_some<T>(self, opt: Option<T>, f: impl FnOnce(Self, T) -> Self) -> Self {
        match opt {
            Some(v) => f(self, v),
            None => self,
        }
    }
}

impl<E: Sized> WhenSomeExt for E {}

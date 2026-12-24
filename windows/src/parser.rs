use std::collections::{HashMap, HashSet};
use std::sync::OnceLock;

use anyhow::{anyhow, Result};
use regex::Regex;
use scraper::{ElementRef, Html, Selector};
use serde_json::Value;
use url::Url;

use crate::models::{Episode, PagedList, PlaySource, PlayerConfig, Section, Vod, VodDetail};

pub const BASE_URL: &str = "https://huavod.com/";

fn vod_id_re() -> &'static Regex {
    static RE: OnceLock<Regex> = OnceLock::new();
    RE.get_or_init(|| Regex::new(r"/voddetail/(\d+)\.html").unwrap())
}

fn play_href_re() -> &'static Regex {
    static RE: OnceLock<Regex> = OnceLock::new();
    RE.get_or_init(|| Regex::new(r"/vodplay/(\d+)-(\d+)-(\d+)\.html").unwrap())
}

fn page_ratio_re() -> &'static Regex {
    static RE: OnceLock<Regex> = OnceLock::new();
    RE.get_or_init(|| Regex::new(r"(\d+)\s*/\s*(\d+)").unwrap())
}

fn page_num_re() -> &'static Regex {
    static RE: OnceLock<Regex> = OnceLock::new();
    RE.get_or_init(|| Regex::new(r"/page/(\d+)/").unwrap())
}

fn bg_url_re() -> &'static Regex {
    static RE: OnceLock<Regex> = OnceLock::new();
    RE.get_or_init(|| Regex::new(r#"(?i)background-image\s*:\s*url\(\s*['"]?([^'")]+)['"]?\s*\)"#).unwrap())
}

fn sel(s: &str) -> Selector {
    Selector::parse(s).expect("valid CSS selector")
}

pub fn is_cloudflare_challenge(code: u16, body: &str) -> bool {
    if code != 403 && code != 503 {
        return false;
    }
    body.contains("challenge-platform") || body.contains("cf-chl") || body.contains("Just a moment")
}

pub fn resolve_url(raw: &str) -> String {
    let trimmed = raw.trim();
    if trimmed.is_empty() {
        return String::new();
    }
    let lower = trimmed.to_ascii_lowercase();
    if lower.starts_with("http://") || lower.starts_with("https://") {
        return trimmed.to_string();
    }
    if trimmed.starts_with("//") {
        return format!("https:{trimmed}");
    }
    Url::parse(BASE_URL)
        .and_then(|base| base.join(trimmed))
        .map(|u| u.to_string())
        .unwrap_or_else(|_| trimmed.to_string())
}

fn element_text(el: ElementRef<'_>) -> String {
    el.text().collect::<Vec<_>>().join("").replace('\u{00a0}', " ").trim().to_string()
}

fn extract_vod_id(href: &str) -> Option<String> {
    vod_id_re()
        .captures(href)
        .and_then(|c| c.get(1))
        .map(|m| m.as_str().to_string())
}

fn extract_bg_url(style: &str) -> Option<String> {
    bg_url_re()
        .captures(style)
        .and_then(|c| c.get(1))
        .map(|m| m.as_str().trim().to_string())
}

fn extract_img_url(img: ElementRef<'_>) -> Option<String> {
    if let Some(ds) = img.value().attr("data-src") {
        let t = ds.trim();
        if !t.is_empty() && !t.to_ascii_lowercase().starts_with("data:") {
            return Some(resolve_url(t));
        }
    }
    if let Some(src) = img.value().attr("src") {
        let t = src.trim();
        if !t.is_empty() && !t.to_ascii_lowercase().starts_with("data:") {
            return Some(resolve_url(t));
        }
    }
    None
}

fn find_section_container<'a>(h2: ElementRef<'a>, h2_sel: &Selector) -> Option<ElementRef<'a>> {
    let mut current = h2;
    let mut best: Option<ElementRef<'a>> = None;
    while let Some(parent_node) = current.parent() {
        let Some(parent) = ElementRef::wrap(parent_node) else {
            break;
        };
        let count = parent.select(h2_sel).count();
        if count == 1 {
            best = Some(parent);
            current = parent;
        } else {
            break;
        }
    }
    best
}

struct MutableVod {
    id: String,
    title: Option<String>,
    poster: Option<String>,
    remark: Option<String>,
}

pub fn parse_home(html: &str) -> Vec<Section> {
    let doc = Html::parse_document(html);
    let mut sections = Vec::new();

    // Top hero carousel slides
    let slide_sel = sel(".slide-time-bj");
    let direct_a_sel = sel("a[href*='/voddetail/']");
    let h3_sel = sel("h3.slide-info-title");
    let bg_sel = sel(".slide-time-img3");
    let type_span_sel = sel(".slide-info-type span");

    let mut hero_items = Vec::new();
    let mut hero_seen = HashSet::new();
    for slide in doc.select(&slide_sel) {
        let Some(link) = slide.children().filter_map(ElementRef::wrap).find(|el| {
            el.value().name() == "a"
                && el
                    .value()
                    .attr("href")
                    .map(|h| h.contains("/voddetail/"))
                    .unwrap_or(false)
        }) else {
            continue;
        };
        let href = link.value().attr("href").unwrap_or("");
        let Some(id) = extract_vod_id(href) else {
            continue;
        };
        if !hero_seen.insert(id.clone()) {
            continue;
        }

        let title = slide
            .select(&h3_sel)
            .next()
            .map(element_text)
            .filter(|s| !s.is_empty())
            .or_else(|| {
                link.value()
                    .attr("title")
                    .map(|s| s.trim().to_string())
                    .filter(|s| !s.is_empty())
            });
        let Some(title) = title else {
            continue;
        };

        let bg_style = slide
            .select(&bg_sel)
            .next()
            .and_then(|el| el.value().attr("style"))
            .unwrap_or("");
        let poster = extract_bg_url(bg_style).map(|u| resolve_url(&u));
        let remark = slide
            .select(&type_span_sel)
            .next()
            .map(element_text)
            .filter(|s| !s.is_empty());

        hero_items.push(Vod {
            id,
            title,
            poster,
            remark,
        });
    }
    if !hero_items.is_empty() {
        sections.push(Section {
            title: "热门推荐".to_string(),
            items: hero_items,
            wide: true,
        });
    }

    // Content sections identified by h2.this-name
    let h2_sel = sel("h2.this-name");
    let img_sel = sel("img");
    let sub_title_sel = sel(".time-title, .pagination-title, .vod-title");
    let remark_sel = sel(".public-list-prb, .vod-sub-text");

    for h2 in doc.select(&h2_sel) {
        let title = element_text(h2);
        if title.is_empty() || title == "友情链接" {
            continue;
        }

        let Some(container) = find_section_container(h2, &h2_sel) else {
            continue;
        };

        let mut order: Vec<String> = Vec::new();
        let mut map: HashMap<String, MutableVod> = HashMap::new();

        for a in container.select(&direct_a_sel) {
            let href = a.value().attr("href").unwrap_or("");
            let Some(id) = extract_vod_id(href) else {
                continue;
            };
            let entry = map.entry(id.clone()).or_insert_with(|| {
                order.push(id.clone());
                MutableVod {
                    id,
                    title: None,
                    poster: None,
                    remark: None,
                }
            });

            if entry.title.is_none() {
                let attr_title = a.value().attr("title").unwrap_or("").trim().to_string();
                let img_alt = a
                    .select(&img_sel)
                    .next()
                    .and_then(|img| img.value().attr("alt"))
                    .map(|alt| alt.replace("封面图", "").replace("海报图片", "").trim().to_string())
                    .unwrap_or_default();
                let sub_title = a
                    .select(&sub_title_sel)
                    .next()
                    .map(element_text)
                    .unwrap_or_default();
                let own_text = element_text(a);

                entry.title = [attr_title, img_alt, sub_title, own_text]
                    .into_iter()
                    .find(|s| !s.is_empty());
            }

            if entry.poster.is_none() {
                if let Some(img) = a.select(&img_sel).next() {
                    entry.poster = extract_img_url(img);
                }
            }

            if entry.remark.is_none() {
                entry.remark = a
                    .select(&remark_sel)
                    .next()
                    .map(element_text)
                    .filter(|s| !s.is_empty());
            }
        }

        let items: Vec<Vod> = order
            .into_iter()
            .filter_map(|id| map.remove(&id))
            .filter_map(|b| {
                let t = b.title?.trim().to_string();
                if t.is_empty() {
                    return None;
                }
                Some(Vod {
                    id: b.id,
                    title: t,
                    poster: b.poster.filter(|p| !p.is_empty()),
                    remark: b.remark.filter(|r| !r.is_empty()),
                })
            })
            .collect();

        if !items.is_empty() {
            sections.push(Section {
                title,
                items,
                wide: false,
            });
        }
    }

    sections
}

fn extract_total_pages(doc: &Html) -> usize {
    let ratio_sel = sel(".page-small .rg10");
    if let Some(el) = doc.select(&ratio_sel).next() {
        let text = element_text(el);
        if let Some(caps) = page_ratio_re().captures(&text) {
            if let Ok(total) = caps[2].parse::<usize>() {
                if total > 0 {
                    return total;
                }
            }
        }
    }
    let page_a_sel = sel("a[href*='/page/']");
    let mut max_page = 1usize;
    for a in doc.select(&page_a_sel) {
        if let Some(href) = a.value().attr("href") {
            if let Some(caps) = page_num_re().captures(href) {
                if let Ok(p) = caps[1].parse::<usize>() {
                    if p > max_page {
                        max_page = p;
                    }
                }
            }
        }
    }
    max_page
}

pub fn parse_list(html: &str) -> PagedList {
    let doc = Html::parse_document(html);
    let box_sel = sel("div.public-list-box");
    let link_sel = sel("a.public-list-exp[href*='/voddetail/']");
    let title_sel = sel(".time-title");
    let img_sel = sel("img");
    let remark_sel = sel("span.public-list-prb");

    let mut seen = HashSet::new();
    let mut items = Vec::new();

    for bx in doc.select(&box_sel) {
        let Some(link) = bx.select(&link_sel).next() else {
            continue;
        };
        let href = link.value().attr("href").unwrap_or("");
        let Some(id) = extract_vod_id(href) else {
            continue;
        };
        if !seen.insert(id.clone()) {
            continue;
        }

        let title = link
            .value()
            .attr("title")
            .map(|s| s.trim().to_string())
            .filter(|s| !s.is_empty())
            .or_else(|| bx.select(&title_sel).next().map(element_text).filter(|s| !s.is_empty()))
            .or_else(|| {
                link.select(&img_sel)
                    .next()
                    .and_then(|img| img.value().attr("alt"))
                    .map(|alt| alt.replace("封面图", "").trim().to_string())
                    .filter(|s| !s.is_empty())
            });
        let Some(title) = title else {
            continue;
        };

        let poster = bx.select(&img_sel).next().and_then(extract_img_url);
        let remark = bx
            .select(&remark_sel)
            .next()
            .map(element_text)
            .filter(|s| !s.is_empty());

        items.push(Vod {
            id,
            title,
            poster,
            remark,
        });
    }

    PagedList {
        items,
        total_pages: extract_total_pages(&doc),
    }
}

pub fn parse_search(html: &str) -> PagedList {
    let doc = Html::parse_document(html);
    let box_sel = sel("div.search-box");
    let primary_link_sel = sel("a.public-list-exp[href*='/voddetail/']");
    let fallback_link_sel = sel("a[href*='/voddetail/']");
    let thumb_txt_sel = sel(".thumb-txt");
    let img_sel = sel("img");
    let remark_sel = sel(".public-list-prb");

    let mut seen = HashSet::new();
    let mut items = Vec::new();

    for bx in doc.select(&box_sel) {
        let Some(link) = bx
            .select(&primary_link_sel)
            .next()
            .or_else(|| bx.select(&fallback_link_sel).next())
        else {
            continue;
        };
        let href = link.value().attr("href").unwrap_or("");
        let Some(id) = extract_vod_id(href) else {
            continue;
        };
        if !seen.insert(id.clone()) {
            continue;
        }

        let title = bx
            .select(&thumb_txt_sel)
            .next()
            .map(element_text)
            .filter(|s| !s.is_empty())
            .or_else(|| {
                link.value()
                    .attr("title")
                    .map(|s| s.trim().to_string())
                    .filter(|s| !s.is_empty())
            })
            .or_else(|| {
                bx.select(&img_sel)
                    .next()
                    .and_then(|img| img.value().attr("alt"))
                    .map(|alt| alt.replace("封面图", "").trim().to_string())
                    .filter(|s| !s.is_empty())
            });
        let Some(title) = title else {
            continue;
        };

        let poster = bx.select(&img_sel).next().and_then(extract_img_url);
        let remark = bx
            .select(&remark_sel)
            .next()
            .map(element_text)
            .filter(|s| !s.is_empty());

        items.push(Vod {
            id,
            title,
            poster,
            remark,
        });
    }

    PagedList {
        items,
        total_pages: extract_total_pages(&doc),
    }
}

pub fn parse_detail(html: &str, id: &str) -> VodDetail {
    let doc = Html::parse_document(html);
    let title = doc
        .select(&sel("h1.slide-info-title"))
        .next()
        .map(element_text)
        .unwrap_or_default();
    let poster = doc
        .select(&sel(".detail-pic img"))
        .next()
        .and_then(extract_img_url);
    let score = doc
        .select(&sel(".detail-score .fraction"))
        .next()
        .map(element_text)
        .filter(|s| !s.is_empty());
    let info_lines: Vec<String> = doc
        .select(&sel(".detail-info .slide-info"))
        .map(element_text)
        .filter(|s| !s.is_empty())
        .collect();
    let desc = doc
        .select(&sel("#height_limit"))
        .next()
        .map(element_text)
        .filter(|s| !s.is_empty());

    let tab_names: Vec<String> = doc
        .select(&sel(".anthology-tab a.swiper-slide"))
        .map(element_text)
        .collect();

    let box_sel = sel(".anthology-list-box");
    let ep_a_sel = sel("ul.anthology-list-play li a");

    let mut sources = Vec::new();
    for (i, bx) in doc.select(&box_sel).enumerate() {
        let mut episodes = Vec::new();
        for a in bx.select(&ep_a_sel) {
            let href = a.value().attr("href").unwrap_or("");
            let Some(caps) = play_href_re().captures(href) else {
                continue;
            };
            let (Ok(sid), Ok(nid)) = (caps[2].parse::<i32>(), caps[3].parse::<i32>()) else {
                continue;
            };
            let text = element_text(a);
            let name = if text.is_empty() {
                format!("第{nid}集")
            } else {
                text
            };
            episodes.push(Episode { name, sid, nid });
        }
        if !episodes.is_empty() {
            let name = tab_names
                .get(i)
                .filter(|s| !s.is_empty())
                .cloned()
                .unwrap_or_else(|| format!("线路{}", i + 1));
            sources.push(PlaySource { name, episodes });
        }
    }

    VodDetail {
        id: id.to_string(),
        title,
        poster,
        score,
        info_lines,
        desc,
        sources,
    }
}

pub fn parse_player_config(html: &str) -> Result<PlayerConfig> {
    let start_idx = html
        .find("let ConFig=")
        .or_else(|| html.find("ConFig="))
        .ok_or_else(|| anyhow!("未找到播放器配置"))?;
    let brace_rel = html[start_idx..]
        .find('{')
        .ok_or_else(|| anyhow!("播放器配置格式异常"))?;
    let brace_start = start_idx + brace_rel;

    let json_str = extract_balanced_json(html, brace_start)
        .ok_or_else(|| anyhow!("播放器配置解析失败"))?;
    let val: Value = serde_json::from_str(json_str)?;

    let inline_url = val
        .get("url")
        .and_then(Value::as_str)
        .map(str::trim)
        .filter(|s| !s.is_empty())
        .map(resolve_url);

    let mt = val
        .get("mt")
        .and_then(Value::as_str)
        .map(str::trim)
        .filter(|s| !s.is_empty())
        .map(str::to_string);

    let ad_duration_ms = val
        .get("ad_duration_ms")
        .and_then(|v| {
            v.as_u64()
                .or_else(|| v.as_f64().map(|f| f.max(0.0) as u64))
                .or_else(|| v.as_str().and_then(|s| s.parse::<u64>().ok()))
        })
        .unwrap_or(0);

    let ads = val.get("config").and_then(|c| c.get("ads"));
    let ads_state = ads
        .and_then(|a| a.get("state"))
        .and_then(Value::as_str)
        .unwrap_or("0");
    let preroll_url = if ads_state == "1" {
        ads.and_then(|a| a.get("vod"))
            .and_then(|v| v.get("time"))
            .and_then(Value::as_str)
            .map(str::trim)
            .filter(|s| s.starts_with("http://") || s.starts_with("https://") || s.starts_with('/'))
            .map(resolve_url)
    } else {
        None
    };

    let name = val
        .get("MesData")
        .and_then(|m| m.get("name"))
        .and_then(Value::as_str)
        .map(str::trim)
        .unwrap_or("")
        .to_string();

    Ok(PlayerConfig {
        inline_url,
        mt,
        ad_duration_ms,
        preroll_url,
        name,
    })
}

fn extract_balanced_json(text: &str, start: usize) -> Option<&str> {
    let bytes = text.as_bytes();
    let mut depth = 0i32;
    let mut in_string = false;
    let mut escaped = false;

    for (offset, &b) in bytes[start..].iter().enumerate() {
        if in_string {
            if escaped {
                escaped = false;
            } else if b == b'\\' {
                escaped = true;
            } else if b == b'"' {
                in_string = false;
            }
        } else {
            match b {
                b'"' => in_string = true,
                b'{' => depth += 1,
                b'}' => {
                    depth -= 1;
                    if depth == 0 {
                        return Some(&text[start..=start + offset]);
                    }
                }
                _ => {}
            }
        }
    }
    None
}

#[cfg(test)]
mod tests {
    use super::*;
    use std::path::PathBuf;

    fn load_fixture(name: &str) -> String {
        let path = PathBuf::from(env!("CARGO_MANIFEST_DIR"))
            .join("../android-tv/app/src/test/resources/fixtures")
            .join(name);
        std::fs::read_to_string(&path)
            .unwrap_or_else(|e| panic!("failed to read fixture {:?}: {e}", path))
    }

    #[test]
    fn test_parse_home() {
        let sections = parse_home(&load_fixture("home.html"));
        assert!(sections.len() >= 8, "expected >= 8 sections, got {}", sections.len());
        assert!(
            sections.iter().any(|s| s.title == "最新电影"),
            "missing 最新电影 in {:?}",
            sections.iter().map(|s| &s.title).collect::<Vec<_>>()
        );
        let big_sections: Vec<_> = sections.iter().filter(|s| s.items.len() >= 5).collect();
        assert!(big_sections.len() >= 5, "expected >= 5 big sections, got {}", big_sections.len());
        for sec in &big_sections {
            for item in &sec.items {
                assert!(!item.title.trim().is_empty(), "empty title in {} ({})", sec.title, item.id);
            }
        }
        let poster_sections: Vec<_> = big_sections
            .into_iter()
            .filter(|s| !s.title.ends_with("榜单"))
            .collect();
        assert!(poster_sections.len() >= 5);
        for sec in poster_sections {
            for item in &sec.items {
                let poster = item.poster.as_deref().unwrap_or_else(|| {
                    panic!("null poster in {} ({})", sec.title, item.id)
                });
                assert!(
                    poster.starts_with("https://"),
                    "poster not https in {} ({}): {}",
                    sec.title,
                    item.id,
                    poster
                );
            }
        }
    }

    #[test]
    fn test_parse_list() {
        let res = parse_list(&load_fixture("show.html"));
        assert_eq!(res.items.len(), 40);
        let unique: HashSet<_> = res.items.iter().map(|v| &v.id).collect();
        assert_eq!(unique.len(), 40);
        assert!(res.total_pages > 1, "expected total_pages > 1, got {}", res.total_pages);
    }

    #[test]
    fn test_parse_search() {
        let res = parse_search(&load_fixture("search.html"));
        assert!(res.items.len() >= 5, "expected >= 5 items, got {}", res.items.len());
        assert!(res.items.iter().any(|v| v.id == "122"), "expected id 122");
    }

    #[test]
    fn test_parse_detail() {
        let detail = parse_detail(&load_fixture("detail.html"), "203689");
        assert_eq!(detail.title, "现在就出发第四季");
        assert_eq!(detail.sources.len(), 2);
        assert_eq!(detail.sources[0].name, "高性能");
        assert_eq!(detail.sources[1].name, "投屏版");
        assert!(
            detail.sources[0].episodes.len() > 100,
            "expected > 100 episodes, got {}",
            detail.sources[0].episodes.len()
        );
        assert_eq!(detail.sources[0].episodes[0].sid, 1);
        assert_eq!(detail.sources[0].episodes[0].nid, 1);
    }

    #[test]
    fn test_parse_player_config() {
        let cfg = parse_player_config(&load_fixture("ec_203689-1-1.html")).unwrap();
        assert!(cfg.mt.as_deref().map(|s| !s.is_empty()).unwrap_or(false));
        assert!(cfg.ad_duration_ms > 0);
        assert!(cfg.name.starts_with("现在就出发第四季"), "unexpected name: {}", cfg.name);
    }
}

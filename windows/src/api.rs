use std::sync::OnceLock;
use std::time::Duration;

use anyhow::{anyhow, Result};
use reqwest::header::{HeaderMap, HeaderValue, ACCEPT_LANGUAGE, ORIGIN, REFERER, USER_AGENT};
use reqwest::Client;
use serde_json::Value;
use url::form_urlencoded;

use crate::models::{PagedList, PlayerConfig, Section, VodDetail};
use crate::parser;

pub const BASE_URL: &str = "https://huavod.com";
pub const DESKTOP_USER_AGENT: &str =
    "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36";

pub struct HuavodApi {
    client: Client,
}

impl HuavodApi {
    pub fn global() -> &'static Self {
        static API: OnceLock<HuavodApi> = OnceLock::new();
        API.get_or_init(|| {
            let mut headers = HeaderMap::new();
            headers.insert(USER_AGENT, HeaderValue::from_static(DESKTOP_USER_AGENT));
            headers.insert(ACCEPT_LANGUAGE, HeaderValue::from_static("zh-CN,zh;q=0.9"));

            let client = Client::builder()
                .default_headers(headers)
                .cookie_store(true)
                .connect_timeout(Duration::from_secs(15))
                .timeout(Duration::from_secs(25))
                .build()
                .expect("failed to build reqwest client");

            Self { client }
        })
    }

    pub fn client(&self) -> &Client {
        &self.client
    }

    async fn get_text(&self, url: &str, referer: Option<&str>) -> Result<String> {
        let mut req = self.client.get(url);
        if let Some(r) = referer {
            req = req.header(REFERER, r);
        }
        let resp = req.send().await?;
        let status = resp.status().as_u16();
        let text = resp.text().await?;
        if parser::is_cloudflare_challenge(status, &text) {
            return Err(anyhow!("网站开启了人机验证，请稍后再试"));
        }
        if !(200..300).contains(&status) {
            return Err(anyhow!("HTTP {status}"));
        }
        Ok(text)
    }

    pub async fn home(&self) -> Result<Vec<Section>> {
        let html = self.get_text(&format!("{BASE_URL}/"), None).await?;
        Ok(parser::parse_home(&html))
    }

    pub async fn category(&self, type_id: i32, page: usize) -> Result<PagedList> {
        let url = format!("{BASE_URL}/vodshow/{type_id}/page/{page}.html");
        let html = self.get_text(&url, None).await?;
        Ok(parser::parse_list(&html))
    }

    pub async fn search(&self, wd: &str, page: usize) -> Result<PagedList> {
        let encoded: String = form_urlencoded::byte_serialize(wd.trim().as_bytes())
            .collect::<String>()
            .replace('+', "%20");
        let url = format!("{BASE_URL}/vodsearch/page/{page}/wd/{encoded}.html");
        let html = self.get_text(&url, None).await?;
        Ok(parser::parse_search(&html))
    }

    pub async fn detail(&self, id: &str) -> Result<VodDetail> {
        let url = format!("{BASE_URL}/voddetail/{id}.html");
        let html = self.get_text(&url, None).await?;
        Ok(parser::parse_detail(&html, id))
    }

    pub async fn player_config(&self, id: &str, sid: i32, nid: i32) -> Result<PlayerConfig> {
        let episode = format!("{id}-{sid}-{nid}");
        let url = format!("{BASE_URL}/Player/ec?episode={episode}");
        let referer = format!("{BASE_URL}/vodplay/{episode}.html");
        let html = self.get_text(&url, Some(&referer)).await?;
        parser::parse_player_config(&html)
    }

    pub async fn resolve_url(&self, mt: &str, episode: &str) -> Result<String> {
        let mut last_error = "解析失败".to_string();
        let referer = format!("{BASE_URL}/Player/ec?episode={episode}");

        for attempt in 0..5 {
            let resp = self
                .client
                .post(format!("{BASE_URL}/Player/resolveUrl"))
                .header(ORIGIN, BASE_URL)
                .header(REFERER, &referer)
                .form(&[("token", mt)])
                .send()
                .await?;
            let status = resp.status().as_u16();
            let text = resp.text().await?;
            if parser::is_cloudflare_challenge(status, &text) {
                return Err(anyhow!("网站开启了人机验证，请稍后再试"));
            }
            if !(200..300).contains(&status) {
                return Err(anyhow!("HTTP {status}"));
            }

            let json: Value = serde_json::from_str(&text)?;
            if json.get("code").and_then(Value::as_i64).unwrap_or(0) == 1 {
                if let Some(u) = json
                    .get("data")
                    .and_then(|d| d.get("url"))
                    .and_then(Value::as_str)
                    .map(str::trim)
                    .filter(|s| !s.is_empty())
                {
                    return Ok(parser::resolve_url(u));
                }
                last_error = "未返回播放地址".to_string();
            } else {
                let kind = json.get("error_kind").and_then(Value::as_str).unwrap_or("");
                let msg = json.get("msg").and_then(Value::as_str).unwrap_or("解析失败");
                if kind == "too_early" {
                    last_error = "解析尚未就绪".to_string();
                } else {
                    return Err(anyhow!("{msg}"));
                }
            }

            if attempt < 4 {
                tokio::time::sleep(Duration::from_millis(1500)).await;
            }
        }

        Err(anyhow!("{last_error}"))
    }
}

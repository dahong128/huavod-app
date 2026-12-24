use serde::{Deserialize, Serialize};

#[derive(Clone, Debug, PartialEq, Eq, Serialize, Deserialize)]
pub struct Vod {
    pub id: String,
    pub title: String,
    pub poster: Option<String>,
    pub remark: Option<String>,
}

#[derive(Clone, Debug, PartialEq, Eq, Serialize, Deserialize)]
pub struct Section {
    pub title: String,
    pub items: Vec<Vod>,
    pub wide: bool,
}

#[derive(Clone, Debug, PartialEq, Eq, Serialize, Deserialize)]
pub struct Episode {
    pub name: String,
    pub sid: i32,
    pub nid: i32,
}

#[derive(Clone, Debug, PartialEq, Eq, Serialize, Deserialize)]
pub struct PlaySource {
    pub name: String,
    pub episodes: Vec<Episode>,
}

#[derive(Clone, Debug, PartialEq, Eq, Serialize, Deserialize)]
pub struct VodDetail {
    pub id: String,
    pub title: String,
    pub poster: Option<String>,
    pub score: Option<String>,
    pub info_lines: Vec<String>,
    pub desc: Option<String>,
    pub sources: Vec<PlaySource>,
}

#[derive(Clone, Debug, PartialEq, Eq, Serialize, Deserialize)]
pub struct PagedList {
    pub items: Vec<Vod>,
    pub total_pages: usize,
}

#[derive(Clone, Debug, PartialEq, Eq, Serialize, Deserialize)]
pub struct PlayerConfig {
    pub inline_url: Option<String>,
    pub mt: Option<String>,
    pub ad_duration_ms: u64,
    pub preroll_url: Option<String>,
    pub name: String,
}

#[derive(Clone, Debug, PartialEq, Eq, Serialize, Deserialize)]
pub struct HistoryItem {
    pub id: String,
    pub title: String,
    pub poster: Option<String>,
    pub sid: i32,
    pub nid: i32,
    pub ep_name: String,
    pub ts: u64,
}

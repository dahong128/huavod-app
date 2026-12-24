use std::collections::HashMap;
use std::path::PathBuf;
use std::time::{SystemTime, UNIX_EPOCH};

use serde::{Deserialize, Serialize};

use crate::models::HistoryItem;

const MAX_HISTORY_ITEMS: usize = 30;

#[derive(Default, Clone, Serialize, Deserialize)]
struct PersistedHistory {
    items: Vec<HistoryItem>,
    positions: HashMap<String, f64>,
}

pub struct HistoryStore {
    path: PathBuf,
    data: PersistedHistory,
}

impl HistoryStore {
    pub fn load() -> Self {
        let base = dirs::data_local_dir()
            .unwrap_or_else(|| PathBuf::from("."))
            .join("HuavodApp");
        let _ = std::fs::create_dir_all(&base);
        let path = base.join("history.json");

        let data = std::fs::read_to_string(&path)
            .ok()
            .and_then(|s| serde_json::from_str::<PersistedHistory>(&s).ok())
            .unwrap_or_default();

        Self { path, data }
    }

    fn flush(&self) {
        if let Some(parent) = self.path.parent() {
            let _ = std::fs::create_dir_all(parent);
        }
        if let Ok(json) = serde_json::to_string_pretty(&self.data) {
            let _ = std::fs::write(&self.path, json);
        }
    }

    pub fn list(&self) -> Vec<HistoryItem> {
        let mut items = self.data.items.clone();
        items.sort_by(|a, b| b.ts.cmp(&a.ts));
        items
    }

    pub fn get(&self, id: &str) -> Option<HistoryItem> {
        self.data.items.iter().find(|it| it.id == id).cloned()
    }

    pub fn save(
        &mut self,
        id: &str,
        title: &str,
        poster: Option<&str>,
        sid: i32,
        nid: i32,
        ep_name: &str,
    ) {
        let ts = SystemTime::now()
            .duration_since(UNIX_EPOCH)
            .map(|d| d.as_secs())
            .unwrap_or(0);
        self.data.items.retain(|it| it.id != id);
        self.data.items.insert(
            0,
            HistoryItem {
                id: id.to_string(),
                title: title.to_string(),
                poster: poster.map(str::to_string),
                sid,
                nid,
                ep_name: ep_name.to_string(),
                ts,
            },
        );
        self.data.items.truncate(MAX_HISTORY_ITEMS);
        self.flush();
    }

    fn pos_key(id: &str, sid: i32, nid: i32) -> String {
        format!("{id}_{sid}_{nid}")
    }

    pub fn save_pos(&mut self, id: &str, sid: i32, nid: i32, seconds: f64) {
        if seconds < 0.0 || !seconds.is_finite() {
            return;
        }
        self.data
            .positions
            .insert(Self::pos_key(id, sid, nid), seconds);
        self.flush();
    }

    pub fn get_pos(&self, id: &str, sid: i32, nid: i32) -> f64 {
        self.data
            .positions
            .get(&Self::pos_key(id, sid, nid))
            .copied()
            .unwrap_or(0.0)
    }
}

use std::collections::hash_map::DefaultHasher;
use std::collections::{HashMap, HashSet};
use std::hash::{Hash, Hasher};
use std::num::NonZeroUsize;
use std::path::PathBuf;
use std::sync::{Arc, Mutex};
use std::time::{Duration, Instant};

use gpui::RenderImage;
use image::imageops::FilterType;
use image::{Frame, RgbaImage};
use lru::LruCache;
use smallvec::smallvec;
use tokio::sync::Semaphore;

use crate::api::HuavodApi;

const MEM_CACHE_CAP: usize = 180;
const FAILURE_COOLDOWN: Duration = Duration::from_secs(60);

#[derive(Clone)]
pub struct ImageCache {
    inner: Arc<Inner>,
}

struct Inner {
    disk_dir: PathBuf,
    mem: Mutex<LruCache<String, Arc<RenderImage>>>,
    in_flight: Mutex<HashSet<String>>,
    failed: Mutex<HashMap<String, Instant>>,
    semaphore: Semaphore,
}

impl ImageCache {
    pub fn new() -> Self {
        let disk_dir = dirs::data_local_dir()
            .unwrap_or_else(|| PathBuf::from("."))
            .join("HuavodApp")
            .join("cache")
            .join("posters");
        let _ = std::fs::create_dir_all(&disk_dir);

        Self {
            inner: Arc::new(Inner {
                disk_dir,
                mem: Mutex::new(LruCache::new(NonZeroUsize::new(MEM_CACHE_CAP).unwrap())),
                in_flight: Mutex::new(HashSet::new()),
                failed: Mutex::new(HashMap::new()),
                semaphore: Semaphore::new(6),
            }),
        }
    }

    fn cache_key(url: &str, w: u32, h: u32) -> String {
        format!("{w}x{h}:{url}")
    }

    fn disk_path(&self, key: &str) -> PathBuf {
        let mut hasher = DefaultHasher::new();
        key.hash(&mut hasher);
        self.inner
            .disk_dir
            .join(format!("{:016x}.png", hasher.finish()))
    }

    pub fn get_cached(&self, url: &str, w: u32, h: u32) -> Option<Arc<RenderImage>> {
        let key = Self::cache_key(url, w, h);
        self.inner.mem.lock().ok()?.get(&key).cloned()
    }

    /// Returns true if a background fetch was scheduled.
    pub fn request_load(&self, url: &str, w: u32, h: u32) -> bool {
        let key = Self::cache_key(url, w, h);

        if let Ok(mem) = self.inner.mem.lock() {
            if mem.contains(&key) {
                return false;
            }
        }
        if let Ok(mut failed) = self.inner.failed.lock() {
            if let Some(ts) = failed.get(&key) {
                if ts.elapsed() < FAILURE_COOLDOWN {
                    return false;
                }
                failed.remove(&key);
            }
        }
        if let Ok(mut in_flight) = self.inner.in_flight.lock() {
            if !in_flight.insert(key.clone()) {
                return false;
            }
        }
        true
    }

    pub async fn fetch_and_store(&self, url: String, w: u32, h: u32) -> Option<Arc<RenderImage>> {
        let key = Self::cache_key(&url, w, h);
        let _permit = self.inner.semaphore.acquire().await.ok()?;
        let disk = self.disk_path(&key);

        let raw_bytes = if disk.exists() {
            std::fs::read(&disk).ok()
        } else {
            let resp = HuavodApi::global().client().get(&url).send().await.ok()?;
            if !resp.status().is_success() {
                None
            } else {
                resp.bytes().await.ok().map(|b| b.to_vec())
            }
        };

        let result = raw_bytes.and_then(|bytes| {
            let img = image::load_from_memory(&bytes).ok()?;
            let resized = if disk.exists() {
                img.into_rgba8()
            } else {
                let r = img.resize_to_fill(w, h, FilterType::Triangle).into_rgba8();
                let _ = r.save(&disk);
                r
            };
            Some(rgba_to_gpui_render_image(resized))
        });

        if let Ok(mut in_flight) = self.inner.in_flight.lock() {
            in_flight.remove(&key);
        }

        match result {
            Some(render_img) => {
                if let Ok(mut mem) = self.inner.mem.lock() {
                    mem.put(key, render_img.clone());
                }
                Some(render_img)
            }
            None => {
                if let Ok(mut failed) = self.inner.failed.lock() {
                    failed.insert(key, Instant::now());
                }
                None
            }
        }
    }
}

/// GPUI 0.3 RenderImage expects BGRA pixel order.
fn rgba_to_gpui_render_image(mut rgba: RgbaImage) -> Arc<RenderImage> {
    for pixel in rgba.pixels_mut() {
        let r = pixel[0];
        pixel[0] = pixel[2];
        pixel[2] = r;
    }
    Arc::new(RenderImage::new(smallvec![Frame::new(rgba)]))
}

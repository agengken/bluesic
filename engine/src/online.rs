//! Lagu YouTube Music ("ytm:<alamat>") sebagai lagu biasa: favorit, antrean, playlist.
use super::{text, Engine, Track};
use serde_json::{json, Value};

pub fn is(id: &str) -> bool {
    id.strip_prefix("ytm:")
        .is_some_and(|url| url.starts_with("https://") && url.len() < 500)
}

/// Sampul disimpan di `origin`; alamat halaman diambil dari id.
pub(crate) fn decorate(v: &mut Value, t: &Track) {
    if is(&t.id) {
        v["url"] = json!(&t.id[4..]);
        v["cover"] = json!(t.origin);
        v["name"] = json!(t.title);
    }
}

fn video(id: &str) -> &str {
    id.split_once("v=")
        .map_or(id, |(_, v)| v.split('&').next().unwrap_or(v))
}

impl Engine {
    /// Gabungkan lagu dari akun ke favorit (nama kosong) atau playlist. Hanya menambah.
    pub(crate) fn sync_import(&mut self, a: &Value) {
        let name = text(a, "name").to_owned();
        let mut ids = vec![];
        for item in a["items"].as_array().into_iter().flatten().take(5000) {
            let id = text(item, "id");
            if !is(id) {
                continue;
            }
            let track = Track {
                id: id.to_owned(),
                title: text(item, "title").to_owned(),
                artist: text(item, "artist").to_owned(),
                ms: item["ms"].as_u64().unwrap_or(0),
                origin: text(item, "cover").to_owned(),
                ..Track::default()
            };
            self.tracks.insert(id.to_owned(), track);
            self.remember(id);
            ids.push(id.to_owned());
        }
        let target = if name.is_empty() {
            &mut self.saved.favorites
        } else {
            self.saved.lists.entry(name).or_default()
        };
        // Video yang sama bisa beralamat music.youtube.com atau www.youtube.com.
        for id in ids {
            if !target.iter().any(|x| video(x) == video(&id)) {
                target.push(id);
            }
        }
    }

    /// Daftarkan hasil online. Jika `id` diisi, hasil itu menjadi antrean dan diputar.
    pub(crate) fn online(&mut self, a: &Value) -> Value {
        let mut ids = vec![];
        for item in a["items"].as_array().into_iter().flatten().take(100) {
            let id = text(item, "id");
            if !is(id) {
                continue;
            }
            let track = Track {
                id: id.to_owned(),
                title: text(item, "title").to_owned(),
                artist: text(item, "artist").to_owned(),
                ms: item["ms"].as_u64().unwrap_or(0),
                origin: text(item, "cover").to_owned(),
                ..Track::default()
            };
            self.tracks.insert(id.to_owned(), track);
            ids.push(id.to_owned());
        }
        let Some(at) = ids.iter().position(|i| i == text(a, "id")) else {
            return json!({});
        };
        self.queue = ids;
        self.cursor = at;
        if self.saved.shuffle {
            self.queue.swap(0, at);
            self.cursor = 0;
            self.shuffle(1);
        }
        for id in self.queue.clone() {
            self.remember(&id);
        }
        self.selected()
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn sync_import_merges_without_duplicates() {
        let mut e = Engine::default();
        let id = "ytm:https://www.youtube.com/watch?v=abc";
        let items = json!([{"id":id,"title":"A"}]);
        for name in ["", "", "Mix"] {
            e.dispatch(json!({"op":"syncImport","name":name,"items":items}));
        }
        assert_eq!(e.saved.favorites, vec![id.to_owned()]);
        assert_eq!(e.saved.lists["Mix"].len(), 1);
    }

    #[test]
    fn online_song_can_be_played_and_liked() {
        let mut e = Engine::default();
        let id = "ytm:https://www.youtube.com/watch?v=abc";
        let r = e.dispatch(json!({"op":"online","id":id,"items":[{"id":id,"title":"A","cover":"c"}]}));
        assert_eq!(r["play"]["cover"], "c");
        e.dispatch(json!({"op":"like","id":id}));
        assert_eq!(e.song(id)["liked"], true);
    }
}

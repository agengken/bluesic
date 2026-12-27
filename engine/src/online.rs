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

pub(super) fn video(id: &str) -> &str {
    id.split_once("v=")
        .map_or(id, |(_, v)| v.split('&').next().unwrap_or(v))
}

impl Engine {
    // Local titles can be edited. Only the remote ID identifies a linked playlist.
    pub(crate) fn bind_playlist(&mut self, title: &str, remote: &str, created: bool) -> Value {
        if remote.is_empty() || title.is_empty() {
            return json!({"error":"ID atau judul playlist kosong"});
        }
        if let Some((name, _)) = self.saved.playlist_ids.iter().find(|(_, id)| *id == remote) {
            return json!({"name":name});
        }
        let mut name = title.chars().take(50).collect::<String>();
        if created {
            if !self.saved.lists.contains_key(title) || self.saved.playlist_ids.contains_key(title) {
                return json!({"error":"Playlist lokal berubah"});
            }
        } else {
            let mut n = 2;
            while self.saved.lists.keys().any(|x| x.to_lowercase() == name.to_lowercase()) {
                let suffix = format!(" ({n})");
                name = title.chars().take(50 - suffix.len()).collect::<String>() + &suffix;
                n += 1;
            }
            self.saved.lists.insert(name.clone(), vec![]);
        }
        self.saved.playlist_ids.insert(name.clone(), remote.to_owned());
        json!({"name":name})
    }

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
        let mut seen: std::collections::HashSet<String> =
            target.iter().map(|x| video(x).to_owned()).collect();
        for id in ids {
            if seen.insert(video(&id).to_owned()) {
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
    fn playlist_identity_survives_rename_and_reload() {
        let mut e = Engine::default();
        e.dispatch(json!({"op":"create","name":"Mix"}));
        assert_eq!(e.bind_playlist("Mix", "PL1", false)["name"], "Mix (2)");
        assert_eq!(e.bind_playlist("Mix", "PL2", false)["name"], "Mix (3)");
        e.dispatch(json!({"op":"rename","old":"Mix (2)","name":"Rock"}));
        e.saved = serde_json::from_str(&serde_json::to_string(&e.saved).unwrap()).unwrap();
        assert_eq!(e.bind_playlist("Jazz", "PL1", false)["name"], "Rock");
        assert_eq!(e.bind_playlist("Mix", "PL3", true)["name"], "Mix");
        e.dispatch(json!({"op":"delete","name":"Rock"}));
        assert_eq!(e.bind_playlist("Jazz", "PL1", false)["name"], "Jazz");
        assert_eq!(e.saved.playlist_ids.len(), 3);
    }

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

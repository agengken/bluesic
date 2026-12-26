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

impl Engine {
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
    fn online_song_can_be_played_and_liked() {
        let mut e = Engine::default();
        let id = "ytm:https://www.youtube.com/watch?v=abc";
        let r = e.dispatch(json!({"op":"online","id":id,"items":[{"id":id,"title":"A","cover":"c"}]}));
        assert_eq!(r["play"]["cover"], "c");
        e.dispatch(json!({"op":"like","id":id}));
        assert_eq!(e.song(id)["liked"], true);
    }
}

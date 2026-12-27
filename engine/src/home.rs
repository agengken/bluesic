// A deterministic daily mix, repeat plays and recommendations without a server.
use super::{Engine, Track};
use serde_json::{json, Value};
use std::collections::HashSet;

// Only consider the first two visible cards. Never resolve audio for local files.
fn warm_cards(recent: &[Value]) -> Vec<&Value> {
    let mut seen = HashSet::new();
    recent.iter().take(2).filter(|row| {
        let id = row["id"].as_str().unwrap_or_default();
        super::online::is(id) && row["offline"] != true && seen.insert(id)
    }).collect()
}

#[test]
fn only_visible_streams_are_warmed() {
    let a = json!({"id":"ytm:https://www.youtube.com/watch?v=one"});
    let b = json!({"id":"ytm:https://www.youtube.com/watch?v=two"});
    let local = json!({"id":"content://music/1"});
    let saved = json!({"id":a["id"], "offline":true});
    assert!(warm_cards(&[local.clone(), saved, a.clone()]).is_empty());
    assert_eq!(warm_cards(&[local,a.clone(),b.clone()]), vec![&a]);
    assert_eq!(warm_cards(&[a.clone(),a.clone()]), vec![&a]);
    assert_eq!(warm_cards(&[a.clone(),b.clone()]), vec![&a,&b]);
}

impl Engine {
    pub(super) fn daily(&self, day: i64) -> Vec<String> {
        let mut seen = HashSet::new();
        let mut ids: Vec<_> = self
            .library
            .iter()
            .chain(&self.saved.downloads)
            .chain(&self.saved.streams)
            .chain(&self.saved.favorites)
            .filter(|id| seen.insert(*id) && self.tracks.get(*id).is_some_and(Track::playable))
            .cloned()
            .collect();
        ids.sort_by_cached_key(|id| {
            let seed = (day as u64).wrapping_mul(0x9e3779b1);
            let n = id
                .as_bytes()
                .iter()
                .fold(seed, |x, b| (x ^ (*b as u64)).wrapping_mul(0x100000001b3));
            let mixed = (n ^ (n >> 30)).wrapping_mul(0xbf58476d1ce4e5b9);
            let penalty = if self.saved.recent.iter().take(4).any(|r| r == id) {
                1
            } else {
                0
            };
            (penalty, mixed)
        });
        ids.truncate(30);
        ids
    }
    pub(super) fn home(&self, hour: usize, day: i64) -> Value {
        let greeting = match hour {
            4..=10 => "Selamat pagi",
            11..=14 => "Selamat siang",
            15..=17 => "Selamat sore",
            _ => "Selamat malam",
        };
        let count = self.daily(day).len();
        let recent: Vec<_> = self
            .saved
            .recent
            .iter()
            .filter(|i| self.tracks.get(*i).is_some_and(Track::playable))
            .take(8)
            .map(|i| self.song(i))
            .collect();
        let mut albums = vec![];
        let mut used = HashSet::new();
        for t in self.library.iter().filter_map(|k| self.tracks.get(k)) {
            if !t.album.is_empty() && used.insert(&t.album) {
                albums.push(self.song(&t.id));
                if albums.len() == 8 {
                    break;
                }
            }
        }
        json!({"greeting":greeting,"mix":count,"recent":recent,"warm":warm_cards(&recent),"albums":albums,
         "shortcuts":[["fav","Favorit",self.saved.favorites.len()],["downloads","Unduhan",self.saved.downloads.len()],["playlists","Playlist",self.saved.lists.len()],["all","Di HP",self.library.len()]],
         "moods":[["Senja","acoustic guitar music"],["Fokus","lofi piano"],["Energi","electronic dance music"],["Hujan","rain piano"]],
         "genre":["Jazz","Gamelan","Piano","Synthwave","Reggae","Ambient","Rock","Hip hop"]})
    }
}

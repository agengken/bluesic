//! The player model lives here, independently of Android and the audio output device.
#[cfg(target_os = "android")]
mod cutout;
mod discovery;
mod home;
mod lyric;
mod listening;
mod mixer;
mod online;
mod playlist;
mod search;
mod transfer;
use serde::{Deserialize, Serialize};
use serde_json::{json, Value};
use std::collections::{BTreeMap, HashMap, HashSet};
use std::sync::{Mutex, OnceLock};
use std::time::{SystemTime, UNIX_EPOCH};

#[derive(Clone, Default, Deserialize, Serialize, Debug)]
#[serde(default)]
struct Track {
    id: String,
    title: String,
    artist: String,
    album: String,
    ms: u64,
    origin: String,
}
impl Track {
    fn local(&self) -> bool {
        self.id.starts_with("content://")
    }
    fn playable(&self) -> bool {
        self.local() || online::is(&self.id) || discovery::stream(&self.id)
    }
    fn matches(&self, terms: &[&str]) -> bool {
        if terms.is_empty() {
            return true;
        }
        let file = if self.local() {
            self.origin.as_str()
        } else {
            ""
        };
        let key = discovery::key(&format!(
            "{} {} {} {}",
            self.title, self.artist, self.album, file
        ));
        terms.iter().all(|x| key.contains(x))
    }
}
#[derive(Default, Deserialize, Serialize)]
#[serde(default)]
struct Store {
    listening: listening::Listening,
    account: String,
    #[serde(skip_serializing_if = "HashMap::is_empty")]
    other_collections: HashMap<String, Store>,
    favorites: Vec<String>,
    lists: BTreeMap<String, Vec<String>>,
    playlist_ids: BTreeMap<String, String>,
    recent: Vec<String>,
    hidden: HashSet<String>,
    videos: HashMap<String, Track>,
    counts: HashMap<String, u64>,
    days: BTreeMap<i64, u64>,
    history: Vec<String>,
    last: String,
    upcoming: Vec<String>,
    speed: usize,
    tone: usize,
    theme: usize,
    repeat: usize,
    shuffle: bool,
    still: bool,
    lock_lyrics: bool,
    style: usize,
    fade: usize,
    font: usize,
    compressor: bool,
    no_ambient: bool,
    downloads: Vec<String>,
    streams: Vec<String>,
}
#[derive(Default)]
struct Engine {
    saved: Store,
    tracks: HashMap<String, Track>,
    library: Vec<String>,
    net: Vec<String>,
    queue: Vec<String>,
    cursor: usize,
    lines: Vec<lyric::Line>,
    seed: u64,
    sleep_until: u64,
    scanned: bool,
}
fn text<'a>(v: &'a Value, key: &str) -> &'a str {
    v[key].as_str().unwrap_or_default()
}
fn num(v: &Value, key: &str) -> usize {
    v[key].as_u64().unwrap_or(0) as usize
}
fn push_first(list: &mut Vec<String>, id: &str, limit: usize) {
    list.retain(|i| i != id);
    list.insert(0, id.to_string());
    list.truncate(limit);
}
fn speeds() -> [f64; 6] {
    [1., 0.75, 0.9, 1.1, 1.25, 1.5]
}
impl Engine {
    fn reload_profile(&mut self) {
        self.lines.clear();
        self.net.clear();
        self.sleep_until = 0;
        self.tracks.retain(|_, t| t.local());
        self.tracks.extend(self.saved.videos.clone());
        self.queue = self.saved.upcoming.iter().filter(|id| self.tracks.contains_key(*id)).cloned().collect();
        if self.tracks.contains_key(&self.saved.last) && !self.queue.contains(&self.saved.last) {
            self.queue.insert(0, self.saved.last.clone());
        }
        self.cursor = self.queue.iter().position(|id| id == &self.saved.last).unwrap_or(0);
    }
    fn current(&self) -> &str {
        self.queue
            .get(self.cursor)
            .map(String::as_str)
            .unwrap_or("")
    }
    fn preference_key(id: &str) -> &str {
        if online::is(id) { online::video(id) } else { id }
    }
    fn hidden(&self, id: &str) -> bool {
        self.saved.hidden.contains(Self::preference_key(id))
    }
    fn shuffle(&mut self, from: usize) {
        if self.queue.len() <= from + 1 { return; }
        if self.seed == 0 {
            self.seed = SystemTime::now()
                .duration_since(UNIX_EPOCH)
                .unwrap_or_default()
                .as_nanos() as u64
                | 1;
        }
        for i in (from.saturating_add(1)..self.queue.len()).rev() {
            self.seed ^= self.seed << 13;
            self.seed ^= self.seed >> 7;
            self.seed ^= self.seed << 17;
            let j = from + (self.seed as usize % (i + 1 - from));
            self.queue.swap(i, j);
        }
        // Preserve the played prefix. Within the randomized tail, defer the
        // last few listens and break artist runs with a bounded look-ahead.
        let tail = &mut self.queue[from..];
        let recent: HashSet<_> = self.saved.recent.iter()
            .take((tail.len()/3).clamp(1, 8)).map(|id| Self::preference_key(id)).collect();
        tail.sort_by_key(|id| recent.contains(Self::preference_key(id)));
        let artist = |id: &str| self.tracks.get(id).map(|t| t.artist.as_str()).unwrap_or("");
        for i in from.max(1)..self.queue.len() {
            let prev = artist(&self.queue[i-1]);
            if prev.is_empty() || artist(&self.queue[i]) != prev { continue; }
            let delayed = recent.contains(Self::preference_key(&self.queue[i]));
            if let Some(j) = (i+1..(i+9).min(self.queue.len())).find(|&j| {
                artist(&self.queue[j]) != prev &&
                    (delayed || !recent.contains(Self::preference_key(&self.queue[j])))
            }) {
                self.queue.swap(i, j);
            }
        }
    }
    fn song(&self, id: &str) -> Value {
        match self.tracks.get(id) {
            Some(s) => {
                let mut v = json!(s);
                v["offline"] = json!(self.saved.downloads.iter().any(|i| i == id));
                v["liked"] = json!(self.saved.favorites.iter().any(|x| x == id));
                v["hidden"] = json!(self.hidden(id));
                v["plays"] = json!(self.saved.counts.get(id).copied().unwrap_or(0));
                online::decorate(&mut v, s);
                v
            }
            None => Value::Null,
        }
    }
    fn ids(&self, args: &Value) -> Vec<String> {
        let name = text(args, "name");
        let src = text(args, "src");
        let key = text(args, "q").to_lowercase();
        let norm = key
            .split_whitespace()
            .map(discovery::key)
            .collect::<Vec<_>>();
        let terms: Vec<_> = norm.iter().map(String::as_str).collect();
        let empty = vec![];
        let mut combined = vec![];
        if matches!(src, "top" | "artist" | "album" | "everything" | "device") {
            let mut seen = HashSet::new();
            for i in self
                .library
                .iter()
                .chain(&self.saved.recent)
                .chain(&self.saved.downloads)
                .chain(&self.saved.streams)
                .chain(&self.saved.favorites)
                .chain(&self.net)
            {
                if src == "device"
                    && !i.starts_with("content://")
                    && !self.saved.downloads.contains(i)
                    && !self.saved.streams.contains(i)
                {
                    continue;
                }
                if seen.insert(i) && self.tracks.get(i).is_some_and(Track::playable) {
                    combined.push(i.clone());
                }
            }
        }
        if matches!(src, "mood0" | "mood1" | "mood2" | "mood3") {
            let hints = match src {
                "mood0" => "acoustic|akustik|sunset|senja|jazz|folk|slow",
                "mood1" => "piano|instrumental|lofi|lo-fi|focus|fokus",
                "mood2" => "dance|rock|edm|energi|remix|workout|electro",
                _ => "rain|hujan|ambient|chill|sleep|tidur",
            };
            return self.ids(&json!({"src":"everything"})).into_iter().filter(|id| {
                if self.hidden(id) { return false; }
                let t = &self.tracks[id];
                let metadata=format!("{} {} {}",t.title,t.artist,t.album).to_lowercase();
                hints.split('|').any(|hint|metadata.contains(hint))
            }).collect();
        }
        if matches!(src, "made" | "weekly" | "timeMix" | "repeatMix" | "capsule" | "flow") {
            return self.mix(src, args["day"].as_i64().unwrap_or(0), num(args,"hour"));
        }
        if src == "daily" {
            return self.daily(args["day"].as_i64().unwrap_or(0));
        }
        let source = match src {
            "downloads" => &self.saved.downloads,
            "streams" => &self.saved.streams,
            "top" | "album" | "artist" | "everything" | "device" => &combined,
            "net" => &self.net,
            "fav" => &self.saved.favorites,
            "recent" => &self.saved.recent,

            "list" => self.saved.lists.get(name).unwrap_or(&empty),
            "queue" => &self.queue,
            _ => &self.library,
        };
        if !key.is_empty() && matches!(src, "device" | "everything") {
            let q = discovery::key(&key);
            let mut ranked: Vec<_> = source
                .iter()
                .filter_map(|i| {
                    let t = self.tracks.get(i)?;
                    let extra = format!(
                        "{} {} {}",
                        t.artist,
                        t.album,
                        if t.local() { &t.origin } else { "" }
                    );
                    search::score(&terms, &q, &t.title, &extra).map(|v| (v, i))
                })
                .collect();
            ranked.sort_by_key(|v| v.0);
            return ranked.into_iter().map(|(_, id)| id.clone()).collect();
        }
        let mut list=source.iter().filter(|id|self.tracks.get(*id).is_some_and(|t|
            match src {"album"=>t.album==name,"artist"=>t.artist==name,"top"=>self.saved.counts.contains_key(*id),_=>true}
            && t.matches(&terms))).cloned().collect::<Vec<_>>();
        if src == "top" {
            list.sort_by_key(|i| std::cmp::Reverse(self.saved.counts.get(i).copied().unwrap_or(0)));
        }
        list
    }
    fn state(&self, day: i64) -> Value {
        let s = &self.saved;
        let mut d = day;
        if !s.days.contains_key(&d) {
            d -= 1
        }
        let mut streak = 0;
        while s.days.contains_key(&d) {
            streak += 1;
            d -= 1;
        }
        let lists: Vec<_> = s
            .lists
            .iter()
            .map(|(k, v)| json!({"name":k,"size":v.len(),"playlistId":s.playlist_ids.get(k)}))
            .collect();
        json!({"hiddenCount":s.hidden.len(),"count":self.library.len(),"fav":s.favorites.len(),"lists":lists,"history":s.history,
            "plays":s.counts.values().sum::<u64>(),"streak":streak,"today":s.days.get(&day).copied().unwrap_or(0),
            "days":(0..7).rev().map(|x|s.days.get(&(day-x)).copied().unwrap_or(0)).collect::<Vec<_>>(),
            "track":self.song(self.current()),"index":self.cursor,"queue":self.queue.len(),
            "speed":speeds().get(s.speed).unwrap_or(&1.0),"speedIndex":s.speed,"tone":s.tone,"theme":s.theme,
            "repeat":s.repeat,"shuffle":s.shuffle,"still":s.still,"lockLyrics":s.lock_lyrics,"sleep":self.sleep_until,
            "scanned":self.scanned,"downloads":s.downloads.len(),"streams":s.streams.len(),"font":s.font,"style":s.style,"fade":s.fade,"compressor":s.compressor,"ambient":!s.no_ambient,
            "month":(0..30).map(|x|s.days.get(&(day-x)).copied().unwrap_or(0)).sum::<u64>(),
            "activeDays":(0..30).filter(|x|s.days.contains_key(&(day-x))).count()})
    }
    fn selected(&mut self) -> Value {
        self.lines.clear();
        let id = self.current().to_owned();
        if id.is_empty() {
            return json!({"error":"Pilih lagu dulu."});
        }
        self.saved.last = id.clone();
        json!({"play":self.song(&id)})
    }
    fn shift(&mut self, op: &str) -> Value {
        let n = self.queue.len();
        if n == 0 {
            return json!({"stop":true});
        }
        match op {
            "prev" => self.cursor = (self.cursor + n - 1) % n,
            "end" if self.saved.repeat == 2 => (),
            _ if self.cursor + 1 < n => self.cursor += 1,
            "end" if self.saved.repeat == 0 => return json!({"stop":true}),
            _ => {
                self.cursor = 0;
                if self.saved.shuffle {
                    self.shuffle(0)
                }
            }
        }
        self.selected()
    }
    fn remember(&mut self, id: &str) {
        if let Some(t) = self.tracks.get(id).filter(|t| !t.local()) {
            self.saved.videos.insert(id.to_owned(), t.clone());
        }
    }
    fn prune(&mut self) {
        let s = &mut self.saved;
        let mut keep: HashSet<&String> = s.downloads.iter().chain(&s.streams)
            .chain(&s.upcoming).chain(&s.favorites).chain(&s.recent)
            .chain(s.lists.values().flatten()).collect();
        keep.insert(&s.last);
        for other in s.other_collections.values() {
            keep.extend(&other.favorites);
            keep.extend(other.lists.values().flatten());
        }
        s.videos.retain(|id, _| keep.contains(id));
        let queued: HashSet<_> = self.queue.iter().chain(&self.net).collect();
        self.tracks.retain(|id, t| t.local() || queued.contains(id) || s.videos.contains_key(id));
    }
    fn save_queue(&mut self) {
        if self.scanned || self.queue.len() > 1 {
            let left = self.cursor.saturating_sub(50);
            self.saved.upcoming = self.queue.iter().skip(left).take(600).cloned().collect();
            for k in self.saved.upcoming.clone() {
                self.remember(&k);
            }
        }
    }
    fn dispatch(&mut self, a: Value) -> Value {
        let op = text(&a, "op");
        let id = text(&a, "id");
        let name = text(&a, "name").trim();
        let value = num(&a, "value");
        let day = a["day"].as_i64().unwrap_or_default();
        match op {
            "elapsed" => {
                self.log_listen(&a, false);
                return json!({});
            }
            "wrapped" => return self.wrapped(value),
            "timeline" => return self.timeline(num(&a, "offset")),
            "extendFlow" => return self.extend_flow(day, num(&a,"hour")),
            "home" => return self.home(value, day),
            "online" => return self.online(&a),
            "visibility" if !id.is_empty() => {
                let key = Self::preference_key(id);
                if a["hidden"] == true {
                    self.saved.hidden.insert(key.to_owned());
                } else {
                    self.saved.hidden.remove(key);
                }
            }
            "resetHidden" => self.saved.hidden.clear(),
            "recommendations" => {
                let rows: Vec<_> = a["items"].as_array().into_iter().flatten()
                    .filter(|row| !self.hidden(text(row,"id"))).take(100).collect();
                return json!({"items": rows});
            }
            "collection" => {
                if id != self.saved.account {
                    self.save_queue();
                    let mut profiles = std::mem::take(&mut self.saved.other_collections);
                    let mut next = profiles.remove(id).unwrap_or_default();
                    // Older versions kept online metadata in the shared store.
                    for key in next.favorites.iter().chain(next.lists.values().flatten()) {
                        if let Some(t) = self.saved.videos.get(key) {
                            next.videos.entry(key.clone()).or_insert_with(|| t.clone());
                        }
                    }
                    next.account = id.to_owned();
                    let previous = std::mem::replace(&mut self.saved, next);
                    profiles.insert(previous.account.clone(), previous);
                    self.saved.other_collections = profiles;
                    self.reload_profile();
                }
                return json!({"account":self.saved.account});
            }
            "bindPlaylist" => return self.bind_playlist(name, id, a["created"] == true),
            "syncImport" => self.sync_import(&a),
            "keepOnline" => {
                if online::is(id) && self.tracks.contains_key(id) {
                    self.remember(id);
                    push_first(&mut self.saved.downloads, id, 1000);
                }
            }
            "mixSettings" => {
                return mixer::settings(
                    self.saved.style,
                    *speeds().get(self.saved.speed).unwrap_or(&1.),
                    self.saved.fade,
                )
            }
            "init" => {
                self.saved = serde_json::from_str(text(&a, "data")).unwrap_or_default();
                self.tracks = self.saved.videos.clone();
                if self
                    .tracks
                    .get(&self.saved.last)
                    .is_some_and(Track::playable)
                {
                    self.queue = vec![self.saved.last.clone()];
                    self.cursor = self
                        .queue
                        .iter()
                        .position(|s| s == &self.saved.last)
                        .unwrap_or(0);
                }
            }
            "save" => {
                self.save_queue();
                return json!({"data":serde_json::to_string(&self.saved).unwrap_or_default()});
            }
            "scan" => {
                let files: Vec<Track> =
                    serde_json::from_value(a["items"].clone()).unwrap_or_default();
                self.library.clear();
                self.tracks.retain(|_, t| !t.local());
                let mut seen = HashSet::new();
                for t in files {
                    if t.local() && seen.insert(t.id.clone()) {
                        self.library.push(t.id.clone());
                        self.tracks.insert(t.id.clone(), t);
                    }
                }
                self.library
                    .sort_by_cached_key(|i| self.tracks[i].title.to_lowercase());
                if !self.scanned
                    && !self.saved.upcoming.is_empty()
                    && self.queue.len() <= 1
                    && self.saved.upcoming.contains(&self.saved.last)
                {
                    self.queue = self.saved.upcoming.clone();
                    self.cursor = self
                        .queue
                        .iter()
                        .position(|i| i == &self.saved.last)
                        .unwrap_or(0);
                }
                let prev = self.current().to_string();
                self.queue.retain(|k| self.tracks.contains_key(k));
                if self.queue.is_empty() {
                    if let Some(k) = self.library.iter().position(|s| s == &self.saved.last) {
                        self.queue = self.library.clone();
                        self.cursor = k;
                    } else {
                        self.cursor = 0;
                    }
                } else {
                    self.cursor = self.queue.iter().position(|x| *x == prev).unwrap_or(0);
                }
                self.scanned = true;
            }
            "net" => {
                self.net.clear();
                self.prune();
                for t in
                    serde_json::from_value::<Vec<Track>>(a["items"].clone()).unwrap_or_default()
                {
                    if discovery::stream(&t.id) && !self.net.contains(&t.id) {
                        self.net.push(t.id.clone());
                        self.tracks.insert(t.id.clone(), t);
                    }
                }
            }
            "stream" | "download" => {
                if !discovery::stream(id) {
                    return json!({"error":"Alamat audio tidak cocok."});
                }
                if op == "stream" {
                    let t = Track {
                        id: id.into(),
                        title: name.chars().take(160).collect(),
                        artist: text(&a, "artist").chars().take(120).collect(),
                        album: "Tautan saya".into(),
                        ..Default::default()
                    };
                    self.tracks.insert(id.into(), t);
                    push_first(&mut self.saved.streams, id, 500);
                } else {
                    if !self.tracks.contains_key(id) {
                        let Ok(t) = serde_json::from_value::<Track>(a["track"].clone()) else {
                            return json!({"error":"Metadata tidak ada."});
                        };
                        if t.id != id {
                            return json!({"error":"Metadata berbeda."});
                        }
                        self.tracks.insert(id.into(), t);
                    }
                    push_first(&mut self.saved.downloads, id, usize::MAX);
                }
                self.remember(id);
            }
            "forgetStream" | "undownload" => {
                if op == "forgetStream" {
                    self.saved.streams.retain(|i| i != id);
                } else {
                    self.saved.downloads.retain(|i| i != id);
                }
                self.prune();
            }
            "nextUp" => {
                let mut i = self.cursor + 1;
                if self.saved.repeat == 2 {
                    i = self.cursor;
                } else if i >= self.queue.len() && self.saved.repeat == 1 && !self.saved.shuffle {
                    i = 0;
                }
                return json!({"track":self.queue.get(i).map(|id|self.song(id))});
            }
            "matchLocal" => {
                let Some(items) = a["items"].as_array() else {
                    return json!({});
                };
                let mut map: HashMap<String, Vec<&Track>> = HashMap::new();
                for t in self
                    .library
                    .iter()
                    .chain(&self.saved.downloads)
                    .chain(&self.saved.streams)
                    .filter_map(|i| self.tracks.get(i))
                {
                    map.entry(discovery::key(&t.title)).or_default().push(t);
                }
                let mut found = vec![];
                let mut seen = HashSet::new();
                for item in items.iter().take(5000) {
                    let key = discovery::key(text(item, "title"));
                    if key.is_empty() {
                        continue;
                    }
                    let artist = discovery::key(text(item, "artist"));
                    if let Some(list) = map.get(&key) {
                        if let Some(t) = list
                            .iter()
                            .find(|t| artist.is_empty() || discovery::key(&t.artist) == artist)
                        {
                            if seen.insert(t.id.clone()) {
                                found.push(t.id.clone());
                            }
                        }
                    }
                }
                if !name.is_empty() && !found.is_empty() {
                    if self
                        .saved
                        .lists
                        .keys()
                        .any(|n| n.to_lowercase() == name.to_lowercase())
                        || name.chars().count() > 50
                    {
                        return json!({"error":"Pilih nama playlist baru, maksimal 50 karakter."});
                    }
                    self.saved.lists.insert(name.into(), found.clone());
                }
                return json!({"ids":found});
            }
            "history" => {
                if !name.is_empty() {
                    self.saved.history.retain(|old| !old.eq_ignore_ascii_case(name));
                    push_first(&mut self.saved.history, name, 60)
                }
            }
            "forgetQuery" => self.saved.history.retain(|q| q != name),
            "clearHistory" => self.saved.history.clear(),
            "browse" if a["idsOnly"] == true && matches!(text(&a,"src"), "fav" | "list") => {
                let ids = if text(&a,"src") == "fav" {
                    self.saved.favorites.as_slice()
                } else {
                    self.saved.lists.get(name).map(Vec::as_slice).unwrap_or_default()
                };
                let items: Vec<_> = ids.iter().skip(num(&a,"offset")).take(num(&a,"limit").clamp(1,150))
                    .map(|id| json!({"id":id})).collect();
                return json!({"items":items,"total":ids.len()});
            }
            "browse" => {
                let list = self.ids(&a);
                let offset = num(&a, "offset");
                let limit = num(&a, "limit").clamp(1, 150);
                let items: Vec<_> = list
                    .iter()
                    .skip(offset)
                    .take(limit)
                    .map(|id| self.song(id))
                    .collect();
                return json!({"items":items,"total":list.len()});
            }
            "get" => return json!({"track":self.song(id)}),
            "groups" => {
                let mut counts = BTreeMap::new();
                for t in self.library.iter().filter_map(|i| self.tracks.get(i)) {
                    let label = if name == "album" { &t.album } else { &t.artist };
                    if !label.is_empty() {
                        *counts.entry(label).or_insert(0) += 1
                    }
                }
                let items = counts
                    .iter()
                    .skip(num(&a, "offset"))
                    .take(60)
                    .map(|(k, count)| json!({"name":k,"size":count}))
                    .collect::<Vec<_>>();
                return json!({"items":items,"total":counts.len()});
            }
            "play" => {
                if id.starts_with("yt:")
                    && discovery::valid(&id[3..])
                    && self.tracks.contains_key(id)
                {
                    self.remember(id);
                    push_first(&mut self.saved.recent, id, 60);
                    return json!({"video":self.song(id)});
                }
                let mut queue = self.ids(&a);
                queue.retain(|i| self.tracks.get(i).is_some_and(Track::playable));
                if !id.is_empty()
                    && !queue.contains(&id.to_string())
                    && self.tracks.get(id).is_some_and(Track::playable)
                {
                    queue.insert(0, id.to_string());
                }
                if queue.is_empty() {
                    return json!({"error":"Belum ada audio yang bisa diputar."});
                }
                self.queue = queue;
                self.cursor = self.queue.iter().position(|i| i == id).unwrap_or(0);
                if a["random"] == true {
                    self.saved.shuffle = true;
                    self.shuffle(0);
                    self.cursor = 0;
                } else if self.saved.shuffle {
                    self.queue.swap(0, self.cursor);
                    self.cursor = 0;
                    self.shuffle(1);
                }
                return self.selected();
            }
            "jump" => {
                if value < self.queue.len() {
                    self.cursor = value;
                    return self.selected();
                }
            }
            "next" | "prev" | "end" => return self.shift(op),
            "enqueue" => {
                if !self.tracks.get(id).is_some_and(Track::playable) {
                    return json!({"error":"Pilih audio untuk antrean."});
                }
                if self.queue.is_empty() {
                    self.queue.push(id.to_string());
                    self.cursor = 0;
                    return self.selected();
                }
                if id == self.current() {
                    return json!({"error":"Lagu ini sedang diputar."});
                }
                let cur = self.current().to_string();
                self.queue.retain(|i| i != id);
                self.cursor = self.queue.iter().position(|i| *i == cur).unwrap_or(0);
                let idx = if a["soon"] == true {
                    self.cursor + 1
                } else {
                    self.queue.len()
                };
                self.queue.insert(idx, id.to_string());
            }
            "moveQ" => {
                let next = num(&a, "to");
                if next < self.queue.len() && value < self.queue.len() && value != next {
                    let cur = self.current().to_string();
                    let track = self.queue.remove(value);
                    self.queue.insert(next, track);
                    self.cursor = self.queue.iter().position(|i| *i == cur).unwrap_or(0);
                }
            }
            "clearQ" => {
                let id = self.current().to_string();
                self.queue.clear();
                self.cursor = 0;
                if !id.is_empty() {
                    self.queue.push(id);
                }
            }
            "removeQ" => {
                if value != self.cursor && value < self.queue.len() {
                    self.queue.remove(value);
                    if value < self.cursor {
                        self.cursor -= 1
                    }
                }
            }
            "heard" => {
                if !id.is_empty() && self.current() == id {
                    self.remember(id);
                    push_first(&mut self.saved.recent, id, 60);
                    self.prune();
                    self.log_listen(&a, true);
                    *self.saved.counts.entry(id.to_owned()).or_default() += 1;
                    *self.saved.days.entry(day).or_default() += 1;
                }
            }
            "like" => {
                if self.saved.favorites.iter().any(|i| i == id) {
                    self.saved.favorites.retain(|i| i != id);
                } else if self.tracks.contains_key(id) {
                    self.remember(id);
                    self.saved.favorites.insert(0, id.to_owned());
                }
                self.prune();
            }
            "create" | "rename" => {
                let old = text(&a, "old");
                if name.is_empty() || name.chars().count() > 50 {
                    return json!({"error":"Gunakan nama berisi 1–50 karakter."});
                }
                if self
                    .saved
                    .lists
                    .keys()
                    .any(|x| x.to_lowercase() == name.to_lowercase() && x != old)
                {
                    return json!({"error":"Nama itu sudah dipakai."});
                }
                let mut v = if op == "rename" {
                    if let Some(remote) = self.saved.playlist_ids.remove(old) {
                        self.saved.playlist_ids.insert(name.to_owned(), remote);
                    }
                    self.saved.lists.remove(old).unwrap_or_default()
                } else {
                    vec![]
                };
                if self.tracks.contains_key(id) {
                    self.remember(id);
                    v.push(id.to_string());
                }
                self.saved.lists.insert(name.to_owned(), v);
            }
            "add" => {
                if self.tracks.contains_key(id) {
                    self.remember(id);
                    if let Some(v) = self.saved.lists.get_mut(name) {
                        if v.iter().any(|x| x == id) {
                            return json!({"error":"Lagu sudah ada di playlist ini."});
                        }
                        v.push(id.to_string());
                    }
                }
            }
            "remove" => {
                if let Some(v) = self.saved.lists.get_mut(name) {
                    v.retain(|i| i != id);
                }
                self.prune();
            }
            "delete" => {
                self.saved.playlist_ids.remove(name);
                self.saved.lists.remove(name);
                self.prune();
            }
            "shuffle" => {
                self.saved.shuffle = !self.saved.shuffle;
                if self.saved.shuffle {
                    self.shuffle(self.cursor + 1)
                }
            }
            "repeat" => self.saved.repeat = (self.saved.repeat + 1) % 3,
            "theme" => self.saved.theme = value.min(4),
            "font" => self.saved.font = value.min(2),
            "style" => self.saved.style = value.min(6),
            "fade" => self.saved.fade = value.min(4),
            "compressor" => self.saved.compressor = !self.saved.compressor,
            "ambient" => self.saved.no_ambient = !self.saved.no_ambient,
            "still" => self.saved.still = !self.saved.still,
            "lockLyrics" => self.saved.lock_lyrics = !self.saved.lock_lyrics,
            "speed" => self.saved.speed = value.min(5),
            "tone" => self.saved.tone = value.min(4),
            "eq" => {
                return json!({"levels":eq(if self.saved.style==4 {5}else{self.saved.tone},value.min(64))})
            }
            "timer" => self.sleep_until = a["until"].as_u64().unwrap_or_default(),
            "loadLrc" => {
                self.lines = lyric::parse(text(&a, "data"));
                return json!({"lines":self.lines});
            }
            "lines" => return json!({"lines":self.lines}),
            "line" => {
                let ms = value as i64;
                let i = self.lines.partition_point(|x| x.ms <= ms);
                let next = self.lines.get(i).map(|l|l.ms);
                if i == 0 || self.lines[i-1].ms < 0 || self.lines[i-1].stop.is_some_and(|t| ms >= t) {
                    return json!({"index":-1,"nextIn":next.map(|t|t-ms)});
                }
                let l = &self.lines[i-1];
                let k = l.words.partition_point(|w| w.0 <= ms);
                let begin = if k>0 {l.words[k-1].0} else {l.ms};
                let end = l.words.get(k).map(|w|w.0).or(l.stop).unwrap_or(begin+900);
                let fraction = ((ms-begin) as f64 / (end-begin).max(1) as f64).clamp(0.,1.);
                let shown = l.reveal.partition_point(|w| w.0 <= ms);
                let visible = if shown == 0 {0} else {l.reveal[shown-1].1};
                let change = l.reveal.get(shown).map(|w|w.0).into_iter().chain(l.stop).min();
                return json!({"index":i-1,"fraction":fraction,"text":l.text,
                    "visible":visible,"nextIn":change.map(|t|t-ms),
                    "from":if k>0 {l.words[k-1].1 as i64}else{-1},
                    "to":l.words.get(k).map(|w|w.1).unwrap_or(l.text.encode_utf16().count())});
            }
            _ => (),
        }
        self.state(day)
    }
}

// Normalized millibel curves sampled for the actual band count of each device.
fn eq(tone: usize, n: usize) -> Vec<i32> {
    let curve = match tone {
        1 => [550, 340, 0, -60, 30],
        2 => [-120, 60, 300, 235, 80],
        3 => [150, 20, -60, 230, 450],
        4 => [300, 130, -150, 150, 320],
        5 => [-160, 260, 80, -320, -960],
        _ => [0; 5],
    };
    (0..n)
        .map(|i| {
            let p = (4 * i) as f32 / (n.max(2) - 1) as f32;
            let l = p as usize;
            (curve[l] as f32 + (curve[(l + 1).min(4)] - curve[l]) as f32 * p.fract()) as i32
        })
        .collect()
}
static ENGINE: OnceLock<Mutex<Engine>> = OnceLock::new();
pub fn process(input: &str) -> String {
    let Ok(v) = serde_json::from_str::<Value>(input) else {
        return "{}".into();
    };
    match text(&v, "op") {
        "gains" => mixer::gains(
            num(&v, "time"),
            num(&v, "remain"),
            num(&v, "fade"),
            v["pan"] == true,
            v["duck"] == true,
        )
        .to_string(),
        "encodeQr" => transfer::encode(text(&v, "data"), num(&v, "page")).to_string(),
        "readQr" => transfer::unpack(text(&v, "data"))
            .unwrap_or(json!({}))
            .to_string(),
        "parseList" => playlist::import(text(&v, "data")).to_string(),
        "suggest" => json!({"q":search::suggestion(text(&v,"q"),&v["items"])}).to_string(),
        "titles" => discovery::titles(text(&v, "data"), text(&v, "q")).to_string(),
        "catalog" => json!({"items":discovery::catalog(text(&v,"data"))}).to_string(),
        "matchLrc" => json!({"data":lyric::select(text(&v,"data"),num(&v,"value"))}).to_string(),

        _ => ENGINE
            .get_or_init(Default::default)
            .lock()
            .unwrap_or_else(|p| p.into_inner())
            .dispatch(v)
            .to_string(),
    }
}

#[cfg(target_os = "android")]
#[no_mangle]
pub extern "system" fn Java_id_bluesic_Core_call(
    mut env: jni::JNIEnv,
    _class: jni::objects::JClass,
    input: jni::objects::JString,
) -> jni::sys::jstring {
    let Ok(s) = env.get_string(&input) else {
        return std::ptr::null_mut();
    };
    let request: String = s.into();
    env.new_string(process(&request))
        .map(|s| s.into_raw())
        .unwrap_or(std::ptr::null_mut())
}
#[cfg(test)]
mod tests;

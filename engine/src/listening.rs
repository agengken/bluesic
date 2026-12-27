use super::*;
use std::cmp::Reverse;

#[derive(Default, Deserialize, Serialize)]
#[serde(default)]
pub(super) struct Listening {
    months: BTreeMap<usize, Month>,
    total_ms: u64,
    last_day: HashMap<String, i64>,
    events: Vec<(u64, String, String, String)>,
    by_slot: HashMap<String, [u32; 4]>,
}

#[derive(Default, Deserialize, Serialize)]
struct Month {
    ms: u64,
    starts: u64,
    artists: BTreeMap<String, u64>,
    songs: BTreeMap<String, u64>,
}

fn slot(hour: usize) -> usize {
    match hour { 4..=10 => 0, 11..=14 => 1, 15..=17 => 2, _ => 3 }
}

impl Engine {
    pub(super) fn log_listen(&mut self, a: &Value, start: bool) {
        let id = text(a,"id");
        let Some(track) = self.tracks.get(id) else { return };
        let log = &mut self.saved.listening;
        let month = log.months.entry(num(a,"period")).or_default();
        if start {
            month.starts += 1;
            let day = a["day"].as_i64().unwrap_or(0);
            log.last_day.insert(id.into(), day);
            log.events.insert(0, (a["now"].as_u64().unwrap_or(0), id.into(),
                track.title.clone(), track.artist.clone()));
            log.events.truncate(300);
            log.by_slot.entry(track.artist.clone()).or_default()[slot(num(a,"hour"))] += 1;
        } else {
            let ms = num(a, "value").min(60000) as u64;
            log.total_ms += ms;
            month.ms += ms;
            if !track.artist.is_empty() {
                *month.artists.entry(track.artist.clone()).or_default() += ms;
            }
            *month.songs.entry(format!("{} · {}",track.title,track.artist)).or_default() += ms;
        }
    }

    pub(super) fn wrapped(&self, period: usize) -> Value {
        let log = &self.saved.listening;
        let mut result = Month::default();
        for (key, m) in &log.months {
            if *key != period && *key / 100 != period { continue; }
            result.ms += m.ms;
            result.starts += m.starts;
            for (k, v) in &m.artists { *result.artists.entry(k.clone()).or_default() += v; }
            for (k, v) in &m.songs { *result.songs.entry(k.clone()).or_default() += v; }
        }
        let top = |items: &BTreeMap<String, u64>| {
            let mut ranked: Vec<_> = items.iter().collect();
            ranked.sort_by_key(|(_,v)| Reverse(**v));
            ranked.into_iter().take(5).map(|(name,ms)| json!([name,ms])).collect::<Vec<_>>()
        };
        json!({"total":log.total_ms,"ms":result.ms,"starts":result.starts,
               "artists":top(&result.artists),"songs":top(&result.songs),"unique":result.artists.len()})
    }

    pub(super) fn timeline(&self, offset: usize) -> Value {
        let rows = &self.saved.listening.events;
        json!({"total":rows.len(),"items":rows.iter().skip(offset).take(40).map(|(at,id,title,artist)|
            json!({"at":at,"id":id,"title":title,"artist":artist,
                "available":self.tracks.get(id).is_some_and(Track::playable)})).collect::<Vec<_>>()})
    }

    pub(super) fn mix(&self, src: &str, day: i64, hour: usize) -> Vec<String> {
        let s = &self.saved;
        let log = &s.listening;
        let seed = if src=="weekly" {(day+3).div_euclid(7)} else {day};
        let active = self.tracks.get(self.current());
        let fav: HashSet<_> = s.favorites.iter().collect();
        let mut artists: HashMap<&str,u64> = HashMap::new();
        for (id,count) in &s.counts {
            if let Some(t) = self.tracks.get(id).filter(|t| !t.artist.is_empty()) {
                *artists.entry(&t.artist).or_default() += *count;
            }
        }
        let mut seen = HashSet::new();
        let mut items: Vec<_> = self.library.iter().chain(&s.downloads).chain(&s.streams)
            .chain(&s.favorites).chain(&s.recent).chain(s.lists.values().flatten())
            .filter(|id| !self.hidden(id) && seen.insert(*id))
            .filter_map(|id| {
                let t = self.tracks.get(id).filter(|t| t.playable())?;
                let plays = s.counts.get(id).copied().unwrap_or(0);
                let artist = artists.get(t.artist.as_str()).copied().unwrap_or(0);
                let age = day - log.last_day.get(id).copied().unwrap_or(day);
                let recent = s.recent.iter().take(8).position(|r|r==id);
                let routine = log.by_slot.get(&t.artist).map_or(0, |n|n[slot(hour)] as u64);
                let similar = active.map_or(0, |a|
                    80*u64::from(!a.artist.is_empty() && a.artist==t.artist)
                    + 30*u64::from(!a.album.is_empty() && a.album==t.album));
                let taste = 20*u64::from(fav.contains(id)) + artist.min(25) + plays.min(16);
                let score = match src {
                    "weekly" => 100*u64::from(plays==0) + artist.min(40) + age.max(0).min(28) as u64,
                    "timeMix" => routine.min(100)*6 + taste,
                    "repeatMix" if plays>0 => plays,
                    "capsule" if age>=7 && plays>0 => plays.min(80)*4 + age.min(365) as u64,
                    "flow" if id!=self.current() => similar + taste,
                    "made" => taste + 15*u64::from(recent.is_none()),
                    _ => return None,
                };
                let hash = id.bytes().fold(seed as u64,|h,b|(h ^ b as u64).wrapping_mul(1099511628211));
                let order = (hash ^ (hash>>27)).wrapping_mul(0x94d049bb133111eb);
                let penalty = if src=="flow" { recent.map_or(0,|i|8-i) } else {0};
                Some(((penalty, Reverse(score), order),id.clone()))
            }).collect();
        items.sort_by_key(|v|v.0);
        items.into_iter().take(30).map(|v|v.1).collect()
    }

    pub(super) fn extend_flow(&mut self, day: i64, hour: usize) -> Value {
        if self.current().is_empty() || self.cursor+1 != self.queue.len() || self.saved.repeat != 0 {
            return json!({"added":0});
        }
        let next = self.mix("flow", day, hour);
        let size = next.len().min(8);
        self.queue.extend(next.into_iter().take(size));
        if self.cursor > 150 {
            self.queue.drain(..self.cursor-100);
            self.cursor = 100;
        }
        json!({"added":size})
    }
}

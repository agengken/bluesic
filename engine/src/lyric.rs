use serde::Serialize;
use serde_json::Value;
#[derive(Serialize, Debug, PartialEq)]
pub struct Line {
    pub ms: i64,
    pub text: String,
    #[serde(skip)]
    pub words: Vec<(i64, usize)>,
}

fn stamp(tag: &str) -> Option<i64> {
    let (m, s) = tag.split_once(':')?;
    let minutes = m.parse::<u32>().ok()?;
    let sec = s.parse::<f64>().ok()?;
    if !(0.0..60.0).contains(&sec) || minutes > 60 * 24 {
        return None;
    }
    Some(minutes as i64 * 60000 + (sec * 1000.).round() as i64)
}
pub fn parse(raw: &str) -> Vec<Line> {
    let mut timed = vec![];
    let mut plain = vec![];
    let mut offset = 0i64;
    for line in raw.trim_start_matches('\u{feff}').lines().take(2500) {
        let mut s = line.trim();
        let mut times = vec![];
        while let Some((tag, rest)) = s.strip_prefix('[').and_then(|s| s.split_once(']')) {
            if let Some(n) = tag.strip_prefix("offset:") {
                offset = n.trim().parse::<i64>().unwrap_or(0).clamp(-60000, 60000);
            }
            if let Some(ms) = stamp(tag) {
                if times.len() < 32 {
                    times.push(ms)
                }
            }
            s = rest.trim_start();
        }
        if s.is_empty() {
            continue;
        }
        let mut text = String::new();
        let mut words = vec![];
        let mut rest = s;
        while let Some((prefix, tag)) = rest.split_once('<') {
            let Some((ts, tail)) = tag.split_once('>') else {
                break;
            };
            let Some(t) = stamp(ts) else {
                break;
            };
            text.push_str(prefix);
            if text.len() > 1500 || words.len() >= 240 {
                break;
            }
            words.push((t, text.encode_utf16().count()));
            rest = tail;
        }
        text.extend(rest.chars().take(480));
        if times.is_empty() && !words.is_empty() {
            times.push(words[0].0);
        }
        if text.trim().is_empty() {
            continue;
        }
        if times.is_empty() {
            plain.push(Line {
                ms: -1,
                text,
                words,
            })
        } else {
            let first = times[0];
            for ms in times {
                timed.push(Line {
                    ms,
                    text: text.clone(),
                    words: words.iter().map(|(n, p)| (n + ms - first, *p)).collect(),
                })
            }
        }
        if timed.len() >= 2500 {
            break;
        }
    }
    if timed.is_empty() {
        return plain;
    }
    for line in &mut timed {
        line.ms = (line.ms + offset).max(0);
        for w in &mut line.words {
            w.0 = (w.0 + offset).max(0)
        }
    }
    timed.sort_by_key(|l| l.ms);
    timed
}
pub fn select(data: &str, ms: usize) -> String {
    let Ok(items) = serde_json::from_str::<Vec<Value>>(data) else {
        return String::new();
    };
    let mut best = String::new();
    let mut score = f64::MAX;
    for v in items {
        let diff = if ms == 0 {
            0.
        } else {
            (v["duration"].as_f64().unwrap_or_default() - ms as f64 / 1000.).abs()
        };
        if diff > 7.0 {
            continue;
        }
        for (key, cost) in [("syncedLyrics", 0.), ("plainLyrics", 10.)] {
            if let Some(s) = v[key]
                .as_str()
                .filter(|s| !s.is_empty() && s.len() <= 160000)
            {
                if cost + diff < score {
                    score = cost + diff;
                    best = s.to_owned()
                }
            }
        }
    }
    best
}

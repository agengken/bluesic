use serde::Serialize;
use serde_json::Value;
#[derive(Serialize, Debug, PartialEq)]
pub struct Line {
    pub ms: i64,
    pub text: String,
    #[serde(skip)]
    pub words: Vec<(i64, usize)>,
    // Audio time and exclusive UTF-16 end offset, ready for Android substring().
    #[serde(skip)]
    pub reveal: Vec<(i64, usize)>,
    #[serde(skip)]
    pub stop: Option<i64>,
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
    let mut breaks = Vec::new();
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
            breaks.extend(times);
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
            if text.len() + prefix.len() > 1500 || words.len() >= 240 {
                break;
            }
            text.push_str(prefix);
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
                reveal: vec![], stop: None,
                ms: -1,
                text,
                words,
            })
        } else {
            let first = times[0];
            for ms in times {
                timed.push(Line {
                    reveal: vec![], stop: None,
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
    breaks.sort_unstable();
    for i in 0..timed.len() {
        let start = timed[i].ms;
        let next = timed.get(i+1).map(|l| l.ms);
        let pause = breaks.get(breaks.partition_point(|t| t+offset <= start)).map(|t| t+offset);
        let line = &mut timed[i];
        line.stop = next.into_iter().chain(pause).min();
        // A descending timestamp sequence cannot be binary searched safely.
        if line.words.windows(2).any(|w| w[0].0 > w[1].0) { line.words.clear(); }
        line.reveal = word_cues(line);
    }
    timed
}

// Tags can precede spaces or split a syllable. Reveal only complete words.
// Untimed runs interpolate between anchors, with a cap for instrumental gaps.
fn word_cues(line: &Line) -> Vec<(i64, usize)> {
    let mut bounds = Vec::new();
    let mut offset = 0;
    let mut begin = None;
    for ch in line.text.chars() {
        if ch.is_whitespace() {
            if let Some(start) = begin.take() { bounds.push((start,offset)); }
        } else if begin.is_none() { begin = Some(offset); }
        offset += ch.len_utf16();
    }
    if let Some(start) = begin { bounds.push((start,offset)); }
    let n = bounds.len();
    let mut anchors = vec![(0, line.ms)];
    for &(time, pos) in &line.words {
        let i = bounds.partition_point(|&(_,end)| end <= pos);
        let time = time.max(line.ms);
        if anchors.last().unwrap().0 == i {
            if pos <= bounds.get(i).map_or(offset, |b| b.0) {
                anchors.last_mut().unwrap().1 = time;
            }
        } else {
            anchors.push((i,time));
        }
    }
    if anchors.last().unwrap().0 < n {
        let (i,start) = *anchors.last().unwrap();
        let fallback = start + 420 * (n-i) as i64;
        anchors.push((n,line.stop.unwrap_or(fallback)));
    }
    let mut cues = Vec::with_capacity(n);
    for pair in anchors.windows(2) {
        let (i,start) = pair[0];
        let (j,end) = pair[1];
        let count = (j-i) as i64;
        let span = (end-start).clamp(0, count*650);
        for k in i..j {
            cues.push((start+span*(k-i) as i64/count, bounds[k].1));
        }
    }
    cues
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

// Bounded optimal string alignment. One adjacent swap costs one edit.
use super::{discovery::key, text, Value};
fn distance(x: &str, y: &str) -> u16 {
    if x == y {
        return 0;
    }
    let n = x.chars().count();
    let m = y.chars().count();
    let cap = match n {
        0..=3 => 0,
        4..=7 => 1,
        8..=14 => 2,
        _ => 3,
    };
    if cap == 0 || n > 48 || n.abs_diff(m) > cap || m > 51 {
        return 99;
    }
    let mut a = [0u32; 52];
    let mut b = [0u32; 52];
    for (i, c) in x.chars().enumerate() {
        a[i + 1] = c as u32;
    }
    for (i, c) in y.chars().enumerate() {
        b[i + 1] = c as u32;
    }
    let mut d = [[99u16; 52]; 3];
    for j in 0..=m {
        d[0][j] = j as u16;
    }
    for i in 1..=n {
        let (r, p, h) = (i % 3, (i + 2) % 3, (i + 1) % 3);
        let left = i.saturating_sub(cap).max(1);
        let right = (i + cap).min(m);
        d[r][left - 1] = if left == 1 { i as u16 } else { 99 };
        if right < m {
            d[r][right + 1] = 99;
        }
        for j in left..=right {
            let mut v = (d[p][j] + 1)
                .min(d[r][j - 1] + 1)
                .min(d[p][j - 1] + u16::from(a[i] != b[j]));
            if i >= 2 && j >= 2 && a[i] == b[j - 1] && a[i - 1] == b[j] {
                v = v.min(d[h][j - 2] + 1);
            }
            d[r][j] = v;
        }
    }
    let result = d[n % 3][m];
    if result <= cap as u16 {
        result
    } else {
        99
    }
}
pub fn score(terms: &[&str], q: &str, title: &str, meta: &str) -> Option<u32> {
    if q.is_empty() {
        return Some(0);
    }
    let title_key = key(title);
    if title_key == q {
        return Some(0);
    }
    if title_key.starts_with(q) {
        return Some(1);
    }
    if title_key.contains(q) {
        return Some(2);
    }
    let source = format!("{} {}", title, meta).to_lowercase();
    let flat = key(&source);
    if terms.iter().all(|t| flat.contains(t)) {
        return Some(3);
    }
    let mut sum = 0;
    for term in terms {
        if flat.contains(term) {
            continue;
        }
        let mut best = distance(term, &title_key);
        for part in source
            .split(|c: char| !c.is_alphanumeric())
            .filter(|w| !w.is_empty())
        {
            best = best.min(distance(term, part));
            if best == 1 {
                break;
            }
        }
        if best > 3 {
            return None;
        }
        sum += best as u32;
    }
    Some(10 + sum)
}
pub fn rank(q: &str, title: &str, artist: &str) -> u32 {
    let tokens: Vec<_> = q.split_whitespace().map(key).collect();
    let terms: Vec<_> = tokens.iter().map(String::as_str).collect();
    score(&terms, &key(q), title, artist).unwrap_or(1000)
}
pub fn suggestion(q: &str, items: &Value) -> String {
    let normalized = key(q);
    let mut best = (99, usize::MAX, String::new());
    if let Some(rows) = items.as_array() {
        for row in rows.iter().take(120) {
            let value = row.as_str().unwrap_or_else(|| text(row, "title"));
            let mut prefix = String::new();
            for word in value.split_whitespace().take(12) {
                if !prefix.is_empty() {
                    prefix.push(' ');
                }
                prefix.push_str(word);
                let k = key(&prefix);
                let d = distance(&normalized, &k);
                if d > 0 && d < 99 && (d, k.len().abs_diff(normalized.len())) < (best.0, best.1) {
                    best = (d, k.len().abs_diff(normalized.len()), prefix.clone());
                }
            }
        }
    }
    best.2
}

use super::{text, Track, Value};
use std::collections::HashSet;

// Old saved video IDs stay readable after an upgrade. They never enter the audio queue.
pub fn valid(id: &str) -> bool {
    id.len() == 11
        && id
            .bytes()
            .all(|b| b.is_ascii_alphanumeric() || b == b'-' || b == b'_')
}

pub fn stream(id: &str) -> bool {
    let Some(rest) = id.strip_prefix("https://") else {
        return false;
    };
    let Some((host, path)) = rest.split_once('/') else {
        return false;
    };
    !host.is_empty()
        && !path.is_empty()
        && host
            .bytes()
            .all(|b| b.is_ascii_alphanumeric() || b == b'.' || b == b'-')
        && !id
            .chars()
            .any(|c| c.is_control() || c.is_whitespace() || c == '\\')
        && id.len() <= 2048
}

pub fn catalog(data: &str) -> Vec<Track> {
    let Ok(result) = serde_json::from_str::<Value>(data) else {
        return vec![];
    };
    let Some(rows) = result["results"].as_array() else {
        return vec![];
    };
    let mut got = HashSet::new();
    let mut out = Vec::new();
    for row in rows.iter().take(80) {
        let id = text(row, "url");
        let ms = row["duration"].as_u64().unwrap_or(0);
        let title = text(row, "title").trim();
        if !matches!(text(row, "license"), "cc0" | "pdm")
            || !stream(id)
            || title.is_empty()
            || !(30000..=1800000).contains(&ms)
            || row["mature"] == true
            || !matches!(
                text(row, "filetype"),
                "mp3" | "ogg" | "m4a" | "flac" | "wav"
            )
            || ![
                "https://cdn.freesound.org/",
                "https://upload.wikimedia.org/",
                "https://prod-1.storage.jamendo.com/",
            ]
            .iter()
            .any(|host| id.starts_with(host))
            || !got.insert(id)
        {
            continue;
        }
        let author = text(row, "creator").trim();
        let source = text(row, "foreign_landing_url");
        out.push(Track {
            id: id.into(),
            ms,
            title: title
                .trim_end_matches(".mp3")
                .trim_end_matches(".wav")
                .chars()
                .take(180)
                .collect(),
            artist: if author.is_empty() {
                "Openverse".into()
            } else {
                author.chars().take(110).collect()
            },
            album: format!("Openverse · {}", text(row, "license").to_uppercase()),
            origin: if stream(source) {
                source.into()
            } else {
                String::new()
            },
        });
    }
    out
}

// Match only exact titles and, when present, artist names in a user's local music.
pub fn key(s: &str) -> String {
    s.to_lowercase()
        .chars()
        .filter(|c| c.is_alphanumeric())
        .collect()
}

// Non-playable catalog records never enter the queue, download list, or audio service.
pub fn titles(data: &str, query: &str) -> Value {
    let Ok(response) = serde_json::from_str::<Value>(data) else {
        return serde_json::json!({"failed":true});
    };
    let apple = response["results"].is_array();
    let Some(items) = response[if apple { "results" } else { "data" }].as_array() else {
        return serde_json::json!({"failed":true});
    };
    let mut unique = HashSet::new();
    let mut output = vec![];
    for item in items.iter().take(40) {
        let (title, artist, link, provider) = if apple {
            (
                text(item, "trackName"),
                text(item, "artistName"),
                text(item, "trackViewUrl"),
                "Apple Music",
            )
        } else {
            (
                text(item, "title"),
                text(&item["artist"], "name"),
                text(item, "link"),
                "Deezer",
            )
        };
        if title.is_empty()
            || artist.is_empty()
            || !(link.starts_with("https://music.apple.com/")
                || link.starts_with("https://itunes.apple.com/")
                || link.starts_with("https://www.deezer.com/"))
        {
            continue;
        }
        let tag = format!("{}|{}", key(title), key(artist));
        if unique.insert(tag.clone()) {
            output.push(serde_json::json!({"title":title,"artist":artist,"url":link,"source":provider,"key":tag,"rank":super::search::rank(query,title,artist)}));
        }
    }
    output.sort_by_key(|v| v["rank"].as_u64().unwrap_or(1000));
    serde_json::json!({"items":output})
}

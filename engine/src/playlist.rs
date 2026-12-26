// Import names and artists from playlist exports. Media URLs are deliberately ignored.
use super::text;
use serde_json::{json, Value};

fn parse_csv(line: &str, sep: char) -> Vec<String> {
    let mut row = vec![];
    let mut field = String::new();
    let mut quoted = false;
    let mut iter = line.chars().peekable();
    while let Some(c) = iter.next() {
        if c == '"' {
            if quoted && iter.peek() == Some(&'"') {
                field.push('"');
                iter.next();
            } else {
                quoted = !quoted;
            }
        } else if c == sep && !quoted {
            row.push(field.trim().to_string());
            field.clear();
        } else {
            field.push(c);
        }
    }
    row.push(field.trim().to_string());
    row
}
fn track(out: &mut Vec<Value>, title: &str, artist: &str) {
    let t = title.trim();
    if !t.is_empty() && t.len() < 600 && !t.starts_with("http") && out.len() < 5000 {
        out.push(json!({"title":t,"artist":artist.chars().take(180).collect::<String>()}));
    }
}
fn field<'a>(v: &'a Value, keys: &[&str]) -> &'a str {
    keys.iter()
        .map(|k| text(v, k))
        .find(|s| !s.is_empty())
        .unwrap_or("")
}
fn walk(v: &Value, out: &mut Vec<Value>, in_tracks: bool, depth: usize) {
    if depth > 36 || out.len() >= 5000 {
        return;
    }
    if let Some(arr) = v.as_array() {
        for a in arr {
            walk(a, out, in_tracks, depth + 1)
        }
    } else if let Some(map) = v.as_object() {
        let song = if v["track"].is_object() {
            &v["track"]
        } else if v["attributes"].is_object() {
            &v["attributes"]
        } else {
            v
        };
        let artist = field(
            song,
            &[
                "artistName",
                "artist",
                "subtitle",
                "subTitle",
                "master_metadata_album_artist_name",
            ],
        );
        let artist = if artist.is_empty() {
            song.pointer("/byArtist/name")
                .or_else(|| song.pointer("/artists/0/name"))
                .or_else(|| song.pointer("/byArtist/0/name"))
                .and_then(Value::as_str)
                .unwrap_or("")
        } else {
            artist
        };
        let kind = field(v, &["type", "@type"]);
        if matches!(kind, "MusicRecording" | "songs" | "song" | "track")
            || v["trackName"].is_string()
            || v["master_metadata_track_name"].is_string()
            || (in_tracks && (!artist.is_empty() || song["title"].is_string()))
        {
            let title = field(
                song,
                &["trackName", "master_metadata_track_name", "title", "name"],
            );
            if !title.is_empty() {
                track(out, title, artist);
                return;
            }
        }
        for (k, item) in map {
            if item.is_array() || item.is_object() {
                walk(
                    item,
                    out,
                    matches!(
                        k.as_str(),
                        "trackList" | "itemListElement" | "tracks" | "track" | "songs" | "items"
                    ) || in_tracks,
                    depth + 1,
                );
            }
        }
    }
}
pub fn import(raw: &str) -> Value {
    let data = raw.trim_start_matches('\u{feff}').trim();
    let mut out = vec![];
    if data.starts_with('<') {
        for part in data.split("<script").skip(1).take(300) {
            let Some((tag, after)) = part.split_once('>') else {
                continue;
            };
            if !tag.contains("json")
                && !tag.contains("__NEXT_DATA__")
                && !tag.contains("serialized-server-data")
            {
                continue;
            }
            let Some((body, _)) = after.split_once("</script>") else {
                continue;
            };
            if let Ok(root) = serde_json::from_str::<Value>(body) {
                walk(&root, &mut out, false, 0);
            }
            if !out.is_empty() {
                break;
            }
        }
    } else if data.starts_with('{') || data.starts_with('[') {
        if let Ok(root) = serde_json::from_str::<Value>(data) {
            walk(&root, &mut out, true, 0);
        }
    } else if data.starts_with("#EXT") || data.lines().any(|x| x.starts_with("#EXTINF")) {
        let mut had_label = false;
        for line in data.lines().map(str::trim).take(15000) {
            if line.starts_with("#EXTINF") {
                if let Some((_, name)) = line.split_once(',') {
                    let (artist, title) = name.split_once(" - ").unwrap_or(("", name));
                    track(&mut out, title, artist);
                    had_label = true;
                }
            } else if !line.is_empty() && !line.starts_with('#') {
                if !had_label && !line.starts_with("http") {
                    let file = line.rsplit(['/', '\\']).next().unwrap_or("");
                    let name = file.rsplit_once('.').map(|(x, _)| x).unwrap_or(file);
                    let (artist, title) = name.split_once(" - ").unwrap_or(("", name));
                    track(&mut out, title, artist);
                }
                had_label = false;
            }
        }
    } else {
        let mut lines = data.lines().take(5001);
        let first = lines.next().unwrap_or("");
        let sep = if first.contains('\t') {
            '\t'
        } else if first.contains(';') {
            ';'
        } else {
            ','
        };
        let keys = parse_csv(first, sep)
            .into_iter()
            .map(|s| super::discovery::key(&s))
            .collect::<Vec<_>>();
        let title = keys.iter().position(|s| {
            matches!(
                s.as_str(),
                "name"
                    | "title"
                    | "track"
                    | "trackname"
                    | "songname"
                    | "tracktitle"
                    | "song"
                    | "judul"
                    | "videotitle"
            )
        });
        let artist = keys.iter().position(|s| {
            matches!(
                s.as_str(),
                "artist" | "artists" | "artistnames" | "artistname" | "artis" | "trackartists"
            )
        });
        if let Some(i) = title {
            for line in lines {
                let row = parse_csv(line, sep);
                if let Some(t) = row.get(i) {
                    track(
                        &mut out,
                        t,
                        artist
                            .and_then(|i| row.get(i))
                            .map(String::as_str)
                            .unwrap_or(""),
                    )
                }
            }
        } else {
            for line in data.lines().take(5000) {
                let (a, t) = line.split_once(" - ").unwrap_or(("", line));
                track(&mut out, t, a);
            }
        }
    }
    json!({"items":out})
}

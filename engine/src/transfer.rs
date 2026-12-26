// Device-to-device transfer: only title/artist pairs. No audio or bearer URLs.
use super::{playlist, text};
use base64::{engine::general_purpose::URL_SAFE_NO_PAD as B64, Engine as _};
use qrcodegen::{QrCode, QrCodeEcc};
use serde_json::{json, Value};
const PREFIX: &str = "bluesic://playlist?data=";

pub fn encode(data: &str, page: usize) -> Value {
    let list = playlist::import(data);
    let Some(items) = list["items"].as_array() else {
        return json!({});
    };
    let mut chunks: Vec<Vec<[&str; 2]>> = vec![];
    let mut size = 0;
    for item in items {
        let pair = [text(item, "title"), text(item, "artist")];
        let bytes = serde_json::to_vec(&pair).unwrap_or_default().len() + 1;
        if bytes > 840 {
            return json!({"error":"Judul terlalu panjang. Kirim CSV."});
        }
        if chunks.is_empty() || size + bytes > 665 {
            chunks.push(vec![]);
            size = 0;
        }
        if let Some(row) = chunks.last_mut() {
            row.push(pair);
        }
        size += bytes;
    }
    let Some(rows) = chunks.get(page) else {
        return json!({"error":"Belum ada judul lagu."});
    };
    let packed = json!([page + 1, chunks.len(), rows]).to_string();
    let url = format!("{}{}", PREFIX, B64.encode(packed));
    let Ok(qr) = QrCode::encode_text(&url, QrCodeEcc::Medium) else {
        return json!({"error":"Pilih CSV untuk daftar ini."});
    };
    let n = qr.size();
    let mut bits = String::new();
    for y in 0..n {
        for x in 0..n {
            bits.push(if qr.get_module(x, y) { '1' } else { '0' });
        }
    }
    json!({"url":url,"bits":bits,"n":n,"count":rows.len(),"page":page+1,"pages":chunks.len(),"total":items.len()})
}

pub fn unpack(data: &str) -> Option<Value> {
    if data.len() > 2300 {
        return None;
    }
    let bytes = B64.decode(data.trim().strip_prefix(PREFIX)?).ok()?;
    let value = serde_json::from_slice::<Value>(&bytes).ok()?;
    let page = value[0].as_u64()?;
    let pages = value[1].as_u64()?;
    if page < 1 || page > pages || pages > 5000 {
        return None;
    }
    let mut items = vec![];
    for row in value[2].as_array()?.iter().take(100) {
        let title = row[0].as_str()?;
        let artist = row[1].as_str()?;
        if title.trim().is_empty() || title.len() > 600 || artist.len() > 400 {
            return None;
        }
        items.push(json!({"title":title,"artist":artist}));
    }
    if items.is_empty() {
        return None;
    }
    Some(json!({"items":items,"page":page,"pages":pages}))
}

fn scan(b: &[u8], w: usize, h: usize) -> Option<Value> {
    if !(32..=1700).contains(&w) || !(32..=1700).contains(&h) || b.len() != w * h {
        return None;
    }
    let mut decoder = quircs::Quirc::default();
    for code in decoder.identify(w, h, b).flatten().take(12) {
        if let Ok(data) = code.decode() {
            if let Ok(s) = std::str::from_utf8(&data.payload) {
                if let Some(v) = unpack(s) {
                    return Some(v);
                }
            }
        }
    }
    None
}
#[cfg(target_os = "android")]
#[no_mangle]
pub extern "system" fn Java_id_bluesic_Core_scanQr(
    env: jni::JNIEnv,
    _class: jni::objects::JClass,
    buf: jni::objects::JByteArray,
    w: i32,
    h: i32,
) -> jni::sys::jstring {
    let found = env
        .convert_byte_array(&buf)
        .ok()
        .and_then(|b| scan(&b, w as usize, h as usize))
        .unwrap_or(json!({}))
        .to_string();
    env.new_string(found)
        .map(|s| s.into_raw())
        .unwrap_or(std::ptr::null_mut())
}

// Single-threaded offline browser companion. JS writes bytes to a fixed input buffer.
// The response remains valid until the next call to convert.
#[cfg(target_arch = "wasm32")]
mod desktop {
    use super::*;
    use std::cell::RefCell;
    thread_local! {
        static INPUT: RefCell<Vec<u8>> = RefCell::new(vec![0;4500000]);
        static OUTPUT: RefCell<Vec<u8>> = const {RefCell::new(Vec::new())};
    }
    #[no_mangle]
    pub extern "C" fn buffer() -> *mut u8 {
        INPUT.with(|v| v.borrow_mut().as_mut_ptr())
    }
    #[no_mangle]
    pub extern "C" fn result_len() -> usize {
        OUTPUT.with(|v| v.borrow().len())
    }
    #[no_mangle]
    pub extern "C" fn convert(len: usize, page: usize, w: usize, h: usize) -> *const u8 {
        let value = INPUT.with(|b| {
            let input = b.borrow();
            let Some(bytes) = input.get(..len) else {
                return json!({});
            };
            if w > 0 {
                return scan(bytes, w, h).unwrap_or(json!({}));
            }
            let s = std::str::from_utf8(bytes).unwrap_or("").trim();
            if s.starts_with(PREFIX) {
                unpack(s).unwrap_or(json!({}))
            } else {
                encode(s, page)
            }
        });
        OUTPUT.with(|v| {
            let mut out = v.borrow_mut();
            *out = serde_json::to_vec(&value).unwrap_or_default();
            out.as_ptr()
        })
    }
}

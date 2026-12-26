use super::*;

fn lib() -> Engine {
    let mut e = Engine::default();
    e.dispatch(json!({"op":"scan","items":[
        {"id":"content://c","title":"Tiga","artist":"B","ms":2000},
        {"id":"content://b","title":"Dua","artist":"A","album":"Kumpulan"},
        {"id":"content://a","title":"Satu","artist":"A","album":"Kumpulan"},
        {"id":"https://wrong","title":"URL"},
        {"id":"content://c","title":"Duplikat"}
    ]}));
    e
}
#[test]
fn indexed_search() {
    let e = lib();
    assert_eq!(e.library.len(), 3);
    assert_eq!(e.ids(&json!({"q":"SATU kumpul"})), ["content://a"]);
    assert_eq!(e.ids(&json!({"src":"artist","name":"A"})).len(), 2);
    assert_eq!(e.ids(&json!({"q":"tidak ada"})).len(), 0);
}
#[test]
fn queue_boundaries() {
    let mut e = lib();
    e.dispatch(json!({"op":"play","id":"content://a"}));
    assert_eq!(e.current(), "content://a");
    e.shift("next");
    assert_eq!(e.current(), "content://c");
    assert_eq!(e.shift("end")["stop"], true);
    e.dispatch(json!({"op":"repeat"}));
    e.shift("end");
    assert_eq!(e.current(), "content://b");
    e.dispatch(json!({"op":"repeat"}));
    e.shift("end");
    assert_eq!(e.current(), "content://b");
    e.dispatch(json!({"op":"enqueue","id":"content://c","soon":true}));
    assert_eq!(e.queue, ["content://b", "content://c", "content://a"]);
    e.dispatch(json!({"op":"removeQ","value":0}));
    assert_eq!(e.queue.len(), 3);
    e.dispatch(json!({"op":"removeQ","value":1}));
    assert_eq!(e.queue.len(), 2);
}
#[test]
fn queue_shuffle() {
    let mut e = lib();
    e.dispatch(json!({"op":"play","id":"content://a"}));
    e.dispatch(json!({"op":"shuffle"}));
    assert_eq!(e.current(), "content://a");
    e.dispatch(json!({"op":"play","random":true}));
    e.queue.sort();
    assert_eq!(e.queue, ["content://a", "content://b", "content://c"]);
}
#[test]
fn persistence() {
    let mut e = lib();
    let id = "content://a";
    e.dispatch(json!({"op":"like","id":id}));
    e.dispatch(json!({"op":"create","name":"Tes","id":id}));
    assert!(e.dispatch(json!({"op":"create","name":"tes"}))["error"].is_string());
    assert!(e.dispatch(json!({"op":"add","id":id,"name":"Tes"}))["error"].is_string());
    e.dispatch(json!({"op":"rename","name":"Lagi","old":"Tes"}));
    let data = e.dispatch(json!({"op":"save"}));
    let mut fresh = Engine::default();
    fresh.dispatch(json!({"op":"init","data":data["data"]}));
    assert_eq!(fresh.saved.lists["Lagi"], [id]);
    assert_eq!(fresh.saved.favorites, [id]);
}
#[test]
fn stats() {
    let mut e = lib();
    e.dispatch(json!({"op":"play","id":"content://a"}));
    for d in [12, 14, 15, 15] {
        e.dispatch(json!({"op":"heard","id":"content://a","day":d}));
    }
    assert_eq!(e.state(15)["streak"], 2);
    assert_eq!(e.state(15)["today"], 2);
    assert_eq!(e.state(15)["plays"], 4);
}
#[test]
fn time_tags() {
    let mut e = lib();
    e.dispatch(json!({"op":"loadLrc","data":"[offset:-100]\n[00:04.80][00:07.05]Baris B\n[00:01.250]Baris A"}));
    assert_eq!(e.lines.len(), 3);
    assert_eq!(e.lines[0].ms, 1150);
    assert_eq!(e.lines[2].ms, 6950);
    assert_eq!(e.dispatch(json!({"op":"line","value":1000}))["index"], -1);
    assert_eq!(
        e.dispatch(json!({"op":"line","value":4900}))["text"],
        "Baris B"
    );
    assert_eq!(lyric::parse("biasa")[0].ms, -1);
    assert!(lyric::parse("[ar:tes]\n[00:02]").is_empty());
}
#[test]
fn stream_queue() {
    let mut e = lib();
    let k = "https://example.org/track.mp3";
    e.dispatch(json!({"op":"net","items":[{"id":k,"title":"Musik"}]}));
    e.dispatch(json!({"op":"play","src":"net","id":k}));
    e.dispatch(json!({"op":"net","items":[]}));
    assert_eq!(e.current(), k);
    assert_eq!(e.song(k)["title"], "Musik");
}
#[test]
fn words() {
    let mut e = lib();
    e.dispatch(json!({"op":"loadLrc","data":"[00:01]<00:01>Baris <00:02>dua"}));
    assert_eq!(e.dispatch(json!({"op":"line","value":2100}))["from"], 6);
}
#[test]
fn tone() {
    assert_eq!(eq(1, 5), [550, 340, 0, -60, 30]);
    assert_eq!(eq(3, 10).len(), 10);
    assert!(eq(2, 0).is_empty());
}

#[test]
fn account_collections_survive_logout_prune_and_relogin() {
    let mut e = Engine::default();
    e.dispatch(json!({"op":"init","data":r#"{"lists":{"Legacy":[]},"favorites":[]}"#}));
    e.dispatch(json!({"op":"collection","id":"one"}));
    assert!(e.saved.lists.is_empty());
    let id = "ytm:https://www.youtube.com/watch?v=12345678901";
    e.dispatch(json!({"op":"bindPlaylist","id":"PL1","name":"Mix"}));
    for name in ["", "Mix"] {
        e.dispatch(json!({"op":"syncImport","name":name,"items":[{"id":id,"title":"Test"}]}));
    }
    e.dispatch(json!({"op":"collection","id":""}));
    assert!(e.saved.lists.contains_key("Legacy"));
    assert!(e.saved.favorites.is_empty());
    e.dispatch(json!({"op":"collection","id":"two"}));
    e.dispatch(json!({"op":"create","name":"Mix"}));
    e.prune();
    assert!(e.saved.playlist_ids.is_empty());
    assert!(e.saved.lists["Mix"].is_empty());
    let data = e.dispatch(json!({"op":"save"}));
    let mut reloaded = Engine::default();
    reloaded.dispatch(json!({"op":"init","data":data["data"]}));
    for _ in 0..2 {
        reloaded.dispatch(json!({"op":"collection","id":"one"}));
        assert_eq!(reloaded.saved.favorites, [id]);
        assert_eq!(reloaded.saved.lists["Mix"], [id]);
        assert_eq!(reloaded.saved.playlist_ids["Mix"], "PL1");
        assert_eq!(reloaded.song(id)["title"], "Test");
    }
}

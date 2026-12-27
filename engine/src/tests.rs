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

#[test]
fn listening_time_history_and_artist_rollups() {
    let mut e = lib();
    for (id, date, ms) in [
        ("content://a", 202601, 12000),
        ("content://b", 202601, 16000),
        ("content://c", 202602, 20000),
        ("content://a", 202512, 6000),
    ] {
        e.dispatch(json!({"op":"play","id":id}));
        e.dispatch(json!({"op":"heard","id":id,"period":date,"now":123,"hour":10,"day":23}));
        e.dispatch(json!({"op":"elapsed","id":id,"period":date,"value":ms}));
    }
    let m = e.dispatch(json!({"op":"wrapped","value":202601}));
    assert_eq!(m["ms"],28000);
    assert_eq!(m["artists"][0],json!(["A",28000]));
    assert_eq!(m["total"],54000);
    let y = e.dispatch(json!({"op":"wrapped","value":2026}));
    assert_eq!(y["starts"],3);
    assert_eq!(y["ms"],48000);
    assert_eq!(e.timeline(0)["total"],4);
    assert_eq!(e.timeline(1)["items"][0]["id"],"content://c");
    assert_eq!(e.timeline(0)["items"][0]["at"],123);
}

#[test]
fn profile_switch_separates_history_settings_and_playback() {
    let mut e = lib();
    e.dispatch(json!({"op":"collection","id":"one"}));
    e.dispatch(json!({"op":"play","id":"content://b"}));
    e.dispatch(json!({"op":"heard","id":"content://b","period":202602,"day":10}));
    e.dispatch(json!({"op":"elapsed","id":"content://b","period":202602,"value":10000}));
    e.dispatch(json!({"op":"theme","value":3}));
    e.dispatch(json!({"op":"history","name":"Test"}));
    e.dispatch(json!({"op":"save"}));
    e.dispatch(json!({"op":"collection","id":"two"}));
    assert_eq!(e.wrapped(2026)["ms"],0);
    assert_eq!(e.saved.theme,0);
    assert!(e.saved.history.is_empty());
    assert!(e.queue.is_empty());
    e.dispatch(json!({"op":"collection","id":"one"}));
    assert_eq!(e.current(),"content://b");
    assert_eq!(e.saved.theme,3);
    assert_eq!(e.saved.history,["Test"]);
    assert_eq!(e.wrapped(2026)["ms"],10000);
}

#[test]
fn flow_continues_only_at_queue_end_and_respects_repeat() {
    let mut e=lib();
    e.dispatch(json!({"op":"play","src":"artist","name":"A","id":"content://b"}));
    assert_eq!(e.extend_flow(10,10)["added"],0);
    e.shift("next");
    e.saved.repeat=2;
    assert_eq!(e.extend_flow(10,10)["added"],0);
    e.saved.repeat=0;
    assert_eq!(e.extend_flow(10,10)["added"],2);
    assert_eq!(e.shift("end")["play"]["id"],"content://b");
    assert_eq!(e.extend_flow(10,10)["added"],0);
}

#[test]
fn mixes_follow_history_age_and_mood() {
    let mut e=lib();
    e.dispatch(json!({"op":"play","id":"content://a"}));
    for _ in 0..3 {
        e.dispatch(json!({"op":"heard","id":"content://a","day":100,"hour":8}));
    }
    assert_eq!(e.mix("repeatMix",100,8),["content://a"]);
    assert!(e.mix("capsule",106,8).is_empty());
    assert_eq!(e.mix("capsule",107,8),["content://a"]);
    assert_ne!(e.mix("weekly",100,8)[0],"content://a");
    assert_eq!(e.mix("weekly",100,8),e.mix("weekly",100,21));
    assert_eq!(e.mix("timeMix",100,8)[0],"content://a");
    e.tracks.get_mut("content://c").unwrap().album="Piano rain".into();
    assert_eq!(e.ids(&json!({"src":"mood1"})),["content://c"]);
    assert_eq!(e.ids(&json!({"src":"mood3"})),["content://c"]);
    assert!(e.ids(&json!({"src":"mood0"})).is_empty());
}

#[test]
fn karaoke_progress_uses_word_duration_and_utf16() {
    let mut e=lib();
    e.dispatch(json!({"op":"loadLrc","data":"[00:01]<00:01>🎧 <00:03>test"}));
    let line=e.dispatch(json!({"op":"line","value":2000}));
    assert_eq!(line["fraction"],0.5);
    assert_eq!(line["to"],3);
    assert_eq!(e.dispatch(json!({"op":"line","value":3000}))["from"],3);
}

#[test]
fn lyric_reveal_follows_word_onsets_and_seeks() {
    let mut e = lib();
    e.dispatch(json!({"op":"loadLrc","data":"[00:01]<00:01.20>Halo <00:01.80>pagi <00:02.40>ini\n[00:03]Baru"}));
    for (ms, visible, next) in [
        (1000, 0, 200), (1200, 4, 600), (1799, 4, 1), (1800, 9, 600),
        (2400, 13, 600), (2999, 13, 1), (1350, 4, 450),
    ] {
        let cue = e.dispatch(json!({"op":"line","value":ms}));
        assert_eq!(cue["visible"], visible);
        assert_eq!(cue["nextIn"], next);
    }
    let new = e.dispatch(json!({"op":"line","value":3000}));
    assert_eq!(new["text"], "Baru");
    assert_eq!(new["visible"], 4);
}

#[test]
fn estimated_words_stop_at_breaks_and_resume() {
    let mut e = lib();
    e.dispatch(json!({"op":"loadLrc","data":"[00:01]A BB CCC\n[00:02.20]\n[00:05]D E"}));
    for (ms, end) in [(1000,1),(1399,1),(1400,4),(1800,8),(2199,8),(5000,1),(5420,3)] {
        assert_eq!(e.dispatch(json!({"op":"line","value":ms}))["visible"], end);
    }
    let pause = e.dispatch(json!({"op":"line","value":2200}));
    assert_eq!(pause["index"], -1);
    assert_eq!(pause["nextIn"], 2800);
}

#[test]
fn words_are_whole_utf16_even_with_syllables_and_repeats() {
    let mut e = lib();
    e.dispatch(json!({"op":"loadLrc","data":"[offset:+100]\n[00:01][00:05]<00:01>🎧<00:02> pa<00:02.30>gi"}));
    for (ms, end) in [(1100,2),(2099,2),(2100,7),(2400,7),(5100,2),(6100,7)] {
        assert_eq!(e.dispatch(json!({"op":"line","value":ms}))["visible"], end);
    }
}

#[test]
fn smart_shuffle_and_manual_next() {
    let mut e = lib();
    for seed in 1..50 {
        e.seed = seed;
        e.saved.recent = vec!["content://b".into()];
        e.dispatch(json!({"op":"play","random":true}));
        assert_ne!(e.current(), "content://b");
        let current = e.current().to_owned();
        e.dispatch(json!({"op":"enqueue","id":"content://b","soon":true}));
        assert_eq!(e.current(),current);
        assert_eq!(e.queue[1],"content://b");
        assert_eq!(e.queue.len(),3);
    }
}

#[test]
fn hidden_only_affects_suggestions_and_is_per_account() {
    let mut e = lib();
    e.dispatch(json!({"op":"visibility","id":"content://a","hidden":true}));
    for src in ["daily","weekly","made","flow","timeMix"] {
        assert!(!e.ids(&json!({"src":src})).iter().any(|id| id=="content://a"));
    }
    assert_eq!(e.ids(&json!({"q":"Satu"})),["content://a"]);
    e.dispatch(json!({"op":"visibility","id":"ytm:https://music.youtube.com/watch?v=abcdef","hidden":true}));
    let rows=e.dispatch(json!({"op":"recommendations","items":[{"id":"ytm:https://www.youtube.com/watch?v=abcdef&list=123"},{"id":"content://b"}]}));
    assert_eq!(rows["items"].as_array().unwrap().len(),1);
    e.dispatch(json!({"op":"collection","id":"other"}));
    assert!(!e.hidden("content://a"));
    e.dispatch(json!({"op":"collection","id":""}));
    assert!(e.hidden("content://a"));
    e.dispatch(json!({"op":"resetHidden"}));
    assert!(!e.hidden("content://a"));
}

#[test]
fn individual_search_deletion() {
    let mut e=lib();
    for q in ["Kopi","Teh","kopi"] { e.dispatch(json!({"op":"history","name":q})); }
    assert_eq!(e.saved.history,["kopi","Teh"]);
    e.dispatch(json!({"op":"forgetQuery","name":"kopi"}));
    assert_eq!(e.saved.history,["Teh"]);
}

#[test]
fn queue_and_profile_restore_keep_preferences() {
    let mut first = lib();
    first.dispatch(json!({"op":"play","id":"content://a"}));
    first.dispatch(json!({"op":"enqueue","id":"content://b","soon":true}));
    first.dispatch(json!({"op":"visibility","id":"content://b","hidden":true}));
    first.dispatch(json!({"op":"heard","id":"content://a","day":15,"hour":8}));
    let saved = first.dispatch(json!({"op":"save"}));
    let mut restored = Engine::default();
    restored.dispatch(json!({"op":"init","data":saved["data"]}));
    let tracks: Vec<_> = first.tracks.values().collect();
    restored.dispatch(json!({"op":"scan","items":tracks}));
    assert_eq!(restored.current(),"content://a");
    assert_eq!(restored.dispatch(json!({"op":"nextUp"}))["track"]["id"],"content://b");
    assert!(restored.hidden("content://b"));
    assert_eq!(restored.home(7,15)["greeting"],"Selamat pagi");
    assert_eq!(restored.home(21,15)["greeting"],"Selamat malam");
    assert_eq!(restored.home(7,15)["recent"][0]["id"],"content://a");
}

#[test]
fn large_collection_stays_unique_and_playable() {
    let mut e = Engine::default();
    let rows:Vec<_>=(0..5000).map(|n|json!({
        "id":format!("ytm:https://www.youtube.com/watch?v={n:011}"),"title":"Test"
    })).collect();
    for _ in 0..2 {
        e.dispatch(json!({"op":"syncImport","items":rows}));
    }
    assert_eq!(e.saved.favorites.len(),5000);
    let page = e.dispatch(json!({"op":"browse","src":"fav","idsOnly":true,"offset":4950,"limit":150}));
    assert_eq!(page["total"],5000);
    assert_eq!(page["items"].as_array().unwrap().len(),50);
    assert_eq!(page["items"][0],json!({"id":rows[4950]["id"]}));
    e.dispatch(json!({"op":"play","src":"fav","id":rows[40]["id"]}));
    e.prune();
    assert_eq!(e.saved.videos.len(),5000);
    e.dispatch(json!({"op":"collection","id":"second"}));
    e.dispatch(json!({"op":"collection","id":""}));
    assert_eq!(e.current(),rows[40]["id"].as_str().unwrap());
}

// Transparent poster cutouts for portraits shot against a plain background.
// Estimate the background at the corners, flood from the outer edge, soften the boundary.
fn distance(a: u32, b: u32) -> u32 {
    [0, 8, 16]
        .iter()
        .map(|s| ((a >> s) & 255).abs_diff((b >> s) & 255).pow(2))
        .sum::<u32>()
}
fn isolate(p: &mut [i32], w: usize, h: usize) -> bool {
    let n = w * h;
    if n != p.len() || w < 20 || h < 20 {
        return false;
    }
    let corners = [w + 1, 2 * w - 2, n - 2 * w + 1, n - w - 2];
    let candidates = corners.map(|i| p[i] as u32);
    let base = *candidates
        .iter()
        .max_by_key(|&&x| {
            candidates
                .iter()
                .filter(|&&y| distance(x, y) < 6400)
                .count()
        })
        .unwrap();
    let mut pending = Vec::<usize>::new();
    let mut seen = vec![false; n];
    for x in 0..w {
        pending.push(x);
        pending.push(n - w + x);
    }
    for y in 0..h {
        pending.push(y * w);
        pending.push(y * w + w - 1);
    }
    let mut count = 0;
    while let Some(i) = pending.pop() {
        if seen[i] {
            continue;
        }
        seen[i] = true;
        let d = distance(p[i] as u32, base);
        if d > 6100 {
            continue;
        }
        let opacity = d.saturating_sub(2200) * 255 / 3900;
        p[i] = ((p[i] as u32 & 0xffffff) | (opacity << 24)) as i32;
        count += 1;
        if i >= w {
            pending.push(i - w);
        }
        if i + w < n {
            pending.push(i + w);
        }
        if i % w > 0 {
            pending.push(i - 1);
        }
        if i % w + 1 < w {
            pending.push(i + 1);
        }
    }
    (n / 16..n * 9 / 10).contains(&count)
}
#[no_mangle]
pub extern "system" fn Java_id_bluesic_Core_cutout(
    env: jni::JNIEnv,
    _class: jni::objects::JClass,
    buf: jni::objects::JIntArray,
    w: i32,
    h: i32,
) -> jni::sys::jboolean {
    if !(20..=1600).contains(&w)
        || !(20..=1600).contains(&h)
        || env.get_array_length(&buf).ok() != Some(w * h)
    {
        return 0;
    }
    let mut pixels = vec![0; (w * h) as usize];
    if env.get_int_array_region(&buf, 0, &mut pixels).is_err() {
        return 0;
    }
    (isolate(&mut pixels, w as usize, h as usize)
        && env.set_int_array_region(&buf, 0, &pixels).is_ok()) as u8
}

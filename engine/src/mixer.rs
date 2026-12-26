// Playback choices, time alignment, stereo panning and equal-power crossfades.
use serde_json::{json, Value};

pub fn settings(style: usize, rate: f64, mode: usize) -> Value {
    let (tempo, pitch, space) = match style {
        1 => (1.18, 1.07, 0),
        2 => (0.83, 0.88, 1),
        3 => (1.22, 1.24, 0),
        4 => (0.94, 0.97, 0),
        6 => (1., 1., 2),
        _ => (1., 1., 0),
    };
    let fade = [0i32, -1, 2000, 4000, 7000][mode.min(4)];
    json!({"speed":(tempo*rate).clamp(0.5,2.),"pitch":pitch,"space":space,"pan":style==5,"fadeMs":fade})
}
pub fn gains(t: usize, remain: usize, fade: usize, pan: bool, duck: bool) -> Value {
    let fraction = if fade == 0 {
        0.
    } else {
        1. - (remain as f64 / fade as f64).min(1.)
    };
    let theta = fraction * std::f64::consts::FRAC_PI_2;
    let center = if pan {
        0.69 * (t as f64 * std::f64::consts::TAU / 10500.).sin()
    } else {
        0.
    };
    let attenuation = if duck { 0.22 } else { 1. };
    let left = attenuation * (1. - center.max(0.)).sqrt();
    let right = attenuation * (1. + center.min(0.)).sqrt();
    json!({"l":theta.cos()*left,"r":theta.cos()*right,"nl":theta.sin()*left,"nr":theta.sin()*right})
}

//! Icon and button geometry for the Android Canvas renderer.
//!
//! An icon is a list of subpaths on a 24-unit grid: a vertex count (negative for a closed fill),
//! then that many x, y pairs. Round shapes are unit-sized polygons centred on the origin.

use jni::JNIEnv;
use jni::objects::{JClass, JString};
use jni::sys::jfloatArray;
use std::f32::consts::TAU;

/// An open stroke through the points.
fn stroke(points: &[(f32, f32)]) -> Vec<f32> {
    std::iter::once(points.len() as f32).chain(points.iter().flat_map(|&(x, y)| [x, y])).collect()
}

/// A closed, filled polygon.
fn fill(points: &[(f32, f32)]) -> Vec<f32> {
    std::iter::once(-(points.len() as f32)).chain(points.iter().flat_map(|&(x, y)| [x, y])).collect()
}

/// A circle of `radius` around (cx, cy) as a closed stroke.
fn ring(cx: f32, cy: f32, radius: f32, steps: usize) -> Vec<f32> {
    let points: Vec<_> = (0..=steps)
        .map(|i| {
            let a = i as f32 / steps as f32 * TAU;
            (cx + a.cos() * radius, cy + a.sin() * radius)
        })
        .collect();
    stroke(&points)
}

fn polygon(count: usize, radius: impl Fn(f32) -> f32) -> Vec<f32> {
    (0..count)
        .flat_map(|i| {
            let a = i as f32 / count as f32 * TAU;
            [a.cos() * radius(a), a.sin() * radius(a)]
        })
        .collect()
}

/// A regular `sides`-gon with its corners pulled `round` of the way toward the circle, corner at angle 0.
fn rounded(sides: f32, round: f32) -> impl Fn(f32) -> f32 {
    move |a| {
        let half = TAU / sides / 2.0;
        let flat = half.cos() / ((a.rem_euclid(2.0 * half)) - half).cos();
        flat + (1.0 - flat) * round
    }
}

/// A triangle wave in -1..1 that peaks at 0, for straight-sided bursts.
fn tri(x: f32) -> f32 {
    2.0 * (2.0 * (x / TAU).rem_euclid(1.0) - 1.0).abs() - 1.0
}

/// The visualizer's expressive shapes in play order, asked for as "morph0", "morph1", ... (72 points each).
const MORPHS: [&str; 14] = [
    "morph-cookie4", "morph-sunny", "morph-clover4", "morph-pentagon", "morph-cookie9", "morph-burst", "morph-flower",
    "morph-triangle", "morph-cookie6", "morph-clover8", "morph-gem", "morph-softburst", "morph-oval", "morph-cookie12",
];

fn morph(kind: &str) -> Vec<f32> {
    let r: Box<dyn Fn(f32) -> f32> = match kind {
        "morph-cookie4" => Box::new(|a| 0.84 + 0.16 * (a * 4.0).cos()),
        "morph-cookie6" => Box::new(|a| 0.87 + 0.13 * (a * 6.0).cos()),
        "morph-cookie9" => Box::new(|a| 0.9 + 0.1 * (a * 9.0).cos()),
        "morph-cookie12" => Box::new(|a| 0.92 + 0.08 * (a * 12.0).cos()),
        "morph-clover4" => Box::new(|a| 0.62 + 0.38 * (a * 2.0).cos().abs().sqrt()),
        "morph-clover8" => Box::new(|a| 0.72 + 0.28 * (a * 4.0).cos().abs().powf(0.6)),
        "morph-flower" => Box::new(|a| 0.76 + 0.24 * (0.5 + 0.5 * (a * 6.0).cos()).sqrt()),
        "morph-sunny" => Box::new(|a| 0.88 + 0.12 * tri(a * 8.0)),
        "morph-burst" => Box::new(|a| 0.8 + 0.2 * tri(a * 12.0)),
        "morph-softburst" => Box::new(|a| 0.93 + 0.07 * (a * 10.0).cos()),
        "morph-pentagon" => Box::new(rounded(5.0, 0.3)),
        "morph-triangle" => Box::new(rounded(3.0, 0.45)),
        "morph-gem" => Box::new(rounded(4.0, 0.25)),
        "morph-oval" => Box::new(|a: f32| 1.0 / (a.cos().powi(2) + (a.sin() / 0.8).powi(2)).sqrt()),
        _ => return Vec::new(),
    };
    polygon(72, r)
}

fn heart(closed_fill: bool) -> Vec<f32> {
    let points: Vec<_> = (0..48)
        .map(|i| {
            let t = i as f32 / 48.0 * TAU;
            let x = 16.0 * t.sin().powi(3);
            let y = 13.0 * t.cos() - 5.0 * (2.0 * t).cos() - 2.0 * (3.0 * t).cos() - (4.0 * t).cos();
            (12.0 + x * 0.56, 11.2 - y * 0.56)
        })
        .collect();
    if closed_fill {
        fill(&points)
    } else {
        stroke(&[points.as_slice(), &points[..1]].concat())
    }
}

fn gear() -> Vec<f32> {
    let teeth: Vec<_> = (0..=64)
        .map(|i| {
            let a = i as f32 / 64.0 * TAU;
            let r = if (a / TAU * 8.0 + 0.25).fract() < 0.5 { 9.2 } else { 7.0 };
            (12.0 + a.cos() * r, 12.0 + a.sin() * r)
        })
        .collect();
    [stroke(&teeth), ring(12.0, 12.0, 3.0, 24)].concat()
}

/// The geometry for `kind`, or an empty list for an unknown name.
pub fn geometry(kind: &str) -> Vec<f32> {
    match kind {
        // Scallops for the play button: five lobes at rest, nine while playing.
        "button5" => polygon(120, |a| 0.91 + 0.055 * (a * 5.0).cos()),
        "button9" => polygon(120, |a| 0.91 + 0.055 * (a * 9.0).cos()),
        // Rounder lobes for empty-state badges: four (queue), six (lyrics), eight (search).
        "badge4" => polygon(120, |a| 0.86 + 0.1 * (a * 4.0).cos()),
        "badge6" => polygon(120, |a| 0.88 + 0.08 * (a * 6.0).cos()),
        "badge8" => polygon(120, |a| 0.9 + 0.06 * (a * 8.0).cos()),
        "play" => fill(&[(7., 4.), (20., 12.), (7., 20.)]),
        "pause" => [fill(&[(6., 5.), (10., 5.), (10., 19.), (6., 19.)]), fill(&[(14., 5.), (18., 5.), (18., 19.), (14., 19.)])].concat(),
        "previous" => [fill(&[(18.5, 5.), (7.5, 12.), (18.5, 19.)]), stroke(&[(5., 5.5), (5., 18.5)])].concat(),
        "next" => [fill(&[(5.5, 5.), (16.5, 12.), (5.5, 19.)]), stroke(&[(19., 5.5), (19., 18.5)])].concat(),
        "back" => [stroke(&[(13., 5.), (6., 12.), (13., 19.)]), stroke(&[(6., 12.), (20., 12.)])].concat(),
        "down" => stroke(&[(5., 9.), (12., 16.), (19., 9.)]),
        "chevron" => stroke(&[(9., 5.), (16., 12.), (9., 19.)]),
        "check" => stroke(&[(5., 12.5), (10., 17.5), (19., 7.)]),
        "close" => [stroke(&[(6., 6.), (18., 18.)]), stroke(&[(18., 6.), (6., 18.)])].concat(),
        "add" => [stroke(&[(12., 4.), (12., 20.)]), stroke(&[(4., 12.), (20., 12.)])].concat(),
        // Two arrows crossing: one rises left to right, the other falls, with a gap where they pass.
        "shuffle" => [
            stroke(&[(3., 17.), (8., 17.), (16., 7.), (21., 7.)]),
            stroke(&[(18., 4.), (21., 7.), (18., 10.)]),
            stroke(&[(3., 7.), (8., 7.), (10.5, 10.5)]),
            stroke(&[(13.5, 13.5), (16., 17.), (21., 17.)]),
            stroke(&[(18., 14.), (21., 17.), (18., 20.)]),
        ]
        .concat(),
        "repeat" | "repeat-one" => {
            let arrows = [
                stroke(&[(4., 11.), (4., 7.), (7., 7.), (19., 7.)]),
                stroke(&[(16., 4.), (19., 7.), (16., 10.)]),
                stroke(&[(20., 13.), (20., 17.), (17., 17.), (5., 17.)]),
                stroke(&[(8., 14.), (5., 17.), (8., 20.)]),
            ]
            .concat();
            if kind == "repeat" { arrows } else { [arrows, stroke(&[(11., 11.), (12.5, 10.), (12.5, 14.)])].concat() }
        }
        "volume" => [
            fill(&[(3.5, 9.), (7.5, 9.), (12.5, 5.), (12.5, 19.), (7.5, 15.), (3.5, 15.)]),
            stroke(&[(15.5, 8.5), (17.5, 11.), (17.5, 13.), (15.5, 15.5)]),
            stroke(&[(18.5, 6.), (21., 10.), (21., 14.), (18.5, 18.)]),
        ]
        .concat(),
        "more" => [ring(12., 5., 1.2, 12), ring(12., 12., 1.2, 12), ring(12., 19., 1.2, 12)].concat(),
        "queue" => [
            stroke(&[(4., 6.), (20., 6.)]),
            stroke(&[(4., 11.), (20., 11.)]),
            stroke(&[(4., 16.), (13., 16.)]),
            fill(&[(16.5, 13.5), (20.5, 16.), (16.5, 18.5)]),
        ]
        .concat(),
        "home" => stroke(&[(2.5, 11.5), (12., 3.5), (21.5, 11.5), (19., 11.5), (19., 19.5), (14., 19.5), (14., 14.), (10., 14.), (10., 19.5), (5., 19.5), (5., 11.5), (2.5, 11.5)]),
        "library" => [stroke(&[(4.5, 5.), (4.5, 19.)]), stroke(&[(9., 5.), (9., 19.)]), stroke(&[(13.5, 5.), (13.5, 19.)]), stroke(&[(17., 5.5), (20.5, 18.5)])].concat(),
        "settings" => gear(),
        // A speaker box with a small phone beside it: "play on another device".
        "devices" => [
            stroke(&[(3., 5.), (16., 5.), (16., 15.), (3., 15.), (3., 5.)]),
            stroke(&[(7., 19.), (12., 19.)]),
            stroke(&[(9.5, 15.), (9.5, 19.)]),
            stroke(&[(19., 9.), (22., 9.), (22., 19.), (19., 19.), (19., 9.)]),
        ]
        .concat(),
        "heart" => heart(true),
        "heart-outline" => heart(false),
        "search" => [ring(10.5, 10.5, 6.5, 24), stroke(&[(15.5, 15.5), (20.5, 20.5)])].concat(),
        "timer" => [ring(12.0, 13.5, 8.0, 32), stroke(&[(12., 9.), (12., 13.5), (15., 15.5)]), stroke(&[(10., 2.5), (14., 2.5)])].concat(),
        // An arrow down into a tray: download.
        "download" => [stroke(&[(12., 3.), (12., 14.5)]), stroke(&[(7., 10.), (12., 15.), (17., 10.)]), stroke(&[(4., 15.), (4., 20.), (20., 20.), (20., 15.)])].concat(),
        // A four-pointed star: Smart Shuffle.
        "sparkle" => fill(&[(12., 2.), (14.2, 9.8), (22., 12.), (14.2, 14.2), (12., 22.), (9.8, 14.2), (2., 12.), (9.8, 9.8)]),
        // Three linked dots.
        "share" => [ring(18.0, 5.5, 2.6, 16), ring(6.0, 12.0, 2.6, 16), ring(18.0, 18.5, 2.6, 16), stroke(&[(15.7, 6.8), (8.3, 10.7)]), stroke(&[(8.3, 13.3), (15.7, 17.2)])].concat(),
        // A record: the disc and its centre.
        "album" => [ring(12.0, 12.0, 9.0, 36), ring(12.0, 12.0, 2.5, 16)].concat(),
        // A head and shoulders.
        "artist" => [ring(12.0, 8.0, 4.0, 24), stroke(&[(4., 21.), (5., 17.5), (8., 15.), (12., 14.2), (16., 15.), (19., 17.5), (20., 21.)])].concat(),
        "note" => [stroke(&[(9., 17.), (9., 5.), (19., 3.), (19., 15.)]), ring(6., 18., 3., 16), ring(16., 16., 3., 16)].concat(),
        "people" => [ring(8., 7., 3., 16), ring(17., 8., 2.5, 16), stroke(&[(2., 21.), (3., 16.), (6., 13.), (10., 13.), (13., 16.), (14., 21.)]), stroke(&[(15., 14.), (19., 14.), (22., 18.), (22., 21.)])].concat(),
        "mix" => [stroke(&[(6., 3.), (6., 21.)]), stroke(&[(12., 3.), (12., 21.)]), stroke(&[(18., 3.), (18., 21.)]), stroke(&[(3., 9.), (9., 9.)]), stroke(&[(9., 16.), (15., 16.)]), stroke(&[(15., 7.), (21., 7.)])].concat(),
        "blend" => [ring(8., 10., 6., 28), ring(16., 14., 6., 28)].concat(),
        "prompt" => [stroke(&[(4., 3.), (20., 3.), (20., 21.), (4., 21.), (4., 3.)]), stroke(&[(10., 8.), (6., 12.), (10., 16.)]), stroke(&[(14., 8.), (18., 12.), (14., 16.)])].concat(),
        "jam" => [ring(8., 9., 3., 20), stroke(&[(2., 21.), (3., 17.), (6., 15.), (10., 15.), (13., 18.)]), stroke(&[(16., 4.), (19., 7.), (20., 11.)]), stroke(&[(14., 7.), (16., 9.), (17., 12.)]), stroke(&[(17., 15.), (17., 21.)]), stroke(&[(14., 18.), (20., 18.)])].concat(),
        _ if kind.starts_with("morph") => kind[5..].parse::<usize>().ok().and_then(|i| MORPHS.get(i)).map_or_else(Vec::new, |name| morph(name)),
        _ => Vec::new(),
    }
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_spatch_SpatchUi_nativeGeometry(mut env: JNIEnv, _: JClass, kind: JString) -> jfloatArray {
    let Ok(kind) = env.get_string(&kind).map(String::from) else { return std::ptr::null_mut() };
    let data = geometry(&kind);
    let Ok(array) = env.new_float_array(data.len() as i32) else { return std::ptr::null_mut() };
    if env.set_float_array_region(&array, 0, &data).is_err() {
        return std::ptr::null_mut();
    }
    array.into_raw()
}

#[cfg(test)]
mod tests {
    use super::*;

    const ICONS: [&str; 35] = [
        "play", "pause", "previous", "next", "back", "down", "chevron", "check", "close", "add", "note", "people", "mix", "blend", "prompt", "jam", "shuffle", "repeat", "repeat-one", "volume", "queue",
        "home", "library", "settings", "heart", "heart-outline", "search", "timer", "devices", "album", "artist", "share", "sparkle", "download", "more",
    ];

    #[test]
    fn every_icon_is_well_formed_and_inside_its_box() {
        for kind in ICONS {
            let data = geometry(kind);
            let mut rest = data.as_slice();
            assert!(!rest.is_empty(), "{kind} is empty");
            while let [count, tail @ ..] = rest {
                let length = count.abs() as usize * 2;
                assert!(length >= 4 && tail.len() >= length, "{kind}: bad subpath");
                assert!(tail[..length].iter().all(|v| (0.0..=24.0).contains(v)), "{kind}: outside the grid");
                rest = &tail[length..];
            }
        }
    }

    #[test]
    fn the_play_button_has_five_and_nine_lobes() {
        for (name, lobes) in [("button5", 5), ("button9", 9)] {
            let radii: Vec<f32> = geometry(name).as_chunks::<2>().0.iter().map(|[x, y]| x.hypot(*y)).collect();
            let n = radii.len();
            let peaks = (0..n).filter(|&i| radii[i] > radii[(i + n - 1) % n] && radii[i] >= radii[(i + 1) % n]).count();
            assert_eq!(peaks, lobes);
        }
    }

    #[test]
    fn every_morph_has_72_points_on_the_unit_ring() {
        assert!(geometry(&format!("morph{}", MORPHS.len())).is_empty());
        for (i, name) in MORPHS.iter().enumerate() {
            let radii: Vec<f32> = geometry(&format!("morph{i}")).as_chunks::<2>().0.iter().map(|[x, y]| x.hypot(*y)).collect();
            assert_eq!(radii.len(), 72, "{name}");
            assert!(radii.iter().all(|r| (0.55..=1.001).contains(r)), "{name}: radius out of range");
            assert!(radii.iter().any(|r| *r > 0.99), "{name}: never reaches the rim");
        }
    }
}

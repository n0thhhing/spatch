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

/// Rays per expressive shape; enough for twelve scallops to stay round after the renderer's smoothing.
const MORPH_POINTS: usize = 144;

/// The visualizer's Material 3 expressive shapes in play order, asked for as "morph0", "morph1", ...
const MORPHS: [&str; 16] = [
    "cookie4", "sunny", "clover4", "pentagon", "cookie9", "burst", "flower", "triangle", "cookie6", "clover8", "gem",
    "softburst", "verysunny", "cookie12", "square", "boom",
];

/// A closed outline with every corner replaced by a circular arc of radius `round` (in unit-radius terms), clamped so
/// neighbouring arcs never overlap. Concave corners round the same way, which gives cookies their soft valleys.
fn round_corners(corners: &[(f32, f32, f32)]) -> Vec<(f32, f32)> {
    let n = corners.len();
    let mut out = Vec::with_capacity(n * 17);
    for i in 0..n {
        let (px, py, _) = corners[(i + n - 1) % n];
        let (vx, vy, round) = corners[i];
        let (nx, ny, _) = corners[(i + 1) % n];
        let (ax, ay, bx, by) = (px - vx, py - vy, nx - vx, ny - vy);
        let (la, lb) = (ax.hypot(ay), bx.hypot(by));
        let (u1, u2) = ((ax / la, ay / la), (bx / lb, by / lb));
        let turn = (u1.0 * u2.0 + u1.1 * u2.1).clamp(-1.0, 1.0).acos();
        if round <= 0.0 || turn > std::f32::consts::PI - 1e-4 {
            out.push((vx, vy));
            continue;
        }
        let cut = (round / (turn / 2.0).tan()).min(0.5 * la.min(lb));
        let radius = cut * (turn / 2.0).tan();
        let (bisx, bisy) = (u1.0 + u2.0, u1.1 + u2.1);
        let lbis = bisx.hypot(bisy);
        let reach = radius / (turn / 2.0).sin();
        let (cx, cy) = (vx + bisx / lbis * reach, vy + bisy / lbis * reach);
        let start = (vy + u1.1 * cut - cy).atan2(vx + u1.0 * cut - cx);
        let end = (vy + u2.1 * cut - cy).atan2(vx + u2.0 * cut - cx);
        let sweep = (end - start + std::f32::consts::PI).rem_euclid(TAU) - std::f32::consts::PI;
        out.extend((0..=16).map(|k| {
            let t = start + sweep * k as f32 / 16.0;
            (cx + radius * t.cos(), cy + radius * t.sin())
        }));
    }
    out
}

/// A star with `points` tips on the unit circle and valleys at `inner`, rounded by `tip` and `valley`; tip up.
fn star(points: usize, inner: f32, tip: f32, valley: f32) -> Vec<(f32, f32)> {
    let corners: Vec<_> = (0..points * 2)
        .map(|i| {
            let a = -TAU / 4.0 + i as f32 * TAU / (points * 2) as f32;
            let (r, round) = if i % 2 == 0 { (1.0, tip) } else { (inner, valley) };
            (a.cos() * r, a.sin() * r, round)
        })
        .collect();
    round_corners(&corners)
}

/// A regular polygon with rounded corners, the first corner at `start`.
fn regular(sides: usize, round: f32, start: f32) -> Vec<(f32, f32)> {
    let corners: Vec<_> = (0..sides).map(|i| {
        let a = start + i as f32 * TAU / sides as f32;
        (a.cos(), a.sin(), round)
    }).collect();
    round_corners(&corners)
}

/// The radius along each of `MORPH_POINTS` rays from the centre to the outline's far edge.
fn rays(outline: &[(f32, f32)]) -> Vec<f32> {
    (0..MORPH_POINTS)
        .map(|i| {
            let (dx, dy) = ((i as f32 / MORPH_POINTS as f32 * TAU).cos(), (i as f32 / MORPH_POINTS as f32 * TAU).sin());
            (0..outline.len())
                .filter_map(|j| {
                    let ((ax, ay), (bx, by)) = (outline[j], outline[(j + 1) % outline.len()]);
                    let (ex, ey) = (bx - ax, by - ay);
                    let den = dx * ey - dy * ex;
                    if den.abs() < 1e-9 {
                        return None;
                    }
                    let (t, u) = ((ax * ey - ay * ex) / den, (ax * dy - ay * dx) / den);
                    (t > 0.0 && (-1e-5..=1.0 + 1e-5).contains(&u)).then_some(t)
                })
                .fold(0.0, f32::max)
        })
        .collect()
}

/// Round leaves as overlapping circles, the way Material's clovers and flower read, with the pinches softened.
fn lobes(count: usize, leaf: f32) -> Vec<f32> {
    let reach = 1.0 - leaf;
    let raw: Vec<f32> = (0..MORPH_POINTS)
        .map(|i| {
            let a = i as f32 / MORPH_POINTS as f32 * TAU;
            (0..count)
                .map(|k| {
                    let off = a - (-TAU / 4.0 + k as f32 * TAU / count as f32);
                    let side = reach * off.sin();
                    if side.abs() > leaf { 0.0 } else { reach * off.cos() + (leaf * leaf - side * side).sqrt() }
                })
                .fold(reach, f32::max)
        })
        .collect();
    let n = raw.len();
    (0..n).map(|i| (raw[(i + n - 2) % n] + 2.0 * raw[(i + n - 1) % n] + 3.0 * raw[i] + 2.0 * raw[(i + 1) % n] + raw[(i + 2) % n]) / 9.0).collect()
}

/// One expressive shape as `MORPH_POINTS` unit points, the first ray pointing right.
fn morph(kind: &str) -> Vec<f32> {
    let radii = match kind {
        "cookie4" => rays(&star(4, 0.72, 0.34, 0.34)),
        "cookie6" => rays(&star(6, 0.75, 0.3, 0.3)),
        "cookie9" => rays(&star(9, 0.8, 0.22, 0.22)),
        "cookie12" => rays(&star(12, 0.82, 0.15, 0.15)),
        "sunny" => rays(&star(8, 0.8, 0.12, 0.12)),
        "verysunny" => rays(&star(8, 0.62, 0.1, 0.1)),
        "burst" => rays(&star(12, 0.72, 0.05, 0.05)),
        "softburst" => rays(&star(10, 0.74, 0.14, 0.14)),
        "boom" => rays(&star(15, 0.48, 0.06, 0.06)),
        "pentagon" => rays(&regular(5, 0.28, -TAU / 4.0)),
        "triangle" => rays(&regular(3, 0.32, -TAU / 4.0)),
        "gem" => rays(&regular(6, 0.3, 0.0)),
        "square" => rays(&regular(4, 0.38, TAU / 8.0)),
        "clover4" => lobes(4, 0.5),
        "clover8" => lobes(8, 0.3),
        "flower" => lobes(8, 0.24),
        _ => return Vec::new(),
    };
    // Scaled so every shape's tips touch the unit ring.
    let peak = radii.iter().copied().fold(0.0, f32::max);
    radii.iter().enumerate().flat_map(|(i, r)| {
        let a = i as f32 / MORPH_POINTS as f32 * TAU;
        [a.cos() * r / peak, a.sin() * r / peak]
    }).collect()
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
    fn every_morph_is_a_star_shaped_outline_touching_the_unit_ring() {
        assert!(geometry(&format!("morph{}", MORPHS.len())).is_empty());
        for (i, name) in MORPHS.iter().enumerate() {
            let radii: Vec<f32> = geometry(&format!("morph{i}")).as_chunks::<2>().0.iter().map(|[x, y]| x.hypot(*y)).collect();
            assert_eq!(radii.len(), MORPH_POINTS, "{name}");
            assert!(radii.iter().all(|r| (0.4..=1.001).contains(r)), "{name}: radius out of range");
            assert!(radii.iter().any(|r| *r > 0.99), "{name}: never reaches the rim");
        }
    }
}

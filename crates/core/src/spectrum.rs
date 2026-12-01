//! The visualizer's analysis, from Android's Visualizer FFT of Spotify's audio session or, reading the audio directly,
//! from Spatch's own full-precision FFT (with a longer window for the low end). Band *amplitudes* (linear, not dB) over
//! one slow shared reference keep the balance between bands, so a hit still lands tall; dB scaling flattens it into
//! equal bars. The Lively bands instead judge each band against itself, so the pattern moves with the music.

use jni::JNIEnv;
use jni::objects::{JByteArray, JClass, JFloatArray};
use jni::sys::{jboolean, jfloat, jint, jlong};
use std::sync::Mutex;

pub const BANDS: usize = 48;
/// Points in the Scope style's waveform (per side of the ring, mirrored like the bars).
pub const SCOPE: usize = 36;
const MIN_REFERENCE: f32 = 0.05;
const INITIAL_REFERENCE: f32 = 0.25;
const KNEE: f32 = 1.8;

pub struct Analyzer {
    /// 48 log-spaced bands from 40 Hz to 16 kHz, 0..1.
    pub bands: [f32; BANDS],
    /// 0..1, eased: the low end, the whole spectrum, and the last kick (decays to 0).
    pub bass: f32,
    pub level: f32,
    pub kick: f32,
    pub strongest: f32,
    pub reference: f32,
    /// The Lively response, 0..1: the plain bands' shared-reference look with the top gently lifted, plus a punch for
    /// whatever has just risen above its short average.
    pub lively: [f32; BANDS],
    lively_average: [f32; BANDS],
    lively_reference: f32,
    /// Each band in decibels (60 dB of range), the classic equalizer look where every band sits at a similar height.
    pub decibels: [f32; BANDS],
    /// The waveform for the Scope style: 36 points, 0..1 around 0.5, scaled by a slowly falling peak so quiet and loud
    /// passages both fill the ring.
    pub scope: [f32; SCOPE],
    scope_peak: f32,
    average: f32,
    kick_at: i64,
}

/// One capture's power per FFT bin (bin 0 unused), scaled like Android's Visualizer bytes, with an optional longer
/// capture for the low end, where 1024 samples give only a few bins.
pub struct Spectrum {
    pub power: Vec<f32>,
    pub len: usize,
    pub low: Option<(Vec<f32>, usize)>,
    pub rate_hz: f32,
}

/// Bands that end below this read the longer capture when there is one.
const LOW_SPLIT_HZ: f32 = 320.0;

impl Spectrum {
    /// From Android's interleaved re/im bytes (`Visualizer.getFft`).
    pub fn from_bytes(fft: &[i8], rate_hz: f32) -> Self {
        let power = (0..fft.len() / 2)
            .map(|k| if k == 0 { 0.0 } else { ((fft[k * 2] as f32).powi(2) + (fft[k * 2 + 1] as f32).powi(2)) / (128.0 * 128.0) })
            .collect();
        Spectrum { power, len: fft.len(), low: None, rate_hz }
    }

    /// Whether the low end has only just jumped. The longer capture tapers its newest samples almost to nothing, so
    /// it reports a kick tens of milliseconds late; until it catches up, the short capture holds clearly more.
    fn onset(&self, low: &[f32], low_len: usize) -> bool {
        let held = |power: &[f32], len: usize| bins(len, self.rate_hz, 40.0, LOW_SPLIT_HZ).map_or(0.0, |(s, e)| power[s..=e].iter().sum::<f32>());
        let recent = held(&self.power, self.len);
        recent > 0.001 && recent > held(low, low_len) * 1.5
    }

    fn pick(&self, to: f32) -> (&[f32], usize) {
        match &self.low {
            Some((power, len)) if to <= LOW_SPLIT_HZ && !self.onset(power, *len) => (power, *len),
            _ => (&self.power, self.len),
        }
    }

    /// Amplitude of a frequency range: the root of its summed power, 0..~1.
    fn amplitude(&self, from: f32, to: f32) -> f32 {
        let (power, len) = self.pick(to);
        bins(len, self.rate_hz, from, to).map_or(0.0, |(s, e)| power[s..=e].iter().map(|&p| p as f64).sum::<f64>().sqrt() as f32)
    }

    /// A range's mean power as a 0..1 level on a dB scale (silence 0); used for the glow and kicks, not the bars.
    fn display_level(&self, from: f32, to: f32) -> f32 {
        let Some((s, e)) = bins(self.len, self.rate_hz, from, to) else { return 0.0 };
        let mean = self.power[s..=e].iter().map(|&p| p as f64).sum::<f64>() / (e - s + 1) as f64;
        if mean <= 0.0 { 0.0 } else { (((10.0 * mean.log10() + 48.0) / 44.0) as f32).clamp(0.0, 1.0) }
    }
}

impl Default for Analyzer {
    fn default() -> Self {
        Self::new()
    }
}

impl Analyzer {
    pub const fn new() -> Self {
        Analyzer {
            bands: [0.0; BANDS],
            bass: 0.0,
            level: 0.0,
            kick: 0.0,
            strongest: 0.0,
            reference: INITIAL_REFERENCE,
            lively: [0.0; BANDS],
            lively_average: [0.0; BANDS],
            lively_reference: INITIAL_REFERENCE,
            decibels: [0.0; BANDS],
            scope: [0.5; SCOPE],
            scope_peak: 0.05,
            average: 0.0,
            kick_at: 0,
        }
    }

    /// One capture.
    pub fn step(&mut self, spectrum: &Spectrum, dt_ms: f32, now_ms: i64) {
        let ease = |value: &mut f32, target: f32, rise: f32, fall: f32| {
            *value += (target - *value) * (1.0 - (-dt_ms / if target > *value { rise } else { fall }).exp());
        };
        let low = spectrum.display_level(40.0, 160.0);
        let all = spectrum.display_level(40.0, 12_000.0);
        ease(&mut self.bass, low, 18.0, 120.0);
        ease(&mut self.level, all, 30.0, 200.0);
        self.average += (low - self.average) * (1.0 - (-dt_ms / 900.0).exp());
        // A kick: the low end jumps well above its recent average, at most ~4 per second.
        if low > 0.18 && low > self.average * 1.32 && now_ms - self.kick_at > 240 {
            self.kick_at = now_ms;
            self.kick = ((low - self.average) * 3.0 + 0.35).min(1.0);
        }
        self.kick *= (-dt_ms / 260.0).exp();

        let seconds = dt_ms / 1000.0;
        let mut amplitude = [0.0f32; BANDS];
        for (i, a) in amplitude.iter_mut().enumerate() {
            let from = 40.0 * 400f32.powf(i as f32 / BANDS as f32);
            let to = 40.0 * 400f32.powf((i + 1) as f32 / BANDS as f32);
            *a = spectrum.amplitude(from, to);
        }
        self.strongest = amplitude.iter().copied().fold(0.0, f32::max);
        if self.strongest > 0.005 {
            let target = self.strongest.max(MIN_REFERENCE);
            let tc = if target > self.reference { 0.35 } else { 3.0 };
            self.reference += (target - self.reference) * (1.0 - (-seconds / tc).exp());
        }
        let attack = 1.0 - (-seconds / 0.008).exp();
        let release = 1.0 - (-seconds / 0.065).exp();
        for (band, a) in self.bands.iter_mut().zip(amplitude) {
            let relative = (a - 0.0001).max(0.0) / self.reference;
            let target = 1.0 - (-KNEE * relative.powf(0.85)).exp();
            *band += (target - *band) * if target > *band { attack } else { release };
            if *band < 0.0001 {
                *band = 0.0;
            }
        }
        self.step_lively(&amplitude, seconds);
    }

    fn step_lively(&mut self, amplitude: &[f32; BANDS], seconds: f32) {
        let attack = 1.0 - (-seconds / 0.008).exp();
        let release = 1.0 - (-seconds / 0.065).exp();
        let short = 1.0 - (-seconds / 0.3).exp();
        // About +1.5 dB an octave (level at 1 kHz): enough to give the top some height without flattening the mix.
        let tilted: Vec<f32> = (0..BANDS).map(|i| amplitude[i] * (40.0 * 400f32.powf((i as f32 + 0.5) / BANDS as f32) / 1000.0).powf(0.25)).collect();
        let strongest = tilted.iter().copied().fold(0.0, f32::max);
        if strongest > 0.005 {
            let target = strongest.max(MIN_REFERENCE);
            let tc = if target > self.lively_reference { 0.35 } else { 3.0 };
            self.lively_reference += (target - self.lively_reference) * (1.0 - (-seconds / tc).exp());
        }
        for i in 0..BANDS {
            let target = lively(tilted[i], self.lively_average[i], self.lively_reference);
            self.lively_average[i] += (tilted[i] - self.lively_average[i]) * short;
            let band = &mut self.lively[i];
            *band += (target - *band) * if target > *band { attack } else { release };
            // Decibels: 60 dB of range below full scale, eased like the plain bands.
            let db = ((20.0 * amplitude[i].max(1e-6).log10() + 60.0) / 60.0).clamp(0.0, 1.0);
            let shown = &mut self.decibels[i];
            *shown += (db - *shown) * if db > *shown { attack } else { release };
        }
    }

    /// The Scope style's waveform from the latest samples (-1..1).
    pub fn set_wave(&mut self, samples: &[f32], seconds: f32) {
        if samples.len() < SCOPE {
            return;
        }
        let per = samples.len() / SCOPE;
        let points: Vec<f32> = (0..SCOPE).map(|j| samples[j * per..(j + 1) * per].iter().sum::<f32>() / per as f32).collect();
        let loudest = points.iter().fold(0.0f32, |m, v| m.max(v.abs()));
        self.scope_peak = loudest.max(self.scope_peak * (-seconds / 2.0).exp()).max(0.02);
        for (out, v) in self.scope.iter_mut().zip(points) {
            *out = (0.5 + 0.5 * v / self.scope_peak).clamp(0.0, 1.0);
        }
    }
}

/// One band's Lively value: the plain look (its level over the shared reference, through the same soft knee) plus a
/// punch for how far it has just risen above its short average, so hits jump while the shape stays the music's.
pub fn lively(level: f32, average: f32, reference: f32) -> f32 {
    let relative = (level - 0.0001).max(0.0) / reference;
    let plain = 1.0 - (-KNEE * relative.powf(0.85)).exp();
    (plain + 0.6 * (level - average).max(0.0) / reference).min(1.0)
}

/// The FFT bins between two frequencies (Hz): (first, last), at least one bin.
fn bins(len: usize, rate_hz: f32, from: f32, to: f32) -> Option<(usize, usize)> {
    if rate_hz <= 0.0 || len < 4 {
        return None;
    }
    let max = len / 2 - 1;
    let start = ((from * len as f32 / rate_hz).round() as usize).clamp(1, max);
    let end = ((to * len as f32 / rate_hz).round() as usize).max(start).min(max);
    Some((start, end))
}

/// `levels` spread over `per_side` bars with the bass given 46% of
/// them for 30% of the bands; a bar covering several bands shows the strongest, so a narrow peak survives.
pub fn bass_expanded(levels: &[f32], per_side: usize) -> Vec<f32> {
    if levels.is_empty() || per_side == 0 {
        return Vec::new();
    }
    let last = (levels.len() - 1) as f32;
    let positions: Vec<f32> = (0..per_side)
        .map(|i| {
            let p = if per_side == 1 { 0.0 } else { i as f32 / (per_side - 1) as f32 };
            let source = if p <= 0.46 { p / 0.46 * 0.30 } else { 0.30 + (p - 0.46) / 0.54 * 0.70 };
            source * last
        })
        .collect();
    let at = |pos: f32| {
        let lo = (pos.floor() as usize).min(levels.len() - 1);
        let hi = (lo + 1).min(levels.len() - 1);
        let t = pos - lo as f32;
        (levels[lo] * (1.0 - t) + levels[hi] * t).clamp(0.0, 1.0)
    };
    (0..per_side)
        .map(|i| {
            let pos = positions[i];
            let lower = if i == 0 { 0.0 } else { (positions[i - 1] + pos) / 2.0 };
            let upper = if i == per_side - 1 { last } else { (pos + positions[i + 1]) / 2.0 };
            if upper - lower <= 1.0 {
                return at(pos);
            }
            let inner = (lower.ceil() as usize..=upper.floor() as usize).map(|b| levels[b]);
            inner.fold(at(lower).max(at(upper)), f32::max).clamp(0.0, 1.0)
        })
        .collect()
}

static ANALYZER: Mutex<Analyzer> = Mutex::new(Analyzer::new());

/// The Shapes style's families, as indexes into `shapes::MORPHS`: soft for quiet passages, round lobes for the low end,
/// points for bright ones, polygons in between.
const FAMILIES: [&[usize]; 4] = [&[13, 11, 4, 8], &[2, 6, 9, 0], &[5, 1, 12, 15], &[3, 10, 14, 7]];
const CALM: usize = 0;
const BASS: usize = 1;
const BRIGHT: usize = 2;
const MID: usize = 3;

/// The family for the music right now, from quick averages against the song's own: quieter than the song is calm;
/// louder, or a shift towards the low end or the top, picks bass or bright; else mid.
fn family_for(now: [f32; 3], song: [f32; 3]) -> usize {
    let [all, low, high] = now;
    let [song_all, song_low, song_high] = song;
    let energy = all / song_all.max(0.02);
    let bass = (low / all.max(0.01)) / (song_low / song_all.max(0.01)).max(0.05);
    let bright = (high / all.max(0.01)) / (song_high / song_all.max(0.01)).max(0.05);
    if energy < 0.78 {
        CALM
    } else if energy > 1.12 || bass > 1.1 || bright > 1.1 {
        if bright > bass { BRIGHT } else { BASS }
    } else {
        MID
    }
}

/// The parts the analyser's bands are averaged into to describe how the music sounds, plus its loudness.
const GROUPS: usize = 8;

/// How far the last moment (`recent`) has moved from the passage before it (`before`): the three groups that changed
/// most, each against its own level, plus the change in loudness. Only the biggest count, so one instrument coming in
/// shows even when the rest of the mix carries on as it was.
fn novelty(recent: &[f32; GROUPS + 1], before: &[f32; GROUPS + 1]) -> f32 {
    let mut moved: [f32; GROUPS] = std::array::from_fn(|k| (recent[k] - before[k]).abs() / (recent[k].max(before[k]) + 0.15));
    moved.sort_by(|a, b| b.total_cmp(a));
    moved[..3].iter().sum::<f32>() / 3.0 + 1.2 * (recent[GROUPS] - before[GROUPS]).abs()
}

/// Chooses the Shapes style's shape from the music, and changes it where the music changes: a drop, a chorus, a
/// breakdown, an instrument coming in. The last second is compared with the few seconds before it, and a change has to
/// stand well above what this song does all the time, so a steady beat holds its shape and a quiet change in a calm
/// song still counts. The new shape lands on the next kick, from a family that suits the new passage (judged against
/// the song itself). Without audio to read, a song keeps one shape.
pub struct ShapePicker {
    /// Quick and song-long averages of everything, the low end and the top, which choose the family.
    now: [f32; 3],
    song: [f32; 3],
    /// The last second and the passage before it, which find the changes. `None` until audio has been read.
    heard: Option<([f32; GROUPS + 1], [f32; GROUPS + 1])>,
    /// How much this song usually differs from itself.
    typical: f32,
    /// Set once the difference has settled again, so one change is counted once.
    armed: bool,
    /// When a change was found that is still waiting for a kick to land on.
    found_at: Option<i64>,
    kick_held: bool,
    step: usize,
    song_key: Option<i32>,
    song_at: i64,
    shape: Option<usize>,
    changed_at: i64,
}

impl ShapePicker {
    pub const fn new() -> Self {
        ShapePicker { now: [0.0; 3], song: [0.0; 3], heard: None, typical: 0.0, armed: true, found_at: None, kick_held: false, step: 0, song_key: None, song_at: 0, shape: None, changed_at: 0 }
    }

    /// One frame: `music`, when it can be read, is the analyser's bands (evenly spaced in pitch), the overall level and
    /// the kick; `song_key` is anything that changes with the song. Returns the shape to show, below `count`.
    pub fn step(&mut self, music: Option<(&[f32], f32, f32)>, song_key: i32, now_ms: i64, dt_ms: f32, count: usize) -> usize {
        let new_song = self.song_key != Some(song_key);
        if new_song {
            self.song_key = Some(song_key);
            self.song_at = now_ms;
            self.song = self.now;
            self.heard = None;
            self.typical = 0.0;
            self.armed = true;
            self.found_at = None;
        }
        let mut change = false;
        if let Some((bars, loud, kick)) = music.filter(|m| m.0.len() >= BANDS) {
            let mean = |r: std::ops::Range<usize>| r.clone().map(|i| bars[i]).sum::<f32>() / r.len() as f32;
            let ease = |tau: f32| 1.0 - (-dt_ms / tau).exp();
            let level = [mean(0..BANDS), mean(0..BANDS / 4), mean(BANDS * 2 / 3..BANDS)];
            // The song's own average starts as quick as the other and slows to eight seconds as the song goes on, so
            // its first moments aren't mistaken for a drop.
            let slow = ease(((now_ms - self.song_at) as f32).clamp(800.0, 8000.0));
            for (k, &lvl) in level.iter().enumerate() {
                self.now[k] += (lvl - self.now[k]) * ease(800.0);
                self.song[k] += (lvl - self.song[k]) * slow;
            }

            let mut sound = [loud; GROUPS + 1];
            for (k, slot) in sound[..GROUPS].iter_mut().enumerate() {
                *slot = mean(k * BANDS / GROUPS..(k + 1) * BANDS / GROUPS);
            }
            let (recent, before) = self.heard.get_or_insert((sound, sound));
            for k in 0..=GROUPS {
                recent[k] += (sound[k] - recent[k]) * ease(900.0);
                before[k] += (recent[k] - before[k]) * ease(5000.0);
            }
            // Just after a change the last second is still arriving, so the passage to compare against follows it.
            if now_ms - self.changed_at < 2500 {
                *before = *recent;
            }
            let moved = novelty(recent, before);
            let bar = (self.typical * 1.7).max(0.11);
            self.typical += (moved.min(0.4) - self.typical) * ease(10_000.0);
            // The first seconds of a song are still settling, and shapes shouldn't flicker through a busy passage.
            if self.armed && moved > bar && now_ms - self.song_at > 4000 && now_ms - self.changed_at > 4000 {
                self.armed = false;
                self.found_at = Some(now_ms);
            } else if moved < bar * 0.6 {
                self.armed = true;
            }
            // A kick counts once, as it rises.
            let kicked = kick > 0.55 && !self.kick_held;
            self.kick_held = kick > 0.4;
            if self.found_at.is_some_and(|found| kicked || now_ms - found > 600) {
                self.found_at = None;
                change = true;
            }
        }
        if new_song || change || self.shape.is_none() {
            let members = FAMILIES[family_for(self.now, self.song)];
            let seed = song_key as u32 as usize;
            let pick = |step: usize| members[(seed + step) % members.len()] % count.max(1);
            if change {
                self.step += 1;
                if Some(pick(self.step)) == self.shape {
                    self.step += 1;
                }
            }
            self.shape = Some(pick(self.step));
            self.changed_at = now_ms;
        }
        self.shape.unwrap_or(0)
    }
}

impl Default for ShapePicker {
    fn default() -> Self {
        Self::new()
    }
}

static PICKER: Mutex<ShapePicker> = Mutex::new(ShapePicker::new());

/// The shape the Shapes style should show now (see `ShapePicker`); `live` when the music can be read.
#[unsafe(no_mangle)]
pub extern "system" fn Java_spatch_SpatchUi_nativeShape(_: JNIEnv, _: JClass, live: jboolean, song_key: jint, now_ms: jlong, dt_ms: jfloat, count: jint) -> jint {
    let (bars, loud, kick) = {
        let analyzer = ANALYZER.lock().unwrap();
        (analyzer.bands, analyzer.level, analyzer.kick)
    };
    let music = (live != 0).then_some((&bars[..], loud, kick));
    PICKER.lock().unwrap().step(music, song_key, now_ms, dt_ms, count.max(1) as usize) as jint
}

pub(crate) fn analyse_into(spectrum: &Spectrum, dt_ms: f32, now_ms: i64) -> [f32; BANDS + 5] {
    let mut a = ANALYZER.lock().unwrap();
    a.step(spectrum, dt_ms, now_ms);
    let mut values = [0.0f32; BANDS + 5];
    values[..BANDS].copy_from_slice(&a.bands);
    values[BANDS] = a.bass;
    values[BANDS + 1] = a.level;
    values[BANDS + 2] = a.kick;
    values[BANDS + 3] = a.strongest;
    values[BANDS + 4] = a.reference;
    values
}

/// Analyses one capture and writes bands, then bass, level, kick, strongest and reference, into `out` (53 floats).
#[unsafe(no_mangle)]
pub extern "system" fn Java_spatch_Audio_nativeAnalyse(
    env: JNIEnv, _: JClass, fft: JByteArray, rate_hz: jint, dt_ms: jfloat, now_ms: jlong, out: JFloatArray,
) {
    let Ok(len) = env.get_array_length(&fft) else { return };
    let mut bytes = vec![0i8; len as usize];
    if env.get_byte_array_region(&fft, 0, &mut bytes).is_err() {
        return;
    }
    let values = analyse_into(&Spectrum::from_bytes(&bytes, rate_hz as f32), dt_ms, now_ms);
    let _ = env.set_float_array_region(&out, 0, &values);
}

/// The Visualizer's waveform bytes (unsigned, 128 is silence), for the Scope style.
#[unsafe(no_mangle)]
pub extern "system" fn Java_spatch_Audio_nativeWaveform(env: JNIEnv, _: JClass, wave: JByteArray, dt_ms: jfloat) {
    let Ok(len) = env.get_array_length(&wave) else { return };
    let mut bytes = vec![0i8; len as usize];
    if env.get_byte_array_region(&wave, 0, &mut bytes).is_err() {
        return;
    }
    let samples: Vec<f32> = bytes.iter().map(|&b| (b as u8 as f32 - 128.0) / 128.0).collect();
    ANALYZER.lock().unwrap().set_wave(&samples, dt_ms / 1000.0);
}

/// The Scope style's 36 waveform points (0..1, 0.5 is silence), written into `out`.
#[unsafe(no_mangle)]
pub extern "system" fn Java_spatch_SpatchUi_nativeScope(env: JNIEnv, _: JClass, out: JFloatArray) {
    let points = ANALYZER.lock().unwrap().scope;
    let _ = env.set_float_array_region(&out, 0, &points);
}

#[cfg_attr(feature = "preview", allow(dead_code))]
pub(crate) fn wave_into(samples: &[f32], dt_ms: f32) {
    ANALYZER.lock().unwrap().set_wave(samples, dt_ms / 1000.0);
}

/// Back to silence and the starting reference, when capture stops.
#[unsafe(no_mangle)]
pub extern "system" fn Java_spatch_Audio_nativeReset(_: JNIEnv, _: JClass) {
    *ANALYZER.lock().unwrap() = Analyzer::new();
}

/// The ring's bars on one side (`per_side`), mapped from the latest bands: plain (0), Lively (1) or decibels (2);
/// written into `out`.
#[unsafe(no_mangle)]
pub extern "system" fn Java_spatch_SpatchUi_nativeRing(env: JNIEnv, _: JClass, per_side: jint, response: jint, out: JFloatArray) {
    let analyzer = ANALYZER.lock().unwrap();
    let bands = match response { 1 => &analyzer.lively, 2 => &analyzer.decibels, _ => &analyzer.bands };
    let bars = bass_expanded(bands, per_side.max(0) as usize);
    drop(analyzer);
    let _ = env.set_float_array_region(&out, 0, &bars);
}

#[cfg(test)]
mod tests {
    use super::*;

    /// A bin of `magnitude` at `hz`, in a 1024-byte capture at 44.1 kHz.
    fn tone(hz: f32, magnitude: i8) -> Vec<i8> {
        let mut fft = vec![0i8; 1024];
        let k = (hz * 1024.0 / 44_100.0).round() as usize;
        fft[k * 2] = magnitude;
        fft
    }

    #[test]
    fn a_bass_hit_lifts_the_bass_bars_and_not_the_treble() {
        let mut a = Analyzer::new();
        for i in 0..30 {
            a.step(&Spectrum::from_bytes(&tone(60.0, 100), 44_100.0), 16.0, i * 16);
        }
        assert!(a.bands[3] > 0.6, "bass band {}", a.bands[3]);
        assert!(a.bands[44] < 0.01, "treble band {}", a.bands[44]);
        assert!(a.bass > 0.5 && a.kick >= 0.0);
    }

    #[test]
    fn silence_falls_back_to_zero() {
        let mut a = Analyzer::new();
        for i in 0..10 {
            a.step(&Spectrum::from_bytes(&tone(60.0, 100), 44_100.0), 16.0, i * 16);
        }
        for i in 10..80 {
            a.step(&Spectrum::from_bytes(&[0; 1024], 44_100.0), 16.0, i * 16);
        }
        assert!(a.bands.iter().all(|&b| b < 0.01));
    }

    #[test]
    fn lively_keeps_the_plain_shape_steady_and_punches_on_change() {
        let mut a = Analyzer::new();
        // A steady mix: strong bass, faint treble.
        let mut fft = tone(60.0, 100);
        let k = (8_000.0f32 * 1024.0 / 44_100.0).round() as usize;
        fft[k * 2] = 6;
        for i in 0..200 {
            a.step(&Spectrum::from_bytes(&fft, 44_100.0), 16.0, i * 16);
        }
        let treble = |b: &[f32; BANDS]| (36..BANDS).map(|i| b[i]).fold(0.0, f32::max);
        // The same shape as the plain bands, bass on top, with the top lifted a little.
        assert!(a.lively[3] > treble(&a.lively), "bass stays on top");
        assert!(treble(&a.lively) > treble(&a.bands), "the top gets some height");
        // Held steady, it holds still.
        let before = a.lively;
        a.step(&Spectrum::from_bytes(&fft, 44_100.0), 16.0, 200 * 16);
        assert!(before.iter().zip(&a.lively).all(|(x, y)| (x - y).abs() < 0.01), "steady input, steady bars");
        // A sudden treble rise punches above where the plain bands land.
        fft[k * 2] = 30;
        a.step(&Spectrum::from_bytes(&fft, 44_100.0), 16.0, 201 * 16);
        assert!(treble(&a.lively) > treble(&a.bands) + 0.1, "{} vs {}", treble(&a.lively), treble(&a.bands));
    }

    #[test]
    fn decibels_bring_quiet_bands_up_near_the_loud_ones() {
        let mut a = Analyzer::new();
        let mut fft = tone(60.0, 100);
        let k = (8_000.0f32 * 1024.0 / 44_100.0).round() as usize;
        fft[k * 2] = 6;
        for i in 0..60 {
            a.step(&Spectrum::from_bytes(&fft, 44_100.0), 16.0, i * 16);
        }
        let top = (36..BANDS).map(|i| a.decibels[i]).fold(0.0, f32::max);
        assert!(top > 0.4 && a.decibels[3] > top, "treble {top}, bass {}", a.decibels[3]);
    }

    #[test]
    fn the_scope_fills_its_band_at_any_volume() {
        let mut a = Analyzer::new();
        let quiet: Vec<f32> = (0..1024).map(|i| 0.02 * (2.0 * std::f32::consts::PI * i as f32 / 512.0).sin()).collect();
        // The peak it scales by falls over a couple of seconds, so give it three.
        for _ in 0..190 {
            a.set_wave(&quiet, 0.016);
        }
        let swing = a.scope.iter().fold(0.0f32, |m, v| m.max((v - 0.5).abs()));
        assert!(swing > 0.4, "a quiet wave still swings: {swing}");
        a.set_wave(&[0.0; 1024], 0.016);
        assert!(a.scope.iter().all(|v| (v - 0.5).abs() < 0.01), "silence is a circle");
    }

    #[test]
    fn a_longer_low_capture_splits_bass_notes_apart() {
        // 55 Hz and 82 Hz (A1 and E2) share bass bands at 1024 samples; at 4096 they light different ones.
        let rate = 44_100.0;
        let lit = |hz: f32, len: usize| -> Vec<usize> {
            let mut power = vec![0.0f32; len / 2];
            power[(hz * len as f32 / rate).round() as usize] = 1.0;
            let spectrum = if len == 1024 {
                Spectrum { power, len, low: None, rate_hz: rate }
            } else {
                Spectrum { power: vec![0.0; 512], len: 1024, low: Some((power, len)), rate_hz: rate }
            };
            (0..14).filter(|&i| spectrum.amplitude(40.0 * 400f32.powf(i as f32 / 48.0), 40.0 * 400f32.powf((i + 1) as f32 / 48.0)) > 0.5).collect()
        };
        let shared = |a: &[usize], b: &[usize]| a.iter().any(|x| b.contains(x));
        assert!(shared(&lit(55.0, 1024), &lit(82.0, 1024)), "1024 blurs them");
        assert!(!shared(&lit(55.0, 4096), &lit(82.0, 4096)), "4096 keeps them apart: {:?} {:?}", lit(55.0, 4096), lit(82.0, 4096));
    }

    #[test]
    fn a_bass_hit_is_read_before_the_long_capture_catches_up() {
        let rate = 48_000.0;
        // A bass note that began `ago` samples before the end of the capture.
        let read = |ago: usize| {
            let samples: Vec<f32> = (0..4096).map(|i| if i >= 4096 - ago { (std::f32::consts::TAU * 70.0 * i as f32 / rate).sin() } else { 0.0 }).collect();
            let low = crate::audio_tap::power_spectrum(&samples);
            let spectrum = Spectrum { power: crate::audio_tap::power_spectrum(&samples[3072..]), len: 1024, low: Some((low.clone(), 4096)), rate_hz: rate };
            let late = Spectrum { power: vec![0.0; 512], len: 1024, low: Some((low, 4096)), rate_hz: rate };
            (spectrum.amplitude(40.0, 160.0), late.amplitude(40.0, 160.0), spectrum.onset(&spectrum.low.as_ref().unwrap().0, 4096))
        };
        // 21 ms in, the long capture has barely seen it.
        let (shown, long_only, hit) = read(1024);
        assert!(hit && shown > long_only * 3.0, "{shown} against {long_only}");
        // A held note goes back to the long capture and its finer bands.
        assert!(!read(4096).2);
    }

    #[test]
    fn each_song_is_judged_against_itself() {
        // Same loudness and balance as the song so far: in between.
        assert_eq!(family_for([0.3; 3], [0.3; 3]), MID);
        // A breakdown, well under the song's own level, even in a loud song.
        assert_eq!(family_for([0.4; 3], [0.7; 3]), CALM);
        // A drop leaning on the low end.
        assert_eq!(family_for([0.45, 0.7, 0.3], [0.3; 3]), BASS);
        // A bright chorus: the top rises against the rest.
        assert_eq!(family_for([0.35, 0.3, 0.55], [0.3; 3]), BRIGHT);
        // A quiet song isn't stuck on calm: only quieter than itself counts.
        assert_eq!(family_for([0.08; 3], [0.08; 3]), MID);
    }

    /// Runs the picker over `seconds` of 60 fps audio with two kicks a second, and returns when the shape changed.
    /// `sound` gives the bars and loudness at a time in milliseconds.
    fn changes(seconds: i64, sound: impl Fn(i64) -> ([f32; BANDS], f32)) -> Vec<i64> {
        let mut p = ShapePicker::new();
        let mut last = None;
        let mut at = Vec::new();
        for f in 0..seconds * 60 {
            let t = f * 16;
            let beat = t % 500 < 100;
            let (mut bars, loud) = sound(t);
            // The beat itself: the low end jumps on every kick, and everything wavers a little.
            for (i, bar) in bars.iter_mut().enumerate() {
                if beat && i < 6 {
                    *bar += 0.25;
                }
                *bar += 0.04 * ((t as f32 / 90.0 + i as f32 * 2.3).sin());
            }
            let kick = if t % 500 < 40 { 0.9 } else { 0.0 };
            let shape = p.step(Some((&bars, loud, kick)), 1, t, 16.0, 16);
            if last.is_some_and(|l| l != shape) {
                at.push(t);
            }
            last = Some(shape);
        }
        at
    }

    #[test]
    fn shapes_hold_without_music() {
        let mut p = ShapePicker::new();
        let first = p.step(None, 7, 0, 16.0, 16);
        for t in 1..400 {
            assert_eq!(p.step(None, 7, t * 16, 16.0, 16), first, "no music, no change");
        }
        // A new song may pick another shape at once.
        let other = (0..50).map(|k| p.step(None, k, 7000, 16.0, 16)).any(|s| s != first);
        assert!(other, "songs differ");
    }

    #[test]
    fn shapes_change_where_the_music_does() {
        // A steady groove is one passage, however long it runs.
        assert_eq!(changes(40, |_| ([0.4; BANDS], 0.6)), Vec::<i64>::new());
        // A verse, a chorus at 15 s and the verse again at 30 s: one change at each, within a second and a half.
        let at = changes(45, |t| if (15_000..30_000).contains(&t) { ([0.55; BANDS], 0.75) } else { ([0.3; BANDS], 0.55) });
        assert_eq!(at.len(), 2, "{at:?}");
        assert!((15_000..16_500).contains(&at[0]) && (30_000..31_500).contains(&at[1]), "{at:?}");
        // The same loudness with the weight moving from the low end to the top counts too.
        let tilt = |from: f32, to: f32| std::array::from_fn(|i| from + (to - from) * i as f32 / (BANDS - 1) as f32);
        let at = changes(30, |t| (if t < 15_000 { tilt(0.6, 0.2) } else { tilt(0.2, 0.6) }, 0.6));
        assert_eq!(at.len(), 1, "{at:?}");
        assert!((15_000..16_500).contains(&at[0]), "{at:?}");
        // A guitar coming in over the same beat: only part of the midrange rises, and the loudness barely moves.
        let at = changes(60, |t| {
            let mut bars = [0.35; BANDS];
            if t >= 40_000 {
                bars[18..30].fill(0.55);
            }
            (bars, if t >= 40_000 { 0.63 } else { 0.6 })
        });
        assert_eq!(at.len(), 1, "{at:?}");
        assert!((40_000..41_800).contains(&at[0]), "{at:?}");
    }

    #[test]
    fn bass_expanded_keeps_narrow_peaks_and_gives_bass_more_bars() {
        let mut levels = [0.0; BANDS];
        levels[40] = 0.9;
        let bars = bass_expanded(&levels, 36);
        assert_eq!(bars.len(), 36);
        assert!(bars.iter().any(|&b| b > 0.85), "the peak survived");
        // 46% of the bars read the first 30% of the bands.
        let mut bass = [0.0; BANDS];
        bass[..14].fill(1.0);
        let lit = bass_expanded(&bass, 36).iter().filter(|&&b| b > 0.5).count();
        assert!((15..=17).contains(&lit), "{lit} bars for the bass");
        assert!(bass_expanded(&[], 36).is_empty());
    }
}

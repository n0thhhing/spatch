//! A play log kept on the phone in the account cache, and what it adds up to: minutes this week, the run of days
//! with music, and the most played songs and artists of the last four weeks.

use super::*;

const PLAYS: &str = "plays";
/// Fields per play: when it started (ms since the epoch), ms listened, uri, title, artist, image.
const FIELDS: usize = 6;
/// About a year of steady listening; the oldest plays go first.
const MOST: usize = 4000;
const DAY: i64 = 86_400_000;
/// Spotify counts a stream after 30 seconds; so does the log.
const COUNTS_AFTER: i64 = 30_000;

/// The song being timed: what it is, when it started, how long it has actually played, and since when it has been
/// playing uninterrupted (None while paused).
struct Heard {
    uri: String,
    title: String,
    artist: String,
    image: String,
    started: i64,
    heard: i64,
    saved: i64,
    since: Option<i64>,
}

static HEARD: std::sync::Mutex<Option<Heard>> = std::sync::Mutex::new(None);
static LOGGING: std::sync::atomic::AtomicBool = std::sync::atomic::AtomicBool::new(true);

impl Heard {
    fn play(&self) -> [String; FIELDS] {
        [self.started.to_string(), self.heard.to_string(), self.uri.clone(), self.title.clone(), self.artist.clone(), self.image.clone()]
    }
}

/// Advances the timing by one player state at `wall` (ms since the epoch). Returns the play to write when a song that
/// has counted pauses, stops or gives way to another; writing it again later just updates its time heard.
fn step(heard: &mut Option<Heard>, uri: &str, title: &str, artist: &str, image: &str, playing: bool, wall: i64) -> Option<[String; FIELDS]> {
    if let Some(song) = heard.as_mut() {
        if let Some(since) = song.since.take() {
            // A gap longer than a few hours is the phone asleep, not listening.
            song.heard += (wall - since).clamp(0, 3 * 3_600_000);
        }
    }
    let mut out = None;
    if heard.as_ref().map_or(true, |song| song.uri != uri) {
        if let Some(song) = heard.take().filter(|song| song.heard >= COUNTS_AFTER && song.heard != song.saved) {
            out = Some(song.play());
        }
        if !uri.is_empty() {
            *heard = Some(Heard { uri: uri.into(), title: String::new(), artist: String::new(), image: String::new(), started: wall, heard: 0, saved: 0, since: None });
        }
    } else if let Some(song) = heard.as_mut().filter(|song| !playing && song.heard >= COUNTS_AFTER && song.heard != song.saved) {
        song.saved = song.heard;
        out = Some(song.play());
    }
    if let Some(song) = heard.as_mut() {
        (song.title, song.artist, song.image) = (title.into(), artist.into(), image.into());
        if playing {
            song.since = Some(wall);
        }
    }
    out
}

/// Times the song in this player state, and logs it once it has counted. Called with every new player state.
pub(super) fn observe(now: &crate::spotify::player::NowPlaying) {
    let wall = std::time::SystemTime::now().duration_since(std::time::UNIX_EPOCH).map_or(0, |d| d.as_millis() as i64);
    let play = step(&mut HEARD.lock().unwrap(), &now.uri, &now.title, &now.artist, &now.image, now.playing && !now.buffering, wall);
    if let Some(play) = play.filter(|_| LOGGING.load(std::sync::atomic::Ordering::Relaxed)) {
        crate::cache::update(PLAYS, |log| crate::packed::encode(&append(parse(log), play)));
    }
}

/// Forgets the song being timed, when the account changes.
pub(super) fn forget() {
    *HEARD.lock().unwrap() = None;
}

/// Turns the play log on or off (Settings → Keep a play log).
#[unsafe(no_mangle)]
pub extern "system" fn Java_spatch_SpatchUi_nativePlayLog(_: JNIEnv, _: JClass, on: jboolean) {
    LOGGING.store(on != 0, std::sync::atomic::Ordering::Relaxed);
}

fn parse(bytes: Option<Vec<u8>>) -> Vec<String> {
    bytes.and_then(|bytes| crate::packed::decode(&bytes)).filter(|f| f.len() % FIELDS == 0).unwrap_or_default()
}

/// Adds a play, or updates the time heard if it is the same play (same song, same start) as the last one logged.
fn append(mut log: Vec<String>, play: [String; FIELDS]) -> Vec<String> {
    let n = log.len();
    if n >= FIELDS && log[n - FIELDS] == play[0] && log[n - FIELDS + 2] == play[2] {
        log.splice(n - FIELDS.., play);
        return log;
    }
    log.extend(play);
    let extra = (log.len() / FIELDS).saturating_sub(MOST);
    log.drain(..extra * FIELDS);
    log
}

/// The run of local days with a play, ending today (or yesterday, so a streak survives until tonight).
fn streak(days: &std::collections::BTreeSet<i64>, today: i64) -> i64 {
    let mut day = if days.contains(&today) { today } else { today - 1 };
    let mut run = 0;
    while days.contains(&day) {
        run += 1;
        day -= 1;
    }
    run
}

/// Minutes and plays in the last 7 days, the streak, all plays, then the top songs (count, then uri, title, artist,
/// image, plays each), the top artists (count, then name, plays each) and the minutes heard in each local hour of the
/// day (24 values), all over the last 28 days. `offset` is the phone's time zone offset in ms, so days break at local
/// midnight.
fn summary(log: &[String], now: i64, offset: i64, top: usize) -> Vec<String> {
    use std::collections::HashMap;
    let plays: Vec<&[String; FIELDS]> = log.as_chunks::<FIELDS>().0.iter().collect();
    let (mut minutes, mut week) = (0i64, 0usize);
    let mut days = std::collections::BTreeSet::new();
    let mut songs: HashMap<&str, (usize, i64, &[String; FIELDS])> = HashMap::new();
    let mut artists: HashMap<&str, (usize, i64)> = HashMap::new();
    let mut hours = [0i64; 24];
    for play in &plays {
        let (Ok(at), Ok(listened)) = (play[0].parse::<i64>(), play[1].parse::<i64>()) else { continue };
        days.insert((at + offset).div_euclid(DAY));
        if now - at <= 7 * DAY {
            minutes += listened;
            week += 1;
        }
        if now - at <= 28 * DAY {
            hours[((at + offset).rem_euclid(DAY) / 3_600_000) as usize] += listened;
            let song = songs.entry(play[2].as_str()).or_insert((0, at, play));
            song.0 += 1;
            if at >= song.1 { song.1 = at; song.2 = play; }
            for name in play[4].split(", ").filter(|n| !n.is_empty()) {
                let artist = artists.entry(name).or_insert((0, at));
                artist.0 += 1;
                artist.1 = artist.1.max(at);
            }
        }
    }
    // Most plays first; a tie goes to the one played most recently.
    let mut songs: Vec<_> = songs.into_values().collect();
    songs.sort_by(|a, b| b.0.cmp(&a.0).then(b.1.cmp(&a.1)));
    let mut artists: Vec<_> = artists.into_iter().collect();
    artists.sort_by(|a, b| b.1.0.cmp(&a.1.0).then(b.1.1.cmp(&a.1.1)));
    songs.truncate(top);
    artists.truncate(top);
    let today = (now + offset).div_euclid(DAY);
    let mut out = vec![(minutes / 60_000).to_string(), week.to_string(), streak(&days, today).to_string(), plays.len().to_string()];
    out.push(songs.len().to_string());
    for (count, _, play) in &songs {
        out.extend([play[2].clone(), play[3].clone(), play[4].clone(), play[5].clone(), count.to_string()]);
    }
    out.push(artists.len().to_string());
    for (name, (count, _)) in &artists {
        out.extend([name.to_string(), count.to_string()]);
    }
    out.extend(hours.iter().map(|ms| (ms / 60_000).to_string()));
    out
}

/// Songs played within an hour either side of this local time of day over the last 28 days, most played first, as
/// uri, title, artist, image and plays each.
fn around_now(log: &[String], now: i64, offset: i64, top: usize) -> Vec<String> {
    use std::collections::HashMap;
    let hour = |at: i64| (at + offset).rem_euclid(DAY) / 3_600_000;
    let this = hour(now);
    let mut songs: HashMap<&str, (usize, i64, &[String; FIELDS])> = HashMap::new();
    for play in log.as_chunks::<FIELDS>().0 {
        let Ok(at) = play[0].parse::<i64>() else { continue };
        // Hours wrap at midnight, so 11 PM sits next to midnight.
        let apart = (hour(at) - this).rem_euclid(24);
        if now - at > 28 * DAY || (apart > 1 && apart < 23) {
            continue;
        }
        let song = songs.entry(play[2].as_str()).or_insert((0, at, play));
        song.0 += 1;
        if at >= song.1 { song.1 = at; song.2 = play; }
    }
    let mut songs: Vec<_> = songs.into_values().collect();
    songs.sort_by(|a, b| b.0.cmp(&a.0).then(b.1.cmp(&a.1)));
    songs.iter().take(top).flat_map(|(count, _, p)| [p[2].clone(), p[3].clone(), p[4].clone(), p[5].clone(), count.to_string()]).collect()
}

/// Songs you tend to play around this time of day, laid out as `around_now` describes.
#[unsafe(no_mangle)]
pub extern "system" fn Java_spatch_SpatchUi_nativeAroundNow(env: JNIEnv, _: JClass, now: jlong, offset: jlong) -> jbyteArray {
    packed_strings(&env, &around_now(&parse(crate::cache::get(PLAYS)), now, offset, 12))
}

/// Logs one play once it has been listened to long enough to count, and again with its final time heard.
#[unsafe(no_mangle)]
pub extern "system" fn Java_spatch_SpatchUi_nativeRecordPlay(
    mut env: JNIEnv, _: JClass, uri: JString, title: JString, artist: JString, image: JString, at: jlong, listened: jlong,
) {
    let uri = read(&mut env, &uri).unwrap_or_default();
    if uri.is_empty() || listened <= 0 {
        return;
    }
    let play = [at.to_string(), listened.to_string(), uri, read(&mut env, &title).unwrap_or_default(),
        read(&mut env, &artist).unwrap_or_default(), read(&mut env, &image).unwrap_or_default()];
    crate::cache::update(PLAYS, |log| crate::packed::encode(&append(parse(log), play)));
}

/// Forgets every play this account has logged on the phone.
#[unsafe(no_mangle)]
pub extern "system" fn Java_spatch_SpatchUi_nativeClearPlays(_: JNIEnv, _: JClass) {
    crate::cache::put(PLAYS, &crate::packed::encode(&[]));
}

/// The listening summary for the stats page, laid out as `summary` describes.
#[unsafe(no_mangle)]
pub extern "system" fn Java_spatch_SpatchUi_nativePlayStats(env: JNIEnv, _: JClass, now: jlong, offset: jlong) -> jbyteArray {
    packed_strings(&env, &summary(&parse(crate::cache::get(PLAYS)), now, offset, 5))
}

#[cfg(test)]
mod tests {
    use super::*;

    fn play(at: i64, minutes: i64, uri: &str, artist: &str) -> [String; FIELDS] {
        [at.to_string(), (minutes * 60_000).to_string(), uri.into(), format!("Song {uri}"), artist.into(), String::new()]
    }

    #[test]
    fn counts_the_week_the_streak_and_the_favourites() {
        let now = 100 * DAY + 12 * 3_600_000;
        let mut log = Vec::new();
        for (days_ago, uri, artist) in [(0, "a", "X"), (0, "b", "Y, X"), (1, "a", "X"), (2, "a", "X"), (4, "c", "Z"), (40, "d", "W")] {
            log = append(log, play(now - days_ago * DAY, 3, uri, artist));
        }
        let out = summary(&log, now, 0, 5);
        assert_eq!(&out[..4], ["15", "5", "3", "6"], "minutes and plays this week, a three-day streak, all plays");
        assert_eq!(out[4], "3", "the 40-day-old play is outside the four weeks");
        assert_eq!(&out[5..10], ["a", "Song a", "X", "", "3"]);
        let artists = 5 + 3 * 5;
        assert_eq!(&out[artists..artists + 3], ["3", "X", "4"], "each credited artist counts, X leads");
        let hours = &out[out.len() - 24..];
        assert_eq!(hours[12], "15", "every play in the four weeks started at noon");
        assert_eq!(hours.iter().filter(|h| *h != "0").count(), 1);
    }

    #[test]
    fn a_streak_survives_until_the_day_ends_and_the_log_is_bounded() {
        let now = 50 * DAY;
        let log = append(append(Vec::new(), play(now - DAY, 1, "a", "X")), play(now - 2 * DAY, 1, "a", "X"));
        assert_eq!(summary(&log, now, 0, 5)[2], "2");
        assert_eq!(summary(&log, now + DAY, 0, 5)[2], "0");
        let mut log = Vec::new();
        for i in 0..MOST + 3 {
            log = append(log, play(i as i64, 1, &i.to_string(), "X"));
        }
        assert_eq!(log.len(), MOST * FIELDS);
        assert_eq!(log[2], "3", "the oldest plays were dropped");
    }

    #[test]
    fn around_now_keeps_the_neighbouring_hours_across_midnight() {
        let now = 30 * DAY + 23 * 3_600_000 + 1_800_000; // 11:30 PM
        let mut log = Vec::new();
        for (at, uri) in [(now - DAY, "late"), (now - 2 * DAY + 3_600_000, "midnight"), (now - DAY - 6 * 3_600_000, "evening"), (now - 40 * DAY, "old")] {
            log = append(log, play(at, 3, uri, "X"));
        }
        let out = around_now(&log, now, 0, 12);
        let uris: Vec<&str> = out.as_chunks::<5>().0.iter().map(|s| s[0].as_str()).collect();
        assert_eq!(uris, ["late", "midnight"]);
    }

    #[test]
    fn a_song_counts_after_thirty_seconds_of_actual_play() {
        let mut heard = None;
        assert!(step(&mut heard, "a", "A", "X", "", true, 0).is_none());
        // Paused at 20 s: not a play yet.
        assert!(step(&mut heard, "a", "A", "X", "", false, 20_000).is_none());
        // A long pause doesn't count; ten more seconds of play make thirty.
        assert!(step(&mut heard, "a", "A", "X", "", true, 600_000).is_none());
        let paused = step(&mut heard, "a", "A", "X", "", false, 610_000).expect("thirty seconds heard");
        assert_eq!(&paused[..3], ["0", "30000", "a"]);
        // Repeated paused states write nothing new.
        assert!(step(&mut heard, "a", "A", "X", "", false, 615_000).is_none());
        // Playing on and then changing song writes the full time.
        step(&mut heard, "a", "A", "X", "", true, 620_000);
        let done = step(&mut heard, "b", "B", "Y", "", true, 650_000).expect("the first song ends");
        assert_eq!(&done[..3], ["0", "60000", "a"]);
        // A skipped song never counts.
        assert!(step(&mut heard, "c", "C", "Z", "", true, 655_000).is_none());
        assert!(step(&mut heard, "d", "D", "Z", "", true, 660_000).is_none());
    }

    #[test]
    fn saving_the_same_play_again_updates_its_time() {
        let log = append(append(Vec::new(), play(5, 1, "a", "X")), play(5, 4, "a", "X"));
        assert_eq!(log.len(), FIELDS);
        assert_eq!(log[1], "240000");
        assert_eq!(append(log, play(9, 1, "a", "X")).len(), 2 * FIELDS, "a replay is a new play");
    }
}

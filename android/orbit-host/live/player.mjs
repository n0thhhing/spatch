import {beginAuthorization, consumeAuthorization, SpotifySession} from './auth.mjs';

const status = document.getElementById('status');
const signIn = document.getElementById('sign-in');
const connect = document.getElementById('connect');
const play = document.getElementById('play');
const toggle = document.getElementById('toggle');
const nowPlaying = document.getElementById('now-playing');
const position = document.getElementById('position');
let session;
let player;
let deviceId;
let timer;
let sdk;

function setStatus(message) {
    status.textContent = message;
}

async function widevineAvailable() {
    if (!navigator.requestMediaKeySystemAccess) return false;
    try {
        await navigator.requestMediaKeySystemAccess('com.widevine.alpha', [{
            initDataTypes: ['cenc'],
            audioCapabilities: [{contentType: 'audio/mp4; codecs="mp4a.40.2"'}],
        }]);
        return true;
    } catch {
        return false;
    }
}

function sdkReady() {
    if (!sdk) {
        sdk = new Promise((resolve, reject) => {
            window.onSpotifyWebPlaybackSDKReady = () => resolve(window.Spotify);
            const script = document.createElement('script');
            script.src = 'https://sdk.scdn.co/spotify-player.js';
            script.onerror = () => reject(new Error('The Spotify Web Playback SDK could not load.'));
            document.head.append(script);
        });
    }
    return sdk;
}

function renderPlayback(state) {
    const track = state?.track_window?.current_track;
    nowPlaying.hidden = !track;
    position.hidden = !track;
    toggle.disabled = !deviceId || !track;
    if (!track) return;
    const seconds = Math.floor(state.position / 1000);
    nowPlaying.textContent = `${track.name} · ${track.artists.map(artist => artist.name).join(', ')}`;
    position.textContent = `${state.paused ? 'Paused' : 'Playing'} · ${Math.floor(seconds / 60)}:${String(seconds % 60).padStart(2, '0')}`;
}

function resetPlayer() {
    clearInterval(timer);
    deviceId = undefined;
    play.disabled = true;
    player?.disconnect();
    player = undefined;
    renderPlayback(null);
}

async function connectPlayer() {
    connect.disabled = true;
    setStatus('Connecting to Spotify…');
    try {
        const Spotify = await sdkReady();
        const next = new Spotify.Player({
            name: 'Orbit Playback (emulator)',
            getOAuthToken: callback => {
                session.token().then(callback).catch(error => setStatus(error.message));
            },
        });
        player = next;
        next.addListener('ready', ({device_id}) => {
            deviceId = device_id;
            play.disabled = false;
            setStatus('Playback is ready on this browser.');
            clearInterval(timer);
            timer = setInterval(() => {
                next.getCurrentState().then(renderPlayback).catch(() => setStatus('Could not read playback state.'));
            }, 1000);
        });
        next.addListener('not_ready', () => {
            clearInterval(timer);
            deviceId = undefined;
            play.disabled = true;
            renderPlayback(null);
            setStatus('This browser’s Spotify device is offline.');
        });
        next.addListener('player_state_changed', renderPlayback);
        next.addListener('autoplay_failed', () => setStatus('Tap Play on this device to allow audio.'));
        const errors = {
            initialization_error: 'Spotify could not initialize protected playback in this browser.',
            authentication_error: 'Spotify rejected the player’s authorization. Sign in again.',
            account_error: 'Spotify requires Premium for Web Playback.',
            playback_error: 'Spotify could not play this track.',
        };
        for (const [event, message] of Object.entries(errors)) {
            next.addListener(event, () => setStatus(message));
        }
        if (!(await next.connect())) throw new Error('Spotify could not connect this browser.');
    } catch (error) {
        resetPlayer();
        connect.disabled = false;
        setStatus(error.message);
    }
}

function trackUri(input) {
    const direct = /^spotify:track:([A-Za-z0-9]{22})$/.exec(input);
    if (direct) return direct[0];
    if (URL.canParse(input)) {
        const url = new URL(input);
        const link = url.origin === 'https://open.spotify.com' && /^\/track\/([A-Za-z0-9]{22})\/?$/.exec(url.pathname);
        if (link) return `spotify:track:${link[1]}`;
    }
    throw new Error('Enter a Spotify link or URI for a track.');
}

connect.addEventListener('click', connectPlayer);
document.getElementById('sign-out').addEventListener('click', () => {
    resetPlayer();
    location.replace('/');
});
window.addEventListener('pagehide', resetPlayer);

document.getElementById('play-track').addEventListener('submit', async event => {
    event.preventDefault();
    if (!deviceId) return;
    const target = deviceId;
    play.disabled = true;
    try {
        const uri = trackUri(document.getElementById('track').value.trim());
        await player.activateElement();
        if (target !== deviceId) throw new Error('The browser’s Spotify device went offline.');
        await session.api(`/me/player/play?${new URLSearchParams({device_id: target})}`, {
            method: 'PUT', headers: {'Content-Type': 'application/json'}, body: JSON.stringify({uris: [uri]}),
        });
        setStatus('Playback requested on this browser.');
    } catch (error) {
        setStatus(error.message);
    } finally {
        play.disabled = !deviceId;
    }
});

toggle.addEventListener('click', async () => {
    try {
        await player.activateElement();
        await player.togglePlay();
    } catch (error) {
        setStatus(error.message);
    }
});

async function main() {
    const callback = location.pathname === '/callback';
    const params = new URLSearchParams(location.search);
    if (callback) history.replaceState(null, '', '/');
    const response = await fetch('/config.json');
    if (!response.ok) throw new Error('Could not load the Orbit player configuration.');
    const config = await response.json();
    const widevine = widevineAvailable();
    signIn.disabled = !config.clientId;
    signIn.addEventListener('click', async () => {
        signIn.disabled = true;
        try {
            location.assign(await beginAuthorization(config, sessionStorage));
        } catch (error) {
            setStatus(error.message);
            signIn.disabled = false;
        }
    });
    if (!config.clientId) {
        setStatus(await widevine
            ? 'Protected playback is available. Set ORBIT_SPOTIFY_CLIENT_ID on the Orbit server to sign in.'
            : 'Set ORBIT_SPOTIFY_CLIENT_ID to sign in. Playback also requires a browser with Widevine support.');
        return;
    }
    if (!callback) {
        setStatus(await widevine
            ? 'Sign in with your Spotify account to connect this browser.'
            : 'You can sign in here. Playback requires a browser with Widevine support.');
        return;
    }
    setStatus('Verifying the Spotify authorization…');
    session = new SpotifySession(config.clientId);
    await session.exchange(consumeAuthorization(config, params, sessionStorage));
    const profile = await (await session.api('/me')).json();
    document.getElementById('account').textContent = `Signed in as ${profile.display_name || profile.id || 'Spotify user'}.`;
    signIn.hidden = true;
    document.getElementById('playback').hidden = false;
    setStatus(await widevine ? 'Connect this browser to enable playback.' : 'Signed in. This browser did not report Widevine support.');
}

main().catch(error => setStatus(error.message));

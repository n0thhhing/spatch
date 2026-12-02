const TRANSACTION = 'orbit-spotify-pkce';
const SCOPES = ['streaming', 'user-read-email', 'user-read-private', 'user-modify-playback-state'];

function base64Url(bytes) {
    return btoa(String.fromCharCode(...bytes)).replaceAll('+', '-').replaceAll('/', '_').replace(/=+$/, '');
}

function randomToken() {
    return base64Url(crypto.getRandomValues(new Uint8Array(32)));
}

export async function beginAuthorization(config, storage) {
    const verifier = randomToken();
    const state = randomToken();
    const digest = await crypto.subtle.digest('SHA-256', new TextEncoder().encode(verifier));
    const url = new URL('https://accounts.spotify.com/authorize');
    url.search = new URLSearchParams({
        response_type: 'code',
        client_id: config.clientId,
        redirect_uri: config.redirectUri,
        scope: SCOPES.join(' '),
        code_challenge_method: 'S256',
        code_challenge: base64Url(new Uint8Array(digest)),
        state,
    });
    storage.setItem(TRANSACTION, JSON.stringify({verifier, state, clientId: config.clientId, redirectUri: config.redirectUri}));
    return url;
}

export function consumeAuthorization(config, params, storage) {
    const saved = storage.getItem(TRANSACTION);
    storage.removeItem(TRANSACTION);
    const pending = saved && JSON.parse(saved);
    if (!pending?.verifier || !pending.state || params.getAll('state').length !== 1 || pending.state !== params.get('state')
        || pending.clientId !== config.clientId || pending.redirectUri !== config.redirectUri) {
        throw new Error('The sign-in response did not match this tab. Start sign-in again.');
    }
    if (params.has('error')) throw new Error('Spotify did not grant access.');
    const code = params.get('code');
    if (!code || params.getAll('code').length !== 1) throw new Error('Spotify returned no authorization code.');
    return {grant_type: 'authorization_code', code, redirect_uri: config.redirectUri, code_verifier: pending.verifier};
}

export class SpotifySession {
    #token;
    #refresh;
    #expires;
    #refreshing;

    constructor(clientId) {
        this.clientId = clientId;
    }

    async exchange(fields) {
        const response = await fetch('https://accounts.spotify.com/api/token', {
            method: 'POST',
            body: new URLSearchParams({...fields, client_id: this.clientId}),
        });
        if (!response.ok) throw new Error(`Spotify token exchange failed (${response.status}).`);
        const reply = await response.json();
        if (!reply.access_token || !(reply.expires_in > 0)) throw new Error('Spotify returned an incomplete token.');
        this.#token = reply.access_token;
        this.#refresh = reply.refresh_token || this.#refresh;
        this.#expires = Date.now() + reply.expires_in * 1000;
    }

    async token() {
        if (this.#token && Date.now() < this.#expires - 30_000) return this.#token;
        if (!this.#refresh) throw new Error('The Spotify session expired. Sign in again.');
        if (!this.#refreshing) {
            this.#refreshing = this.exchange({grant_type: 'refresh_token', refresh_token: this.#refresh})
                .finally(() => { this.#refreshing = undefined; });
        }
        await this.#refreshing;
        return this.#token;
    }

    async api(path, options = {}) {
        const response = await fetch(`https://api.spotify.com/v1${path}`, {
            ...options,
            headers: {...options.headers, Authorization: `Bearer ${await this.token()}`},
        });
        if (!response.ok) throw new Error(`Spotify API request failed (${response.status}).`);
        return response;
    }
}

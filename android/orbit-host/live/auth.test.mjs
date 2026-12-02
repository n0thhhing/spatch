import assert from 'node:assert/strict';
import test from 'node:test';
import {beginAuthorization, consumeAuthorization, SpotifySession} from './auth.mjs';

const config = {
    clientId: '00000000000000000000000000000000',
    redirectUri: 'http://127.0.0.1:43877/callback',
};

function temporaryStorage() {
    const values = new Map();
    return {setItem: values.set.bind(values), getItem: values.get.bind(values), removeItem: values.delete.bind(values)};
}

test('matches a one-time OAuth response to its PKCE transaction', async () => {
    const storage = temporaryStorage();
    const authorization = await beginAuthorization(config, storage);
    const request = authorization.searchParams;
    assert.equal(authorization.origin, 'https://accounts.spotify.com');
    assert.equal(request.get('response_type'), 'code');
    assert.equal(request.get('client_id'), config.clientId);
    assert.equal(request.get('redirect_uri'), config.redirectUri);
    assert.equal(request.get('code_challenge_method'), 'S256');
    assert.match(request.get('scope'), /\bstreaming\b/);
    const reply = new URLSearchParams({code: 'fixture-code', state: request.get('state')});
    const fields = consumeAuthorization(config, reply, storage);
    assert.equal(fields.code, 'fixture-code');
    const challenge = Buffer.from(await crypto.subtle.digest('SHA-256', new TextEncoder().encode(fields.code_verifier)));
    assert.equal(request.get('code_challenge'), challenge.toString('base64url'));
    assert.throws(() => consumeAuthorization(config, reply, storage), /did not match/);
});

test('rejects a state mismatch and duplicate callback parameters', async () => {
    const storage = temporaryStorage();
    const first = await beginAuthorization(config, storage);
    assert.throws(() => consumeAuthorization(config, new URLSearchParams('code=c&state=wrong'), storage), /did not match/);
    const second = await beginAuthorization(config, storage);
    assert.notEqual(first.searchParams.get('state'), second.searchParams.get('state'));
    const duplicate = new URLSearchParams({code: 'c', state: second.searchParams.get('state')});
    duplicate.append('state', second.searchParams.get('state'));
    assert.throws(() => consumeAuthorization(config, duplicate, storage), /did not match/);
});

test('refreshes once for concurrent token consumers', async t => {
    const requests = [];
    t.mock.method(globalThis, 'fetch', async (url, options) => {
        requests.push([url, options.body]);
        const reply = requests.length === 1
            ? {access_token: 'old-token', refresh_token: 'fixture-refresh', expires_in: 1}
            : {access_token: 'fresh-token', expires_in: 3600};
        return Response.json(reply);
    });
    const session = new SpotifySession(config.clientId);
    await session.exchange({grant_type: 'authorization_code', code: 'fixture-code'});
    assert.deepEqual(await Promise.all([session.token(), session.token()]), ['fresh-token', 'fresh-token']);
    assert.equal(requests.length, 2);
    assert.equal(requests[1][0], 'https://accounts.spotify.com/api/token');
    assert.equal(requests[1][1].get('grant_type'), 'refresh_token');
    assert.equal(requests[1][1].get('refresh_token'), 'fixture-refresh');
    assert.equal(requests[1][1].get('client_id'), config.clientId);
});

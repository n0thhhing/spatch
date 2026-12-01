# Web-player auth for extended metadata

Status: direct call implemented (replaces the webgate bearer swap), unverified on device
Scope: song details only. Playback is untouched and already working.

## Symptom

Every metadata batch is refused:

    I Spatch : Observe metadata: resolved 0 / 16 tracks, statuses: {0: 32}
    I Spatch : Song details from extended metadata (US, free): 0 of 16; refused by status: [(502, 16)]
    I Spatch : Observe metadata: resolved 0 / 50 tracks, statuses: {0: 100}
    I Spatch : Song details from extended metadata (US, free): 0 of 100; refused by status: [(502, 100)]

Rows, artwork and the now-playing bar stay blank. The account is `country_code=US`,
`catalogue=free`, `type=free`.

## What the app actually does

`SpotifyWeb.extendedMetadata` is a Retrofit method annotated `@p.ngr0("extended-metadata/v0/extended-metadata")`,
served by `RetrofitMaker.createWebgateService`. The webgate client stamps `Authorization` and
`client-token` through its auth interceptor, `Lp/w7m1;->a(Lp/hy01;)`, which delegates to the suspend
helper `Lp/w7m1;->b(Lp/hy01;Lp/a631;Ljava/lang/String;Lp/fh31;)`.

Both interceptors short-circuit on a `No-Webgate-Authentication` request header. `SpotifyWeb` does not
set it, so the app's own Android token is attached and the service answers 502.

## Evidence

One body, one track, six header permutations. Only the bearer varies.

| # | Bearer | `app-platform` | UA | `product`/`platform` | `client-token` | Result |
| --- | --- | --- | --- | --- | --- | --- |
| A | web-player | WebPlayer | browser | none | yes | 200, 1395 B |
| B | web-player | WebPlayer | browser | 9/39 | yes | 200, 1395 B |
| C | web-player | Android | app | none | yes | 200, 1395 B |
| D | web-player | Android | app | 9/39 | yes | 200, 1395 B |
| E | web-player | Android | app | 9/39 | no | 200, 1395 B |
| F | web-player | WebPlayer | browser | 9/39 | yes | 500, `Error serializing response payload` |

A–E are byte-identical. F only proves the response is protobuf and will not be JSON-negotiated.

## Conclusion

The bearer is the sole axis. Platform, user agent, query parameters and `client-token` are all
irrelevant to this endpoint. An app token 502s; a web-player token 200s.

This rules out a request-shape bug and rules in client identity, and it means the fix is a header
swap on one path rather than a new transport, body builder or response decoder.

## Design

`CoreBridge.extendedMetadata` no longer goes through Spotify's webgate. `PublicTrackMetadata.extendedMetadata`
POSTs the core's `BatchedEntityRequest` bytes to
`https://spclient.wg.spotify.com/extended-metadata/v0/extended-metadata` itself, with:

- `Authorization: Bearer <anonymous embed token>`, the same session the public song lookup uses;
- `client-token: <web-player client-token>`, minted once from `clienttoken.spotify.com/v1/clienttoken` with the
  Web Player's client id (`js_sdk_data`) and kept for the granted lifetime (about two weeks);
- `Content-Type` and `Accept` of `application/x-protobuf`, redirects disabled.

The `client-token` is required on this direct route: without it the service answers 401 (checked from a Mac on
2026-11-30 with `engine/probe.py`; with it, TRACK_V4 returns 200). The earlier conclusion that `client-token` is
irrelevant held only because Spotify's webgate attached the app's own.

This removed the smali edit on Spotify's bearer interceptor (`w7m1.b`), `WebAuth.java`, the reflective URL
matching, the `google.protobuf.Empty` carrier and every alias that existed only for them.

## Why the embed token rather than `sp_dc`

`sp_dc` plus a TOTP HMAC works, but needs a per-user cookie and a bundle constant tied to `totpVer=61`
that dies on rotation. The embed endpoint needs no credential, returns its own expiry, and is already
proven reachable from this app. It also removes the need for any user-facing configuration.

## Degradation

| Failure | Effect |
| --- | --- |
| Embed or client-token endpoint down | The call fails; the core reports it and `PublicTrackMetadata`'s lookup still fills rows |
| Token expired mid-batch | One 401, the token is refreshed and the request sent once more |
| Anonymous token, private or unreleased track | Possible blank row; not yet measured |

## Scope

Metadata only. Playback is unchanged and was never broken: the baseline shows audio focus,
`MediaPlayerWrapper` updates, the echo-reference patch and `save_track.uri` while the metadata calls
were failing. Playback is driven by the track URI, not by titles.

Server-side free-tier limits (shuffle, ads, skip budget) are also unaffected, since they are enforced
against the account rather than the client.

## Verification

    adb logcat -s Spatch:I SpatchBridge:W

Expect the Rust side's `Song details from extended metadata` line to report no refusals. A failure carries the
host and status (`spclient.wg.spotify.com HTTP 401`, `clienttoken.spotify.com HTTP 400`), which says which
token to look at.

## Open questions

- Whether the anonymous session returns data for every track or only public ones.
- Whether the embed endpoint's response shape is stable enough to rely on.

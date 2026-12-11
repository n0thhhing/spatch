package spatch.orbit;

import com.spotify.concurrency.asyncimpl.NativeTimerManagerThreadImpl;
import com.spotify.esperanto.esperanto.Transport;
import io.reactivex.rxjava3.disposables.Disposable;
import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;

// Minimal protobuf codec and Esperanto client for Orbit's built-in Login5 service
// (spotify.authentication.login5.impl.proto.Login5): email code, password, and Spotify's web sign-in.
final class HostLogin5 {
    static final String SERVICE = "spotify.authentication.login5.impl.proto.Login5";
    // AuthenticateRequest.interaction_callback_uri as Spotify sets it (EsAuthenticateRequest.q()); login5 rejects
    // requests without it (badRequest), and web sign-in redirects here when the user finishes.
    static final String CALLBACK_URI = "https://auth-callback.spotify.com/r/android/music/login";

    enum Kind {
        SUCCESS,
        FAILURE,
        CODE_REQUIRED,
        SIGNUP_REQUIRED,
        INTERACTION_REQUIRED,
        AUTHN_PLATFORM_REQUIRED,
        UNKNOWN
    }

    static final class Result {
        final Kind kind;
        final String username;
        final String accessToken;
        final byte[] authBlob;
        /** The challenge context a code or web sign-in proceeds with. */
        final byte[] context;
        final int codeLength;
        final String codeEmail;
        final String interactionUrl;
        final int failureCode;
        final String message;

        Result(Kind kind, String username, String accessToken, byte[] authBlob,
                byte[] context, int codeLength, String codeEmail,
                String interactionUrl, int failureCode, String message) {
            this.kind = kind;
            this.username = username;
            this.accessToken = accessToken;
            this.authBlob = authBlob;
            this.context = context;
            this.codeLength = codeLength;
            this.codeEmail = codeEmail;
            this.interactionUrl = interactionUrl;
            this.failureCode = failureCode;
            this.message = message;
        }
    }

    interface Callback {
        void onResult(Result result);
        void onError(Throwable error);
    }

    private final NativeTimerManagerThreadImpl thread;
    private final Transport transport;
    // AuthenticateRequest.flow_id: a UUID Spotify creates once and sends with every sign-in request (p/nxt.java).
    private final String flowId = java.util.UUID.randomUUID().toString();
    private volatile Disposable activeStream;

    HostLogin5(NativeTimerManagerThreadImpl thread, Transport transport) {
        this.thread = thread;
        this.transport = transport;
    }

    void startEmailOtp(String email, String uiLocale, Callback callback) {
        startAuthenticate(encodeEmailRequest(email, uiLocale, flowId), callback);
    }

    void startPasswordLogin(String id, String password, String uiLocale, Callback callback) {
        startAuthenticate(encodePasswordRequest(id, password, uiLocale, flowId), callback);
    }

    /** Spotify's web sign-in: login5 answers INTERACTION_REQUIRED with a page the user signs in on. */
    void startWebLogin(String loginHint, String uiLocale, Callback callback) {
        startAuthenticate(encodeWebRequest(loginHint, uiLocale, flowId), callback);
    }

    private void startAuthenticate(byte[] request, Callback callback) {
        cancel();
        thread.post(() -> {
            try {
                activeStream = transport.callStream(SERVICE, "authenticate", request).subscribe(
                        bytes -> callback.onResult(decodeResult(bytes)),
                        callback::onError);
            } catch (Throwable error) {
                callback.onError(error);
            }
        });
    }

    String submitCode(byte[] contextBytes, String code) throws Exception {
        byte[] reply = callSingle("codeRequiredProceed", encodeCodeProceedRequest(contextBytes, code));
        return decodeProceedError(reply);
    }

    String resendCode(byte[] contextBytes) throws Exception {
        byte[] reply = callSingle("codeRequiredResend", encodeCodeResendRequest(contextBytes));
        return decodeProceedError(reply);
    }

    /**
     * Finishes a web sign-in with the callback's interactRef and hash; the result (success or failure) then arrives
     * on the authenticate stream, which must still be open. Returns an error message, or null when accepted.
     */
    String proceedInteraction(byte[] contextBytes, String interactRef, String hash) throws Exception {
        byte[] reply = callSingle("interactionRequiredProceed", encodeInteractionProceedRequest(contextBytes, interactRef, hash));
        return decodeInteractionProceedError(reply);
    }

    void cancel() {
        Disposable d = activeStream;
        activeStream = null;
        if (d != null) {
            thread.post(() -> {
                if (!d.isDisposed()) d.dispose();
            });
        }
    }

    private byte[] callSingle(String method, byte[] payload) throws Exception {
        CompletableFuture<byte[]> future = new CompletableFuture<>();
        Disposable[] holder = new Disposable[1];
        thread.post(() -> {
            try {
                holder[0] = transport.callSingle(SERVICE, method, payload).subscribe(
                        bytes -> future.complete(bytes == null ? new byte[0] : bytes),
                        future::completeExceptionally);
            } catch (Throwable error) {
                future.completeExceptionally(error);
            }
        });
        try {
            return future.get(15, TimeUnit.SECONDS);
        } finally {
            thread.post(() -> {
                if (holder[0] != null && !holder[0].isDisposed()) holder[0].dispose();
            });
        }
    }

    // Every AuthenticateRequest: {1: AuthenticateCredentials{...}, 2: callback uri, 3: ui_locale, 5: flow_id}, the
    // fields Spotify's own request builder sets (p/lh8.java); 4 (reCAPTCHA info) is only sent when Spotify asks.

    // Credentials 13: EmailAddress{1: email}.
    static byte[] encodeEmailRequest(String email, String uiLocale, String flowId) {
        byte[] emailMsg = stringField(1, email);
        return authenticateRequest(bytesField(13, emailMsg), uiLocale, flowId);
    }

    // Credentials 11: NativePassword{1: id, 2: password}.
    static byte[] encodePasswordRequest(String id, String password, String uiLocale, String flowId) {
        byte[] pwMsg = concat(stringField(1, id), stringField(2, password));
        return authenticateRequest(bytesField(11, pwMsg), uiLocale, flowId);
    }

    // Credentials 1: Password{1: login hint}: Spotify's web sign-in. login5 answers HTTP 400 without a hint.
    static byte[] encodeWebRequest(String loginHint, String uiLocale, String flowId) {
        byte[] password = loginHint == null || loginHint.isEmpty() ? new byte[0] : stringField(1, loginHint);
        return authenticateRequest(bytesField(1, password), uiLocale, flowId);
    }

    private static byte[] authenticateRequest(byte[] credentials, String uiLocale, String flowId) {
        byte[] head = concat(concat(bytesField(1, credentials), stringField(2, CALLBACK_URI)),
                stringField(3, uiLocale == null ? "en" : uiLocale));
        return concat(head, stringField(5, flowId));
    }

    // CodeRequiredProceedRequest{1: context, 2: code}.
    static byte[] encodeCodeProceedRequest(byte[] contextBytes, String code) {
        return concat(bytesField(1, contextBytes), stringField(2, code));
    }

    // CodeRequiredResendRequest{1: context}.
    static byte[] encodeCodeResendRequest(byte[] contextBytes) {
        return bytesField(1, contextBytes);
    }

    // InteractionRequiredProceedRequest{1: context, 2: interaction_ref, 3: server_hash}.
    static byte[] encodeInteractionProceedRequest(byte[] contextBytes, String interactRef, String hash) {
        return concat(concat(bytesField(1, contextBytes), stringField(2, interactRef)), stringField(3, hash));
    }

    // AuthenticateResult oneof: 1=success, 2=failure, 3=codeRequired, 4=signupRequired, 5=interactionRequired, 6=authnPlatformRequired.
    static Result decodeResult(byte[] payload) {
        if (payload == null || payload.length == 0) {
            return new Result(Kind.UNKNOWN, "", "", null, null, 0, "", "", 0, "Empty response from login5");
        }
        Reader r = new Reader(payload);
        while (r.next()) {
            if (r.field == 1 && r.wire == 2) return decodeSuccess(r.bytes());
            if (r.field == 2 && r.wire == 2) return decodeFailure(r.bytes());
            if (r.field == 3 && r.wire == 2) return decodeCodeRequired(r.bytes());
            if (r.field == 4 && r.wire == 2) {
                return new Result(Kind.SIGNUP_REQUIRED, "", "", null, null, 0, "", "", 0,
                        "No Spotify account found for this address (signup required).");
            }
            if (r.field == 5 && r.wire == 2) return decodeInteractionRequired(r.bytes());
            if (r.field == 6 && r.wire == 2) {
                return new Result(Kind.AUTHN_PLATFORM_REQUIRED, "", "", null, null, 0, "", "", 0,
                        "Spotify requested passkey/platform authentication, which is not supported here.");
            }
            r.skip();
        }
        return new Result(Kind.UNKNOWN, "", "", null, null, 0, "", "", 0, "Unrecognized login5 response");
    }

    private static Result decodeSuccess(byte[] payload) {
        String username = "";
        String accessToken = "";
        byte[] authBlob = null;
        Reader r = new Reader(payload);
        while (r.next()) {
            if (r.field == 1 && r.wire == 2) {
                username = new String(r.bytes(), StandardCharsets.UTF_8);
            } else if (r.field == 2 && r.wire == 2) {
                Reader tok = new Reader(r.bytes());
                while (tok.next()) {
                    if (tok.field == 1 && tok.wire == 2) accessToken = new String(tok.bytes(), StandardCharsets.UTF_8);
                    else tok.skip();
                }
            } else if (r.field == 3 && r.wire == 2) {
                HostAuthStorage.StoredUser stored = HostAuthStorage.decodeAuthBlob(r.bytes());
                if (stored != null) {
                    if (username.isEmpty()) username = stored.username;
                    authBlob = stored.authBlob;
                }
            } else {
                r.skip();
            }
        }
        return new Result(Kind.SUCCESS, username, accessToken, authBlob, null, 0, "", "", 0, "Signed in as " + username);
    }

    // AuthenticateFailure{1: code, 2: message}.
    private static Result decodeFailure(byte[] payload) {
        int code = 0;
        String detail = "";
        Reader r = new Reader(payload);
        while (r.next()) {
            if (r.field == 1 && r.wire == 0) code = (int) r.varint();
            else if (r.field == 2 && r.wire == 2) detail = new String(r.bytes(), StandardCharsets.UTF_8);
            else r.skip();
        }
        String msg = detail.isEmpty() ? failureLabel(code) : (detail + " (code " + code + ")");
        return new Result(Kind.FAILURE, "", "", null, null, 0, "", "", code, msg);
    }

    private static Result decodeCodeRequired(byte[] payload) {
        byte[] ctx = null;
        int len = 6;
        String email = "";
        Reader r = new Reader(payload);
        while (r.next()) {
            if (r.field == 1 && r.wire == 2) {
                ctx = r.bytes();
            } else if (r.field == 2 && r.wire == 2) {
                Reader cc = new Reader(r.bytes());
                while (cc.next()) {
                    if (cc.field == 2 && cc.wire == 0) len = (int) cc.varint();
                    else if (cc.field == 7 && cc.wire == 2) email = new String(cc.bytes(), StandardCharsets.UTF_8);
                    else cc.skip();
                }
            } else {
                r.skip();
            }
        }
        String msg = "Enter the " + len + "-digit code sent to " + (email.isEmpty() ? "your email" : email);
        return new Result(Kind.CODE_REQUIRED, "", "", null, ctx, len, email, "", 0, msg);
    }

    // InteractionRequired{1: context, 2: interaction_url, 3: finish_url}.
    private static Result decodeInteractionRequired(byte[] payload) {
        byte[] context = null;
        String url = "";
        Reader r = new Reader(payload);
        while (r.next()) {
            if (r.field == 1 && r.wire == 2) context = r.bytes();
            else if (r.field == 2 && r.wire == 2) url = new String(r.bytes(), StandardCharsets.UTF_8);
            else r.skip();
        }
        return new Result(Kind.INTERACTION_REQUIRED, "", "", null, context, 0, "", url, 0,
                "Continue signing in on Spotify's page.");
    }

    // InteractionRequiredProceedResult oneof: 1=success, 2=error{1: unknownContext(0)}; an error with the default
    // value has an empty body, so the field's presence is what counts.
    static String decodeInteractionProceedError(byte[] payload) {
        if (payload == null) return null;
        Reader r = new Reader(payload);
        while (r.next()) {
            if (r.field == 2 && r.wire == 2) {
                r.bytes();
                return "Spotify didn't recognise this sign-in; start again.";
            }
            r.skip();
        }
        return null;
    }

    static String decodeProceedError(byte[] payload) {
        if (payload == null || payload.length == 0) return null;
        Reader r = new Reader(payload);
        while (r.next()) {
            if (r.field == 2 && r.wire == 2) {
                Reader err = new Reader(r.bytes());
                while (err.next()) {
                    if (err.field == 1 && err.wire == 0) {
                        return "Code verification failed (error " + err.varint() + ")";
                    }
                    err.skip();
                }
                return "Code verification failed";
            }
            r.skip();
        }
        return null;
    }

    // AuthenticateFailure.code values (EsAuthenticateResult$AuthenticateFailure, enum p.iuz).
    static String failureLabel(int code) {
        switch (code) {
            case 1: return "Sign-in was cancelled";
            case 2: return "Spotify sent a reply this app doesn't understand";
            case 3: return "Spotify refused the sign-in request";
            case 4: return "Network error — check your connection";
            case 5: return "This sign-in method isn't supported";
            case 6: return "Invalid sign-in details";
            case 7: return "Spotify had a problem — try again";
            case 8: return "Wrong email, username or password";
            case 9: return "Spotify rejected the request (bad request)";
            case 10: return "Unsupported login protocol";
            case 11: return "Timed out — try again";
            case 12: return "No account found for that email or username";
            case 13: return "Too many attempts — try again later";
            case 14: return "Invalid phone number";
            case 15: return "Try again later";
            case 16: return "Sign-in check failed (hash mismatch)";
            case 17: return "This account isn't allowed to sign in here";
            default: return "Sign-in failed (reason " + code + ")";
        }
    }

    private static byte[] stringField(int field, String value) {
        return bytesField(field, value.getBytes(StandardCharsets.UTF_8));
    }

    private static byte[] bytesField(int field, byte[] value) {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        varint(out, (field << 3) | 2);
        varint(out, value.length);
        out.write(value, 0, value.length);
        return out.toByteArray();
    }

    private static void varint(ByteArrayOutputStream out, int v) {
        while ((v & ~0x7F) != 0) {
            out.write((v & 0x7F) | 0x80);
            v >>>= 7;
        }
        out.write(v);
    }

    private static byte[] concat(byte[] a, byte[] b) {
        byte[] out = Arrays.copyOf(a, a.length + b.length);
        System.arraycopy(b, 0, out, a.length, b.length);
        return out;
    }

    private static final class Reader {
        private final byte[] b;
        private int pos;
        int field;
        int wire;

        Reader(byte[] b) { this.b = b; }

        boolean next() {
            if (pos >= b.length) return false;
            long tag = varint();
            field = (int) (tag >>> 3);
            wire = (int) (tag & 7);
            return true;
        }

        long varint() {
            long v = 0;
            for (int shift = 0; shift < 64; shift += 7) {
                byte x = b[pos++];
                v |= (long) (x & 0x7F) << shift;
                if ((x & 0x80) == 0) return v;
            }
            throw new IllegalArgumentException("bad varint");
        }

        byte[] bytes() {
            int n = (int) varint();
            byte[] out = Arrays.copyOfRange(b, pos, pos + n);
            pos += n;
            return out;
        }

        void skip() {
            if (wire == 0) varint();
            else if (wire == 2) {
                // Read the length first: `pos += varint()` would add it to pos as it was before the length bytes.
                int n = (int) varint();
                pos += n;
            }
            else if (wire == 1) pos += 8;
            else if (wire == 5) pos += 4;
            else throw new IllegalArgumentException("unsupported wire type " + wire);
        }
    }
}

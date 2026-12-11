package spatch.orbit;

import com.spotify.concurrency.asyncimpl.NativeTimerManagerThreadImpl;
import com.spotify.cosmos.cosmos.Lifetime;
import com.spotify.cosmos.cosmos.Request;
import com.spotify.cosmos.cosmos.ResolveCallback;
import com.spotify.cosmos.cosmos.Response;
import com.spotify.cosmos.cosmosimpl.NativeRouter;
import com.spotify.esperanto.esperanto.Transport;
import io.reactivex.rxjava3.core.Observable;
import io.reactivex.rxjava3.core.Single;
import java.util.concurrent.atomic.AtomicReference;

// Spotify's CosmosTransport in miniature: core Esperanto services (ContextPlayer, ConnectService, ...) are
// reached as "sp://esperanto/<service>/<method>" on the router, POST for a single reply and SUB for a stream.
// Requests are resolved on the core thread, where the router expects to be called.
final class RouterTransport implements Transport {
    private final NativeTimerManagerThreadImpl thread;
    private final NativeRouter router;
    private volatile boolean closed;

    RouterTransport(NativeTimerManagerThreadImpl thread, NativeRouter router) {
        this.thread = thread;
        this.router = router;
    }

    void close() {
        closed = true;
    }

    @Override public Single<byte[]> callSingle(String service, String method, byte[] payload) {
        return Single.create(emitter -> {
            AtomicReference<Lifetime> lifetime = new AtomicReference<>();
            emitter.setCancellable(() -> release(lifetime));
            resolve(Request.POST, service, method, payload, lifetime, new ResolveCallback() {
                @Override public void onError(Throwable error) { emitter.tryOnError(error); }
                @Override public void onResolved(Response response) {
                    if (response.getStatus() == 200) emitter.onSuccess(body(response));
                    else emitter.tryOnError(new IllegalStateException(method + " status " + response.getStatus()));
                }
            });
        });
    }

    @Override public Observable<byte[]> callStream(String service, String method, byte[] payload) {
        return Observable.create(emitter -> {
            AtomicReference<Lifetime> lifetime = new AtomicReference<>();
            emitter.setCancellable(() -> release(lifetime));
            resolve(Request.SUB, service, method, payload, lifetime, new ResolveCallback() {
                @Override public void onError(Throwable error) { emitter.tryOnError(error); }
                @Override public void onResolved(Response response) {
                    if (response.getStatus() == 200) emitter.onNext(body(response));
                    else emitter.tryOnError(new IllegalStateException(method + " status " + response.getStatus()));
                }
            });
        });
    }

    @Override public byte[] callSync(String service, String method, byte[] payload) {
        throw new UnsupportedOperationException("the router has no synchronous calls");
    }

    private void resolve(String action, String service, String method, byte[] payload,
            AtomicReference<Lifetime> lifetime, ResolveCallback callback) {
        if (closed) {
            callback.onError(new IllegalStateException("router closed"));
            return;
        }
        Request request = new Request(action, "sp://esperanto/" + service + "/" + method, payload);
        thread.post(() -> {
            if (!closed) lifetime.set(router.resolve(request, callback));
        });
    }

    private void release(AtomicReference<Lifetime> lifetime) {
        if (closed) return;
        thread.post(() -> {
            if (closed) return;
            Lifetime held = lifetime.getAndSet(null);
            if (held != null) held.release();
        });
    }

    private static byte[] body(Response response) {
        return response.getBody() == null ? new byte[0] : response.getBody();
    }
}

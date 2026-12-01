package spatch.orbit;

import io.reactivex.rxjava3.core.ObservableEmitter;
import io.reactivex.rxjava3.disposables.Disposable;
import io.reactivex.rxjava3.functions.Cancellable;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

// The offline probe's one-shot receiver: Orbit's native transport pushes the first reply in through onNext.
// Implements the real RxJava ObservableEmitter now that the host bundles RxJava.
final class FirstReply implements ObservableEmitter<Object>, AutoCloseable {
    private final CompletableFuture<byte[]> reply = new CompletableFuture<>();
    private Cancellable cancellable;
    private boolean closed;

    @Override public void onNext(Object value) {
        if (value instanceof byte[]) {
            reply.complete(((byte[]) value).clone());
        } else {
            reply.completeExceptionally(new IllegalStateException("Orbit delivered a non-byte response"));
        }
    }

    @Override public void onError(Throwable error) { reply.completeExceptionally(error); }
    @Override public void onComplete() {}
    @Override public boolean tryOnError(Throwable error) { return reply.completeExceptionally(error); }
    @Override public void setDisposable(Disposable disposable) {}
    @Override public boolean isDisposed() { synchronized (this) { return closed; } }
    @Override public ObservableEmitter<Object> serialize() { return this; }

    @Override public void setCancellable(Cancellable next) {
        Cancellable dispose;
        synchronized (this) {
            dispose = closed ? next : cancellable;
            if (!closed) cancellable = next;
        }
        if (dispose != null) {
            try { dispose.cancel(); } catch (Throwable ignored) {}
        }
    }

    byte[] await() throws InterruptedException, ExecutionException, TimeoutException {
        return reply.get(5, TimeUnit.SECONDS);
    }

    @Override public void close() {
        Cancellable dispose;
        synchronized (this) {
            dispose = cancellable;
            cancellable = null;
            closed = true;
        }
        reply.cancel(false);
        if (dispose != null) {
            try { dispose.cancel(); } catch (Throwable ignored) {}
        }
    }
}

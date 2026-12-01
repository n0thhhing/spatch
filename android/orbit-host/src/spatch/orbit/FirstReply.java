package spatch.orbit;

import io.reactivex.rxjava3.core.ObservableEmitter;
import io.reactivex.rxjava3.functions.Cancellable;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

final class FirstReply implements ObservableEmitter, AutoCloseable {
    private final CompletableFuture<byte[]> reply = new CompletableFuture<>();
    private Cancellable cancellable;
    private boolean closed;

    @Override
    public void onNext(Object value) {
        if (value instanceof byte[]) {
            reply.complete(((byte[]) value).clone());
        } else {
            reply.completeExceptionally(new IllegalStateException("Orbit delivered a non-byte response"));
        }
    }

    @Override
    public void setCancellable(Cancellable next) {
        Cancellable dispose;
        synchronized (this) {
            dispose = closed ? next : cancellable;
            if (!closed) cancellable = next;
        }
        if (dispose != null) dispose.cancel();
    }

    byte[] await() throws InterruptedException, ExecutionException, TimeoutException {
        return reply.get(5, TimeUnit.SECONDS);
    }

    @Override
    public void close() {
        Cancellable dispose;
        synchronized (this) {
            dispose = cancellable;
            cancellable = null;
            closed = true;
        }
        reply.cancel(false);
        if (dispose != null) dispose.cancel();
    }
}

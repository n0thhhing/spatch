package spatch.orbit;

import io.reactivex.rxjava3.core.ObservableEmitter;
import io.reactivex.rxjava3.core.SingleEmitter;
import io.reactivex.rxjava3.functions.Cancellable;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

final class ProbeReplies implements ObservableEmitter, SingleEmitter, AutoCloseable {
    private final CompletableFuture<byte[]> reply = new CompletableFuture<>();
    private final CompletableFuture<byte[]> followup = new CompletableFuture<>();
    private final CompletableFuture<byte[]> completion = new CompletableFuture<>();
    private Cancellable cancellable;
    private boolean closed;

    @Override
    public void onNext(Object value) {
        if (value instanceof byte[]) {
            byte[] bytes = ((byte[]) value).clone();
            if (!reply.complete(bytes) && !followup.complete(bytes)) completion.complete(bytes);
        } else {
            IllegalStateException error = new IllegalStateException("Orbit delivered a non-byte response");
            if (!reply.completeExceptionally(error) && !followup.completeExceptionally(error)) {
                completion.completeExceptionally(error);
            }
        }
    }

    @Override
    public void onSuccess(Object value) {
        onNext(value);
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

    byte[] awaitFollowup() throws InterruptedException, ExecutionException, TimeoutException {
        return followup.get(5, TimeUnit.SECONDS);
    }

    byte[] awaitCompletion() throws InterruptedException, ExecutionException, TimeoutException {
        return completion.get(5, TimeUnit.SECONDS);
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
        followup.cancel(false);
        completion.cancel(false);
        if (dispose != null) dispose.cancel();
    }
}

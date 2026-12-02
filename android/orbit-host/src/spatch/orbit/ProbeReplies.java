package spatch.orbit;

import io.reactivex.rxjava3.core.ObservableEmitter;
import io.reactivex.rxjava3.core.SingleEmitter;
import io.reactivex.rxjava3.functions.Cancellable;
import io.reactivex.rxjava3.disposables.Disposable;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

final class ProbeReplies implements ObservableEmitter<Object>, SingleEmitter<Object>, AutoCloseable {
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
        cancel(dispose);
    }

    @Override public void setDisposable(Disposable next) { setCancellable(next::dispose); }
    @Override public synchronized boolean isDisposed() { return closed; }
    @Override public ObservableEmitter<Object> serialize() { return this; }

    @Override public boolean tryOnError(Throwable error) {
        return reply.completeExceptionally(error) || followup.completeExceptionally(error)
                || completion.completeExceptionally(error);
    }

    @Override public void onError(Throwable error) { tryOnError(error); }

    @Override public void onComplete() {
        tryOnError(new IllegalStateException("Orbit completed before the expected reply"));
    }

    private static void cancel(Cancellable dispose) {
        if (dispose == null) return;
        try {
            dispose.cancel();
        } catch (Error | RuntimeException failure) {
            throw failure;
        } catch (Throwable failure) {
            throw new IllegalStateException("Orbit cancellation failed", failure);
        }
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
        cancel(dispose);
    }
}

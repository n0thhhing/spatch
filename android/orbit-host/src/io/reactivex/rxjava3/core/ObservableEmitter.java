package io.reactivex.rxjava3.core;

import io.reactivex.rxjava3.functions.Cancellable;

public interface ObservableEmitter extends Emitter {
    void setCancellable(Cancellable cancellable);
}

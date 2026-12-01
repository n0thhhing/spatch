package com.spotify.esperanto.esperantoimpl;

import io.reactivex.rxjava3.functions.Cancellable;

public final class NativeCancellable implements Cancellable {
    private long nThis;

    private NativeCancellable() {}

    @Override
    public void cancel() {
        try {
            internalCancel();
        } finally {
            destroy();
        }
    }

    private native void internalCancel();
    private native void destroy();
}

package com.spotify.esperanto.esperanto;

import io.reactivex.rxjava3.core.Observable;
import io.reactivex.rxjava3.core.Single;

// One Esperanto channel: the core calls host services through it, and the host calls core services the same way.
public interface Transport {
    Single<byte[]> callSingle(String service, String method, byte[] payload);

    Observable<byte[]> callStream(String service, String method, byte[] payload);

    byte[] callSync(String service, String method, byte[] payload);
}

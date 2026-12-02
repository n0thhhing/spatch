package com.spotify.esperanto.esperanto;

import io.reactivex.rxjava3.core.Observable;
import io.reactivex.rxjava3.core.Single;

public interface Transport {
    byte[] callSync(String service, String method, byte[] request);
    Single<byte[]> callSingle(String service, String method, byte[] request);
    Observable<byte[]> callStream(String service, String method, byte[] request);
}

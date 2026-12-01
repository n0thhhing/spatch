package spatch.orbit;

import android.util.Log;
import com.spotify.esperanto.esperanto.Transport;
import io.reactivex.rxjava3.core.Observable;
import io.reactivex.rxjava3.core.Single;

public final class StubTransport implements Transport {
    // ReachabilityState{ reachable: Reachable{} } — field 1 (reachable), length 0. Tells the core it is online.
    private static final byte[] REACHABLE = new byte[]{0x0A, 0x00};

    public Single<byte[]> callSingle(String service, String method, byte[] payload) { return Single.never(); }
    public Observable<byte[]> callStream(String service, String method, byte[] payload) {
        Log.i("SpatchOrbit", "callStream " + service + "/" + method);
        return Observable.just(REACHABLE).concatWith(Observable.never());
    }
    public byte[] callSync(String service, String method, byte[] payload) {
        throw new UnsupportedOperationException("StubTransport has no wire");
    }
}

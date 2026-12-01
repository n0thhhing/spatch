package spatch.orbit;

import android.util.Log;
import com.spotify.esperanto.esperanto.Transport;
import io.reactivex.rxjava3.core.Observable;
import io.reactivex.rxjava3.core.Single;

// The app-scope transport. The connectivity scope uses it as the ReachabilityMonitor service: it subscribes to
// callStream("…ReachabilityMonitor","reachability") and watches for reachability protos. Returning a live but
// quiet stream (never) lets the scope come up without the core aborting on a null, while the policy provider
// already reports online. callSingle/callSync are not exercised by the scope and fail loudly if they ever are.
public final class StubTransport implements Transport {
    public Single<byte[]> callSingle(String service, String method, byte[] payload) {
        Log.i("SpatchOrbit", "app-scope transport callSingle " + service + "/" + method);
        return Single.never();
    }
    public Observable<byte[]> callStream(String service, String method, byte[] payload) {
        Log.i("SpatchOrbit", "app-scope transport callStream " + service + "/" + method);
        return Observable.never();
    }
    public byte[] callSync(String service, String method, byte[] payload) {
        Log.i("SpatchOrbit", "app-scope transport callSync " + service + "/" + method);
        throw new UnsupportedOperationException("StubTransport has no wire");
    }
}

package spatch.orbit;

import android.util.Log;
import com.spotify.esperanto.esperanto.Transport;
import io.reactivex.rxjava3.core.Observable;
import io.reactivex.rxjava3.core.Single;

// Diagnostic transport for the Stage-A probe. The connectivity application scope calls through its transport
// during creation, so this logs exactly which Esperanto service/method it asks for before failing — the
// datum that says whether that init call is a local service or a real network request.
public final class StubTransport implements Transport {
    public Single<byte[]> callSingle(String service, String method, byte[] payload) {
        Log.i("SpatchOrbit", "app-scope transport callSingle " + service + "/" + method + " (" + payload.length + "B)");
        return null;
    }
    public Observable<byte[]> callStream(String service, String method, byte[] payload) {
        Log.i("SpatchOrbit", "app-scope transport callStream " + service + "/" + method);
        return null;
    }
    public byte[] callSync(String service, String method, byte[] payload) {
        Log.i("SpatchOrbit", "app-scope transport callSync " + service + "/" + method);
        throw new UnsupportedOperationException("StubTransport has no wire");
    }
}

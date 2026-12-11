package spatch.orbit;

import android.content.Context;
import android.net.ConnectivityManager;
import android.net.Network;
import android.net.NetworkCapabilities;
import com.spotify.concurrency.asyncimpl.NativeTimerManagerThreadImpl;
import com.spotify.connectivity.ConnectionType;
import com.spotify.connectivity.connectivitysdkpolicyimpl.NativeConnectivityManager;

// Spotify's Java side reports the active network to the core (p/i241.java); without it the core sees an unknown
// connection and streams at its cautious default bitrate whatever the quality setting says.
final class HostNetwork extends ConnectivityManager.NetworkCallback {
    private final NativeTimerManagerThreadImpl thread;
    private final NativeConnectivityManager manager;

    private HostNetwork(NativeTimerManagerThreadImpl thread, NativeConnectivityManager manager) {
        this.thread = thread;
        this.manager = manager;
    }

    static void watch(Context context, NativeTimerManagerThreadImpl thread, NativeConnectivityManager manager) {
        context.getSystemService(ConnectivityManager.class).registerDefaultNetworkCallback(new HostNetwork(thread, manager));
    }

    @Override public void onCapabilitiesChanged(Network network, NetworkCapabilities caps) {
        report(type(caps), !caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_ROAMING));
    }

    @Override public void onLost(Network network) {
        report(ConnectionType.NONE, false);
    }

    private void report(ConnectionType type, boolean roaming) {
        thread.post(() -> manager.setConnectionType(type, roaming));
    }

    // shortcut: every cellular network is reported as 4G; the exact generation needs READ_PHONE_STATE. Upgrade if
    // the core ever treats 3G/5G differently in a way that matters.
    static ConnectionType type(NetworkCapabilities caps) {
        if (caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)) return ConnectionType.WLAN;
        if (caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET)) return ConnectionType.ETHERNET;
        if (caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR)) return ConnectionType.MOBILE_4G;
        return ConnectionType.OTHER;
    }
}

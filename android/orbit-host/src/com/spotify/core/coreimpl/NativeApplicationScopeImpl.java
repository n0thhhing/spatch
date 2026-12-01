package com.spotify.core.coreimpl;

import com.spotify.concurrency.async.NativeTimerManagerThread;
import com.spotify.connectivity.auth.NativeLoginController;
import com.spotify.cosmos.cosmosimpl.NativeRouter;
import com.spotify.esperanto.esperanto.Transport;
import com.spotify.eventsender.api.EventSenderCoreBridge;
import com.spotify.fileaccess.fileio.NativeFileIO;
import com.spotify.prefs.prefsimpl.NativePrefs;

public final class NativeApplicationScopeImpl implements com.spotify.core.core.NativeApplicationScope {
    private long nThis;

    // The full-scope create unwraps the core application scope through this interface method.
    public long getNThis() { return nThis; }

    private NativeApplicationScopeImpl() {}

    public static native NativeApplicationScopeImpl create(NativeTimerManagerThread thread, NativeRouter router,
            NativePrefs prefs, ApplicationScopeConfiguration config, EventSenderCoreBridge events, NativeFileIO files);
    public static native NativeApplicationScopeImpl create(NativeTimerManagerThread thread, NativeRouter router,
            NativePrefs prefs, ApplicationScopeConfiguration config, NativeLoginController login,
            EventSenderCoreBridge events, NativeFileIO files);
    public native byte[] getCacheId();
    public native byte[] getCacheSalt();
    public native Transport serverTimeTransport();
    public native void prepareForShutdown();
    public native void destroy();
}

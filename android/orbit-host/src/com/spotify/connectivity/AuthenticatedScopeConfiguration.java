package com.spotify.connectivity;

import android.os.Build;
import java.util.Locale;
import java.util.TimeZone;

public final class AuthenticatedScopeConfiguration {
    private final String cachePath;
    private final String clientId;
    private final String deviceId;
    private final String clientVersionLong = "0.1";
    private final boolean appNativeTokenExchangeSetupLifecycle = false;
    private final int dealerPingTime = 30_000;
    private final String webgateLocale = Locale.getDefault().toLanguageTag();
    private final String webgateTimeZone = TimeZone.getDefault().getID();
    private final String webgateUserAgentParameterAppPlatform = "android";
    private final String webgateUserAgentParameterAppVersion = clientVersionLong;
    private final String webgateUserAgentParameterOsVersion = Integer.toString(Build.VERSION.SDK_INT);
    private final String webgateUserAgentParameterExtraInformation = "spatch.orbit";

    public AuthenticatedScopeConfiguration(String clientId, String deviceId, String cachePath) {
        this.clientId = clientId;
        this.deviceId = deviceId;
        this.cachePath = cachePath;
    }
}

package com.spotify.connectivity;

import android.content.res.Resources;
import android.os.Build;
import android.util.DisplayMetrics;

public final class MobileDeviceInfo {
    // Orbit reads these fields through JNI.
    private final int apiLevel = Build.VERSION.SDK_INT;
    private final Boolean desktopFormFactor = false;
    private final int deviceType = 0;
    private final int screenDensityCurrent;
    private final int screenDensityStable = DisplayMetrics.DENSITY_DEVICE_STABLE;
    private final int screenHeight;
    private final int screenWidth;
    private final int smallestScreenWidthDp;
    private final String osVersion = Build.VERSION.RELEASE;
    private final String name;
    private final String model = Build.MODEL;
    private final String brand = Build.BRAND;
    private final String manufacturer = Build.MANUFACTURER;
    private final int volumeSteps = 0;
    private final String cachePath;
    private final String installerName = "";

    public MobileDeviceInfo(Resources resources, String cachePath, String packageName) {
        DisplayMetrics display = resources.getDisplayMetrics();
        screenDensityCurrent = display.densityDpi;
        screenHeight = display.heightPixels;
        screenWidth = display.widthPixels;
        smallestScreenWidthDp = resources.getConfiguration().smallestScreenWidthDp;
        this.cachePath = cachePath;
        name = packageName;
    }
}

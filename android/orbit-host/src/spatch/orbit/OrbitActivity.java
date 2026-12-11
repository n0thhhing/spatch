package spatch.orbit;

import android.Manifest;
import android.app.Activity;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.os.Build;
import android.os.Bundle;
import android.util.Log;
import android.widget.ScrollView;
import android.widget.TextView;

public final class OrbitActivity extends Activity {
    private static final String TAG = "SpatchOrbit";
    private static final int REQ_NOTIFICATIONS = 101;

    private TextView status;
    private boolean uiReady;

    private final OrbitPlaybackService.BootListener bootListener = (ready, uiMode, message, error) -> {
        if (isDestroyed() || isFinishing()) return;
        if (error != null) {
            status.setText("Orbit bootstrap failed\n\n" + error);
            return;
        }
        if (message != null) {
            status.setText("Orbit authenticated probe\n\n" + message);
        }
        if (ready && uiMode) {
            uiReady = true;
            spatch.SpatchApp.resumed(this);
        }
    };

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        status = new TextView(this);
        status.setTextIsSelectable(true);
        ScrollView content = new ScrollView(this);
        content.addView(status);
        setContentView(content);

        requestNotificationPermissionIfNeeded();
        OrbitPlaybackService.addBootListener(bootListener);
        handleLaunchIntent(getIntent());
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        handleLaunchIntent(intent);
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (uiReady || (OrbitPlaybackService.isBooted() && OrbitPlaybackService.isUiMode())) {
            uiReady = true;
            spatch.SpatchApp.resumed(this);
        }
    }

    @Override
    protected void onDestroy() {
        OrbitPlaybackService.removeBootListener(bootListener);
        super.onDestroy();
    }

    private void requestNotificationPermissionIfNeeded() {
        if (Build.VERSION.SDK_INT >= 33
                && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS}, REQ_NOTIFICATIONS);
        }
    }

    private void handleLaunchIntent(Intent intent) {
        boolean teardown = intent != null && intent.getBooleanExtra("teardown", false);
        if (teardown) {
            uiReady = false;
            status.setText("Shutting down Orbit…");
            OrbitPlaybackService.shutdown(this);
            return;
        }

        String deviceId = intent == null ? null : intent.getStringExtra("deviceId");
        String playUri = intent == null ? null : intent.getStringExtra("play");
        boolean ui = intent != null && intent.getBooleanExtra("ui", false);

        if (OrbitPlaybackService.isBooted()) {
            String message = OrbitPlaybackService.lastMessage();
            if (message != null) {
                status.setText("Orbit authenticated probe\n\n" + message);
            }
            if ((playUri != null && !playUri.isEmpty()) || ui) {
                OrbitPlaybackService.startBoot(this, deviceId, playUri, ui);
            }
            if (ui || OrbitPlaybackService.isUiMode()) {
                uiReady = true;
                spatch.SpatchApp.resumed(this);
            }
            return;
        }

        if (deviceId != null && !deviceId.isEmpty()) {
            status.setText("Starting Orbit…");
            OrbitPlaybackService.startBoot(this, deviceId, playUri, ui);
            return;
        }

        if (OrbitPlaybackService.isBooting()) {
            status.setText("Starting Orbit…");
            return;
        }

        boolean forceProbe = intent != null && intent.getBooleanExtra("probe", false);
        String savedDeviceId = OrbitPlaybackService.savedDeviceId(this);
        java.io.File credFile = new java.io.File(getExternalFilesDir(null), "creds.txt");
        if (!forceProbe && savedDeviceId != null && !savedDeviceId.isEmpty() && credFile.isFile()) {
            status.setText("Starting Orbit…");
            OrbitPlaybackService.startBoot(this, savedDeviceId, playUri, true);
            return;
        }

        status.setText("Starting Orbit…");
        new Thread(this::runOfflineProbe, "Orbit bootstrap").start();
    }

    private void runOfflineProbe() {
        try {
            System.loadLibrary("orbit-jni-spotify");
            Log.i(TAG, "Orbit JNI loaded");
            String result = OrbitBoot.probe(getApplicationContext());
            Log.i(TAG, "Orbit Esperanto reply verified. " + result);
            show("Orbit Esperanto reply verified\n\n" + result);
        } catch (Throwable error) {
            Log.e(TAG, "Orbit bootstrap failed", error);
            show("Orbit bootstrap failed\n\n" + error);
        }
    }

    private void show(String result) {
        runOnUiThread(() -> {
            if (!isDestroyed()) status.setText(result);
        });
    }
}

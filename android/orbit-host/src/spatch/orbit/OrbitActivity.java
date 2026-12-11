package spatch.orbit;

import android.app.Activity;
import android.os.Bundle;
import android.util.Log;
import android.widget.ScrollView;
import android.widget.TextView;

public final class OrbitActivity extends Activity {
    private static final String TAG = "SpatchOrbit";
    private boolean uiReady;

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        TextView status = new TextView(this);
        status.setTextIsSelectable(true);
        ScrollView content = new ScrollView(this);
        content.addView(status);
        setContentView(content);

        String deviceId = getIntent() == null ? null : getIntent().getStringExtra("deviceId");
        String playUri = getIntent() == null ? null : getIntent().getStringExtra("play");
        boolean ui = getIntent() != null && getIntent().getBooleanExtra("ui", false);
        status.setText("Starting Orbit…");
        new Thread(() -> probe(status, deviceId, playUri, ui), "Orbit bootstrap").start();
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (uiReady) spatch.SpatchApp.resumed(this);
    }

    private void probe(TextView status, String deviceId, String playUri, boolean ui) {
        try {
            System.loadLibrary("orbit-jni-spotify");
            Log.i(TAG, "Orbit JNI loaded");
            if (deviceId != null && !deviceId.isEmpty()) {
                String result = AuthProbe.run(getApplicationContext(), deviceId, playUri, ui);
                Log.i(TAG, "Orbit auth probe. " + result);
                show(status, "Orbit authenticated probe\n\n" + result);
                if (ui) runOnUiThread(() -> {
                    uiReady = true;
                    if (!isDestroyed()) spatch.SpatchApp.resumed(this);
                });
            } else {
                String result = OrbitBoot.probe(getApplicationContext());
                Log.i(TAG, "Orbit Esperanto reply verified. " + result);
                show(status, "Orbit Esperanto reply verified\n\n" + result);
            }
        } catch (Throwable error) {
            Log.e(TAG, "Orbit bootstrap failed", error);
            show(status, "Orbit bootstrap failed\n\n" + error);
        }
    }

    private void show(TextView status, String result) {
        runOnUiThread(() -> {
            if (!isDestroyed()) status.setText(result);
        });
    }
}

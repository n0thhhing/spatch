package spatch.orbit;

import android.app.Activity;
import android.os.Bundle;
import android.util.Log;
import android.widget.ScrollView;
import android.widget.TextView;

public final class OrbitActivity extends Activity {
    private static final String TAG = "SpatchOrbit";

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        TextView status = new TextView(this);
        status.setTextIsSelectable(true);
        ScrollView content = new ScrollView(this);
        content.addView(status);
        setContentView(content);

        status.setText("Starting Orbit…");
        new Thread(() -> probe(status), "Orbit bootstrap").start();
    }

    private void probe(TextView status) {
        try {
            System.loadLibrary("orbit-jni-spotify");
            Log.i(TAG, "Orbit JNI loaded");
            String result = OrbitBoot.probe(getApplicationContext());
            Log.i(TAG, "Orbit application scope verified. " + result);
            show(status, "Orbit application scope verified\n\n" + result);
        } catch (Exception | LinkageError error) {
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

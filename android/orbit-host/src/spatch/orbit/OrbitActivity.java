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

        Log.i(TAG, "Loading Orbit JNI");
        try {
            System.loadLibrary("orbit-jni-spotify");
            Log.i(TAG, "Orbit JNI loaded");
            status.setText("Orbit JNI loaded");
        } catch (LinkageError error) {
            Log.e(TAG, "Orbit JNI load failed", error);
            status.setText("Orbit JNI load failed\n\n" + error);
        }
    }
}

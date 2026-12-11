package spatch.orbit;

import android.Manifest;
import android.app.Activity;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.os.Build;
import android.os.Bundle;
import android.text.InputType;
import android.util.Log;
import android.view.View;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import java.util.Locale;

public final class OrbitActivity extends Activity {
    private static final String TAG = "SpatchOrbit";
    private static final int REQ_NOTIFICATIONS = 101;

    private TextView status;
    private LinearLayout signInBox;
    private EditText emailInput;
    private EditText passwordInput;
    private EditText codeInput;
    private Button primaryAction;
    private Button modeToggle;
    private Button verifyButton;
    private Button resendButton;
    private TextView signInStatus;

    private boolean uiReady;
    private boolean passwordMode;
    private byte[] pendingCodeContext;

    private final OrbitPlaybackService.BootListener bootListener =
            (ready, uiMode, needsSignIn, message, error) -> {
                if (isDestroyed() || isFinishing()) return;
                if (error != null) {
                    signInBox.setVisibility(View.GONE);
                    status.setVisibility(View.VISIBLE);
                    status.setText("Orbit bootstrap failed\n\n" + error);
                    return;
                }
                if (needsSignIn) {
                    showSignInView(message);
                    return;
                }
                signInBox.setVisibility(View.GONE);
                status.setVisibility(View.VISIBLE);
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
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(0xFF111715);
        int pad = Math.round(24 * getResources().getDisplayMetrics().density);
        root.setPadding(pad, pad * 2, pad, pad);

        status = new TextView(this);
        status.setTextColor(Color.WHITE);
        status.setTextIsSelectable(true);
        root.addView(status);

        signInBox = buildSignInBox();
        signInBox.setVisibility(View.GONE);
        root.addView(signInBox);

        ScrollView content = new ScrollView(this);
        content.setFillViewport(true);
        content.setBackgroundColor(0xFF111715);
        content.addView(root);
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
        } else if (OrbitPlaybackService.needsSignIn()) {
            showSignInView(OrbitPlaybackService.lastMessage());
        }
    }

    @Override
    protected void onDestroy() {
        OrbitPlaybackService.removeBootListener(bootListener);
        super.onDestroy();
    }

    private LinearLayout buildSignInBox() {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);

        TextView heading = new TextView(this);
        heading.setText("Sign in to Spotify");
        heading.setTextSize(24);
        heading.setTextColor(Color.WHITE);
        box.addView(heading);

        emailInput = new EditText(this);
        emailInput.setHint("Email or username");
        emailInput.setTextColor(Color.WHITE);
        emailInput.setHintTextColor(0xAAFFFFFF);
        emailInput.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS);
        box.addView(emailInput);

        passwordInput = new EditText(this);
        passwordInput.setHint("Password");
        passwordInput.setTextColor(Color.WHITE);
        passwordInput.setHintTextColor(0xAAFFFFFF);
        passwordInput.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD);
        passwordInput.setVisibility(View.GONE);
        box.addView(passwordInput);

        primaryAction = new Button(this);
        primaryAction.setText("Send login code");
        primaryAction.setOnClickListener(v -> submitCredentials());
        box.addView(primaryAction);

        modeToggle = new Button(this);
        modeToggle.setText("Use password instead");
        modeToggle.setOnClickListener(v -> toggleLoginMode());
        box.addView(modeToggle);

        codeInput = new EditText(this);
        codeInput.setHint("6-digit code");
        codeInput.setTextColor(Color.WHITE);
        codeInput.setHintTextColor(0xAAFFFFFF);
        codeInput.setInputType(InputType.TYPE_CLASS_NUMBER);
        codeInput.setVisibility(View.GONE);
        box.addView(codeInput);

        verifyButton = new Button(this);
        verifyButton.setText("Verify code");
        verifyButton.setVisibility(View.GONE);
        verifyButton.setOnClickListener(v -> submitOtpCode());
        box.addView(verifyButton);

        resendButton = new Button(this);
        resendButton.setText("Resend code");
        resendButton.setVisibility(View.GONE);
        resendButton.setOnClickListener(v -> resendOtpCode());
        box.addView(resendButton);

        signInStatus = new TextView(this);
        signInStatus.setTextColor(0xFFD0E8DD);
        signInStatus.setTextIsSelectable(true);
        box.addView(signInStatus);

        return box;
    }

    private void showSignInView(String message) {
        unmountSpatchUi();
        status.setVisibility(View.GONE);
        signInBox.setVisibility(View.VISIBLE);
        if (message != null && !message.isEmpty()) {
            signInStatus.setText(message);
        }
    }

    private void unmountSpatchUi() {
        uiReady = false;
        android.view.ViewGroup decor = (android.view.ViewGroup) getWindow().getDecorView();
        View overlay = decor.findViewWithTag("spatch-root");
        if (overlay != null) decor.removeView(overlay);
        View content = decor.findViewById(android.R.id.content);
        if (content != null) {
            content.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_AUTO);
            content.setVisibility(View.VISIBLE);
        }
    }

    private void toggleLoginMode() {
        passwordMode = !passwordMode;
        pendingCodeContext = null;
        codeInput.setVisibility(View.GONE);
        verifyButton.setVisibility(View.GONE);
        resendButton.setVisibility(View.GONE);
        passwordInput.setVisibility(passwordMode ? View.VISIBLE : View.GONE);
        primaryAction.setText(passwordMode ? "Sign in" : "Send login code");
        modeToggle.setText(passwordMode ? "Use email code instead" : "Use password instead");
        signInStatus.setText("");
    }

    private void submitCredentials() {
        AuthProbe.PendingLogin pending = OrbitPlaybackService.pendingLogin();
        if (pending == null) {
            signInStatus.setText("Sign-in session is not ready yet.");
            return;
        }
        String id = emailInput.getText().toString().trim();
        if (id.isEmpty()) {
            signInStatus.setText("Enter your email or username.");
            return;
        }
        String locale = Locale.getDefault().toLanguageTag();
        pendingCodeContext = null;
        codeInput.setVisibility(View.GONE);
        verifyButton.setVisibility(View.GONE);
        resendButton.setVisibility(View.GONE);
        signInStatus.setText("Contacting Spotify…");

        HostLogin5.Callback callback = new HostLogin5.Callback() {
            @Override public void onResult(HostLogin5.Result result) {
                runOnUiThread(() -> handleLogin5Result(result));
            }

            @Override public void onError(Throwable error) {
                runOnUiThread(() -> signInStatus.setText("Sign-in error: " + error.getMessage()));
            }
        };

        if (passwordMode) {
            String password = passwordInput.getText().toString();
            if (password.isEmpty()) {
                signInStatus.setText("Enter your password.");
                return;
            }
            pending.login5.startPasswordLogin(id, password, locale, callback);
        } else {
            pending.login5.startEmailOtp(id, locale, callback);
        }
    }

    private void handleLogin5Result(HostLogin5.Result result) {
        if (isDestroyed() || isFinishing()) return;
        Log.i(TAG, "Login5 result: " + result.kind + " — " + result.message);
        switch (result.kind) {
            case SUCCESS:
                signInStatus.setText("Signed in as " + result.username + ". Starting Spatch…");
                OrbitPlaybackService.completeSignIn(result.username, result.authBlob, result.accessToken);
                break;
            case CODE_REQUIRED:
                pendingCodeContext = result.codeContext;
                codeInput.setText("");
                codeInput.setVisibility(View.VISIBLE);
                verifyButton.setVisibility(View.VISIBLE);
                resendButton.setVisibility(View.VISIBLE);
                signInStatus.setText(result.message);
                break;
            default:
                signInStatus.setText(result.message);
                break;
        }
    }

    private void submitOtpCode() {
        AuthProbe.PendingLogin pending = OrbitPlaybackService.pendingLogin();
        byte[] ctx = pendingCodeContext;
        String code = codeInput.getText().toString().trim();
        if (pending == null || ctx == null || code.isEmpty()) {
            signInStatus.setText("Enter the verification code first.");
            return;
        }
        signInStatus.setText("Verifying code…");
        new Thread(() -> {
            try {
                String error = pending.login5.submitCode(ctx, code);
                if (error != null) runOnUiThread(() -> signInStatus.setText(error));
            } catch (Throwable error) {
                runOnUiThread(() -> signInStatus.setText("Code submission failed: " + error.getMessage()));
            }
        }, "Orbit login5 code").start();
    }

    private void resendOtpCode() {
        AuthProbe.PendingLogin pending = OrbitPlaybackService.pendingLogin();
        byte[] ctx = pendingCodeContext;
        if (pending == null || ctx == null) return;
        signInStatus.setText("Resending code…");
        new Thread(() -> {
            try {
                String error = pending.login5.resendCode(ctx);
                runOnUiThread(() -> signInStatus.setText(error != null ? error : "Code resent."));
            } catch (Throwable error) {
                runOnUiThread(() -> signInStatus.setText("Resend failed: " + error.getMessage()));
            }
        }, "Orbit login5 resend").start();
    }

    private void requestNotificationPermissionIfNeeded() {
        if (Build.VERSION.SDK_INT >= 33
                && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS}, REQ_NOTIFICATIONS);
        }
    }

    private void handleLaunchIntent(Intent intent) {
        if (intent != null && intent.getBooleanExtra("signout", false)) {
            unmountSpatchUi();
            signInBox.setVisibility(View.GONE);
            status.setVisibility(View.VISIBLE);
            status.setText("Signing out…");
            OrbitPlaybackService.signOut(this);
            return;
        }

        if (intent != null && intent.getBooleanExtra("teardown", false)) {
            uiReady = false;
            signInBox.setVisibility(View.GONE);
            status.setVisibility(View.VISIBLE);
            status.setText("Shutting down Orbit…");
            OrbitPlaybackService.shutdown(this);
            return;
        }

        if (intent != null && intent.getBooleanExtra("probe", false)) {
            signInBox.setVisibility(View.GONE);
            status.setVisibility(View.VISIBLE);
            status.setText("Starting Orbit…");
            new Thread(this::runOfflineProbe, "Orbit bootstrap").start();
            return;
        }

        String deviceId = intent == null ? null : intent.getStringExtra("deviceId");
        String playUri = intent == null ? null : intent.getStringExtra("play");
        boolean explicitUi = intent != null && intent.hasExtra("ui");
        boolean ui = explicitUi ? intent.getBooleanExtra("ui", false) : (playUri == null || playUri.isEmpty());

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

        if (OrbitPlaybackService.needsSignIn()) {
            showSignInView(OrbitPlaybackService.lastMessage());
            return;
        }

        if (OrbitPlaybackService.isBooting()) {
            status.setText("Starting Orbit…");
            return;
        }

        status.setText("Starting Orbit…");
        OrbitPlaybackService.startBoot(this, deviceId, playUri, ui);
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

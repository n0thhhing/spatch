package spatch;

import android.content.SharedPreferences;
import android.os.Build;
import android.os.VibrationEffect;
import android.os.Vibrator;
import android.view.HapticFeedbackConstants;
import android.view.View;

/**
 * Composed effects for linear motors such as Pixel's. A composition with one unsupported primitive plays nothing,
 * so older or simpler phones get the matching system constant instead.
 */
final class Haptics {
    static final int TAP = 0, DETENT = 1, ON = 2, OFF = 3, NEXT = 4, PREVIOUS = 5, LIFT = 6, LIKE = 7, REFRESH = 8;

    static void play(View view, SharedPreferences prefs, int kind) {
        play(view, prefs, kind, 1f);
    }

    /** `level` scales the effect from 0 to 1, on top of the strength setting. */
    static void play(View view, SharedPreferences prefs, int kind, float level) {
        if (!prefs.getBoolean("haptics", true)) return;
        if (Build.VERSION.SDK_INT >= 31 && compose(view, kind, level * strength(prefs))) return;
        view.performHapticFeedback(fallback(kind));
    }

    private static float strength(SharedPreferences prefs) {
        return new float[]{.5f, .75f, 1f}[Math.max(0, Math.min(2, prefs.getInt("haptic_strength", 1)))];
    }

    private static int fallback(int kind) {
        if (kind == LIFT) return HapticFeedbackConstants.LONG_PRESS;
        if (kind == NEXT || kind == PREVIOUS) return HapticFeedbackConstants.VIRTUAL_KEY;
        return HapticFeedbackConstants.CLOCK_TICK;
    }

    @android.annotation.TargetApi(31)
    private static boolean compose(View view, int kind, float s) {
        Vibrator vibrator = view.getContext().getSystemService(Vibrator.class);
        if (vibrator == null) return false;
        final int click = VibrationEffect.Composition.PRIMITIVE_CLICK, tick = VibrationEffect.Composition.PRIMITIVE_TICK,
            low = VibrationEffect.Composition.PRIMITIVE_LOW_TICK, rise = VibrationEffect.Composition.PRIMITIVE_QUICK_RISE,
            thud = VibrationEffect.Composition.PRIMITIVE_THUD;
        if (!vibrator.areAllPrimitivesSupported(click, tick, low, rise, thud)) return false;
        VibrationEffect.Composition c = VibrationEffect.startComposition();
        switch (kind) {
            case DETENT: c.addPrimitive(low, s); break;
            case ON: c.addPrimitive(rise, .35f * s).addPrimitive(click, .8f * s); break;
            case OFF: c.addPrimitive(tick, .7f * s); break;
            case NEXT: c.addPrimitive(tick, .5f * s).addPrimitive(click, s, 45); break;
            case PREVIOUS: c.addPrimitive(click, s).addPrimitive(tick, .5f * s, 45); break;
            case LIFT: c.addPrimitive(rise, .6f * s).addPrimitive(click, s); break;
            case LIKE: c.addPrimitive(click, .6f * s).addPrimitive(thud, s, 70); break;
            case REFRESH: c.addPrimitive(rise, .8f * s).addPrimitive(tick, s, 30); break;
            default: c.addPrimitive(click, .55f * s);
        }
        try {
            // Marked as touch feedback so the system's own vibration settings still apply.
            if (Build.VERSION.SDK_INT >= 33)
                vibrator.vibrate(c.compose(), android.os.VibrationAttributes.createForUsage(android.os.VibrationAttributes.USAGE_TOUCH));
            else
                vibrator.vibrate(c.compose(), new android.media.AudioAttributes.Builder()
                    .setUsage(android.media.AudioAttributes.USAGE_ASSISTANCE_SONIFICATION).build());
        } catch (SecurityException e) {
            return false; // no VIBRATE permission in this package
        }
        return true;
    }
}

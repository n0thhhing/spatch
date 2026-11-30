package spatch;

import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.view.View;
import android.view.ViewGroup;
import java.io.File;
import java.io.FileOutputStream;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.GraphicsMode;
import org.robolectric.shadows.ShadowLooper;
import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(manifest = Config.NONE, sdk = 35, qualifiers = "w412dp-h820dp-mdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
public class ListeningStatsTest {
    @Test public void songsPlayedForThirtySecondsAreCountedAndShown() throws Exception {
        PreviewActivity activity = Robolectric.buildActivity(PreviewActivity.class).setup().visible().get();
        ShadowLooper.idleMainLooper();
        SpatchUi ui = (SpatchUi) ((ViewGroup) activity.findViewById(android.R.id.content)).getChildAt(0);
        // The preview's demo player is already playing its first song. The log lives in the native library, which
        // other tests in this run share, so only what changes from here is checked.
        int before = Integer.parseInt(stats()[3]);
        ShadowLooper.idleMainLooper(20, java.util.concurrent.TimeUnit.SECONDS);
        assertEquals("Twenty seconds is not a play yet", before, Integer.parseInt(stats()[3]));
        ShadowLooper.idleMainLooper(15, java.util.concurrent.TimeUnit.SECONDS);
        assertEquals("Thirty seconds is", before + 1, Integer.parseInt(stats()[3]));
        ui.command(PlayerScreen.NEXT, 0, "");
        SpatchUi.COMMANDS.submit(() -> {}).get();
        ShadowLooper.idleMainLooper(40, java.util.concurrent.TimeUnit.SECONDS);
        String[] stats = stats();
        assertEquals("The next song counts too", before + 2, Integer.parseInt(stats[3]));
        ui.prefs.edit().putBoolean("play_log", false).apply();
        ui.command(PlayerScreen.NEXT, 0, "");
        SpatchUi.COMMANDS.submit(() -> {}).get();
        ShadowLooper.idleMainLooper(40, java.util.concurrent.TimeUnit.SECONDS);
        assertEquals("With the play log off nothing is noted", before + 2, Integer.parseInt(stats()[3]));
        ui.prefs.edit().putBoolean("play_log", true).apply();
        Reflect.call(ui, "goFromLink", new Class<?>[]{int.class}, SpatchUi.STATS);
        ShadowLooper.idleMainLooper();
        SpatchUi.DATA.submit(() -> {}).get();
        ShadowLooper.idleMainLooper(2, java.util.concurrent.TimeUnit.SECONDS);
        assertNotNull("The page lists the songs on repeat", text(ui, "On repeat"));
        assertNotNull(text(ui, "Top artists"));
        assertNotNull("The clock shows when the listening happened", text(ui, "When you listen"));
        Bitmap shot = Bitmap.createBitmap(ui.getWidth(), ui.getHeight(), Bitmap.Config.ARGB_8888);
        ui.draw(new Canvas(shot));
        File file = new File("build/reports/preview/listening.png");
        file.getParentFile().mkdirs();
        try (FileOutputStream out = new FileOutputStream(file)) { assertTrue(shot.compress(Bitmap.CompressFormat.PNG, 100, out)); }
        android.widget.ScrollView scroll = (android.widget.ScrollView) Reflect.get(ui, "pageScroll");
        scroll.scrollTo(0, text(ui, "When you listen").getTop());
        ShadowLooper.idleMainLooper(2, java.util.concurrent.TimeUnit.SECONDS);
        shot.eraseColor(0);
        ui.draw(new Canvas(shot));
        try (FileOutputStream out = new FileOutputStream(new File("build/reports/preview/listening-clock.png"))) { assertTrue(shot.compress(Bitmap.CompressFormat.PNG, 100, out)); }
        // Robolectric runs frame callbacks back to back while idling, which would race through the timed cards, so
        // the checks below come straight after each step.
        ui.prefs.edit().putBoolean("reduce_motion", true).apply();
        int pageAccess = ui.getChildAt(0).getImportantForAccessibility();
        text(ui, "Play your week").performClick();
        View story = ui.getChildAt(ui.getChildCount() - 1);
        assertEquals("Screen readers stay inside the story", View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS, ui.getChildAt(0).getImportantForAccessibility());
        assertEquals("The story opens over everything", "WeekStory", story.getClass().getSimpleName());
        assertNotNull(text(story, "Your week,"));
        // A quick tap on the right moves on.
        long down = android.os.SystemClock.uptimeMillis();
        android.view.MotionEvent press = android.view.MotionEvent.obtain(down, down, android.view.MotionEvent.ACTION_DOWN, story.getWidth() * .8f, story.getHeight() / 2f, 0);
        story.dispatchTouchEvent(press);
        android.view.MotionEvent lift = android.view.MotionEvent.obtain(down, down + 60, android.view.MotionEvent.ACTION_UP, story.getWidth() * .8f, story.getHeight() / 2f, 0);
        story.dispatchTouchEvent(lift);
        assertNotNull("A tap moves on to the minutes", text(story, "You listened for"));
        story.measure(View.MeasureSpec.makeMeasureSpec(ui.getWidth(), View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(ui.getHeight(), View.MeasureSpec.EXACTLY));
        story.layout(0, 0, ui.getWidth(), ui.getHeight());
        shot.eraseColor(0);
        ui.draw(new Canvas(shot));
        try (FileOutputStream out = new FileOutputStream(new File("build/reports/preview/week-story.png"))) { assertTrue(shot.compress(Bitmap.CompressFormat.PNG, 100, out)); }
        // The backdrop must stay opaque frame after frame, or the page shows through the story.
        Bitmap frames = Bitmap.createBitmap(story.getWidth(), story.getHeight(), Bitmap.Config.ARGB_8888);
        story.draw(new Canvas(frames));
        int first = frames.getPixel(4, story.getHeight() - 4);
        frames.eraseColor(0);
        story.draw(new Canvas(frames));
        assertEquals("The second frame looks like the first", first, frames.getPixel(4, story.getHeight() - 4));
        assertEquals(0xff, first >>> 24);
        Bitmap week = (Bitmap) Reflect.call(story, "weekCard", new Class<?>[0]);
        assertEquals(LyricCard.WIDTH, week.getWidth());
        try (FileOutputStream out = new FileOutputStream(new File("build/reports/preview/week-card.png"))) { assertTrue(week.compress(Bitmap.CompressFormat.PNG, 100, out)); }
        Reflect.call(ui, "back", new Class<?>[0]);
        ShadowLooper.idleMainLooper(1, java.util.concurrent.TimeUnit.SECONDS);
        assertNull("Back closes it", story.getParent());
        assertEquals("and gives screen readers the page back", pageAccess, ui.getChildAt(0).getImportantForAccessibility());
        activity.finish();
    }

    private static String[] stats() throws Exception {
        SpatchUi.DATA.submit(() -> {}).get();
        return PackedStrings.unpackStrings(SpatchUi.nativePlayStats(System.currentTimeMillis(), 0));
    }

    private static String texts(View v) {
        if (v instanceof android.widget.TextView) return ((android.widget.TextView) v).getText() + "|";
        StringBuilder b = new StringBuilder();
        if (v instanceof ViewGroup) for (int i = 0; i < ((ViewGroup) v).getChildCount(); i++) b.append(texts(((ViewGroup) v).getChildAt(i)));
        return b.toString();
    }

    private static View text(View view, String label) {
        if (view instanceof android.widget.TextView && label.contentEquals(((android.widget.TextView) view).getText())) return view;
        if (view instanceof ViewGroup) for (int i = 0; i < ((ViewGroup) view).getChildCount(); i++) {
            View found = text(((ViewGroup) view).getChildAt(i), label);
            if (found != null) return found;
        }
        return null;
    }
}

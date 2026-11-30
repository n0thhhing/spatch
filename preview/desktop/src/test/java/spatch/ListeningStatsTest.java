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
        activity.finish();
    }

    private static String[] stats() throws Exception {
        SpatchUi.DATA.submit(() -> {}).get();
        return PackedStrings.unpackStrings(SpatchUi.nativePlayStats(System.currentTimeMillis(), 0));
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

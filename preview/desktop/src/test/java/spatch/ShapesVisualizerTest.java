package spatch;

import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.view.View;
import android.view.ViewGroup;
import java.io.File;
import java.io.FileOutputStream;
import java.time.Duration;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.GraphicsMode;
import org.robolectric.shadows.ShadowLooper;
import org.robolectric.shadows.ShadowSystemClock;
import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(manifest = Config.NONE, sdk = 35, qualifiers = "w412dp-h820dp-xxhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
public class ShapesVisualizerTest {
    @Test public void shapesHoldStillWithoutAudioAndDrawOnTheGpu() throws Exception {
        PreviewActivity activity = Robolectric.buildActivity(PreviewActivity.class).setup().visible().get();
        ShadowLooper.idleMainLooper();
        SpatchUi ui = (SpatchUi) ((ViewGroup) activity.findViewById(android.R.id.content)).getChildAt(0);
        ui.prefs.edit().clear().putBoolean("audio", false).putInt("viz", 4).apply();
        String[] state = {"999", "spotify:track:test", "Song", "Artist", "Album", "demo:0", "true",
            "false", "0", "120000", "240000", "Test", "", "", "", "false", "true", "true", "", ""};
        Reflect.call(ui, "applyPlayer", new Class<?>[]{String[].class}, (Object) state);
        Reflect.call(ui, "openPlayer", new Class<?>[]{boolean.class}, false);
        View disc = (View) Reflect.get(ui, "disc");
        int size = 1000;
        disc.measure(View.MeasureSpec.makeMeasureSpec(size, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(size, View.MeasureSpec.EXACTLY));
        disc.layout(0, 0, size, size);
        Bitmap bitmap = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888);
        Canvas canvas = new Canvas(bitmap);
        assertTrue("Rust supplies the morph outlines", ((float[][]) Reflect.get(disc, "morphs")).length > 1);
        int first = -1;
        for (int i = 0; i < 400; i++) {
            ShadowSystemClock.advanceBy(Duration.ofMillis(16));
            bitmap.eraseColor(0xff202428);
            disc.draw(canvas);
            if (i == 20) first = (Integer) Reflect.get(disc, "morphTo");
            if (i % 100 == 99) save(bitmap, "shapes-" + i / 100);
        }
        assertEquals("Without music to read, a song keeps its one shape", first, (int) (Integer) Reflect.get(disc, "morphTo"));
        // The GPU pass; Robolectric's Skia runs the shader in software once the canvas claims to be hardware.
        Canvas hardware = new Canvas(bitmap) { @Override public boolean isHardwareAccelerated() { return true; } };
        Bitmap art = Bitmap.createBitmap(64, 64, Bitmap.Config.ARGB_8888);
        art.eraseColor(0xffe0a030);
        bitmap.eraseColor(0xff202428);
        assertEquals(Boolean.TRUE, Reflect.call(disc, "shapeCoverGpu", new Class<?>[]{Canvas.class, Bitmap.class, float.class, float.class, float.class}, hardware, art, 1f, size / 2f, size / 2f));
        save(bitmap, "shapes-gpu");
        assertEquals("The centre shows the artwork", 0xffe0a030, bitmap.getPixel(size / 2, size / 2));
        assertEquals("Far corners stay clear", 0xff202428, bitmap.getPixel(4, 4));
        activity.finish();
    }

    @Test public void eachSongIsJudgedAgainstItself() {
        // Same loudness as the song so far, same balance: the in-between family.
        assertEquals(3, ArtworkViews.shapeMood(.3f, .3f, .3f, .3f, .3f, .3f));
        // A breakdown, well under the song's own level, even in a loud song.
        assertEquals(0, ArtworkViews.shapeMood(.4f, .7f, .4f, .7f, .4f, .7f));
        // A drop that leans on the low end.
        assertEquals(1, ArtworkViews.shapeMood(.45f, .3f, .7f, .3f, .3f, .3f));
        // A bright chorus: the top rises against the rest.
        assertEquals(2, ArtworkViews.shapeMood(.35f, .3f, .3f, .3f, .55f, .3f));
        // A quiet song isn't stuck on calm: only quieter than itself counts.
        assertEquals(3, ArtworkViews.shapeMood(.08f, .08f, .08f, .08f, .08f, .08f));
    }

    @Test public void livelyBarsLeanOnChange() {
        // A band holding steady at its own peak settles well below a band that just jumped.
        float steady = ArtworkViews.lively(.6f, .6f, .6f), hit = ArtworkViews.lively(.6f, .2f, .6f);
        assertTrue(steady + " < " + hit, hit > steady + .5f);
        // A quiet band (the treble, say) gets its full height when it peaks for itself.
        assertTrue(ArtworkViews.lively(.15f, .05f, .15f) > .9f);
        // Quiet moments sink: half its peak shows at a quarter or less.
        assertTrue(ArtworkViews.lively(.3f, .3f, .6f) <= .25f);
    }

    private static void save(Bitmap bitmap, String name) throws Exception {
        File file = new File("build/reports/preview/" + name + ".png");
        file.getParentFile().mkdirs();
        try (FileOutputStream out = new FileOutputStream(file)) { assertTrue(bitmap.compress(Bitmap.CompressFormat.PNG, 100, out)); }
    }
}

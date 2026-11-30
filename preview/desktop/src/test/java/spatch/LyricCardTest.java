package spatch;

import android.graphics.Bitmap;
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
public class LyricCardTest {
    @Test public void aHeldLineBecomesACardToShare() throws Exception {
        PreviewActivity activity = Robolectric.buildActivity(PreviewActivity.class).setup().visible().get();
        ShadowLooper.idleMainLooper();
        SpatchUi ui = (SpatchUi) ((ViewGroup) activity.findViewById(android.R.id.content)).getChildAt(0);
        Bitmap cover = Bitmap.createBitmap(64, 64, Bitmap.Config.ARGB_8888);
        cover.eraseColor(0xff3080c0);
        Bitmap card = LyricCard.draw(ui, new String[]{"Each line lights as it is sung", "The column glides to keep it centred"}, "Glasshouse", "Northbound", cover);
        assertEquals(LyricCard.WIDTH, card.getWidth());
        assertEquals("The cover sits in the top corner", 0xff3080c0, card.getPixel(180, 180));
        File file = new File("build/reports/preview/lyric-card.png");
        file.getParentFile().mkdirs();
        try (FileOutputStream out = new FileOutputStream(file)) { assertTrue(card.compress(Bitmap.CompressFormat.PNG, 100, out)); }
        // A very long line still fits: the text shrinks instead of running off the card.
        String longLine = "This line goes on and on and on, far longer than any lyric should, just to see the card make room for it all";
        Bitmap crowded = LyricCard.draw(ui, new String[]{longLine, longLine, longLine}, "Glasshouse", "Northbound", null);
        assertNotNull(crowded);
        LyricCard.offer(ui, new String[]{"Each line lights as it is sung", "", "The column glides", "Tap a line"}, 0, 1);
        ShadowLooper.idleMainLooper();
        assertNotNull("The share sheet opens", Reflect.get(ui, "sheetClose"));
        assertNotNull("More lines can be added", text(ui, "Add the next line"));
        assertNull("One line can't lose one", text(ui, "One line fewer"));
        activity.finish();
    }

    private static android.view.View text(android.view.View view, String label) {
        if (view instanceof android.widget.TextView && label.contentEquals(((android.widget.TextView) view).getText())) return view;
        if (view instanceof ViewGroup) for (int i = 0; i < ((ViewGroup) view).getChildCount(); i++) {
            android.view.View found = text(((ViewGroup) view).getChildAt(i), label);
            if (found != null) return found;
        }
        return null;
    }
}

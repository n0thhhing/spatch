package spatch;

import android.view.View;
import android.view.ViewGroup;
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
public class QueueClearTest {
    @Test public void clearQueueTakesOutOnlyTheSongsYouAdded() throws Exception {
        PreviewActivity activity = Robolectric.buildActivity(PreviewActivity.class).setup().visible().get();
        ShadowLooper.idleMainLooper();
        SpatchUi ui = (SpatchUi) ((ViewGroup) activity.findViewById(android.R.id.content)).getChildAt(0);
        int listOwn = ui.upcoming.size();
        assertNull("Nothing queued yet, so no Clear", text(ui, "Clear queue"));
        assertTrue(SpatchUi.playerCommand(PlayerScreen.QUEUE_ADD, 0, "spotify:preview:3"));
        assertTrue(SpatchUi.playerCommand(PlayerScreen.QUEUE_NEXT, 0, "spotify:preview:5"));
        settle(ui);
        assertEquals(listOwn + 2, ui.upcoming.size());
        Reflect.call(ui.playerScreen, "openQueue", new Class<?>[0]);
        ShadowLooper.idleMainLooper();
        View clear = text(ui, "Clear queue");
        assertNotNull("Queued songs bring the Clear button", clear);
        clear.performClick();
        SpatchUi.COMMANDS.submit(() -> {}).get();
        settle(ui);
        assertEquals("The list's own songs stay", listOwn, ui.upcoming.size());
        for (MediaEntry e : ui.upcoming) assertFalse(e.queued);
        activity.finish();
    }

    private static void settle(SpatchUi ui) throws Exception {
        for (int i = 0; i < 5; i++) { ShadowLooper.idleMainLooper(100, java.util.concurrent.TimeUnit.MILLISECONDS); SpatchUi.COMMANDS.submit(() -> {}).get(); }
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

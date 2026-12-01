package spatch;

import android.app.Activity;
import android.content.Intent;
import android.os.Parcelable;
import java.util.ArrayList;
import java.util.List;

/**
 * Spotify's own multi-account switching, driven from Spatch's screen. A patcher edit hands over Spotify's account
 * switcher (S_AccountSwitcher, see refs/notes/symbols.md) when Spotify builds it; Spatch lists the saved accounts
 * from it and gives the chosen one to Spotify's switching screen, which signs in with the credentials it stored. No
 * credentials pass through Spatch.
 */
public final class AccountSwitcher {
    private AccountSwitcher() {}

    private static volatile Object switcher;

    /** Patcher hook: the end of Spotify's account switcher constructor. */
    public static void captured(Object instance) {
        switcher = instance;
    }

    static final class Account {
        final String username, name, image;
        final long lastUsed;

        Account(String username, String name, String image, long lastUsed) {
            this.username = username;
            this.name = name;
            this.image = image;
            this.lastUsed = lastUsed;
        }
    }

    /**
     * The accounts saved on this phone, most recently used first; empty if Spotify's switcher isn't reachable, has
     * none, or doesn't answer within five seconds. Blocks, so call it off the main thread.
     */
    static List<Account> accounts() {
        List<Account> out = new ArrayList<>();
        Object s = switcher;
        if (s == null) return out;
        try {
            Object single = s.getClass().getMethod("S_AccountSwitcher.savedAccounts").invoke(s);
            // RxJava's Single, by reflection so builds without Spotify's classes (the preview) still compile.
            Object timed = single.getClass().getMethod("timeout", long.class, java.util.concurrent.TimeUnit.class).invoke(single, 5L, java.util.concurrent.TimeUnit.SECONDS);
            Object result = timed.getClass().getMethod("blockingGet").invoke(timed);
            if (!(result instanceof List)) return out;
            for (Object profile : (List<?>) result) {
                String username = text(profile, "S_SavedAccount.username");
                if (username.isEmpty()) continue;
                // Which of the two strings is the photo isn't named in the obfuscated build: the web address is.
                String b = text(profile, "S_SavedAccount.nameOrPhoto1"), c = text(profile, "S_SavedAccount.nameOrPhoto2");
                boolean bIsImage = b.startsWith("http");
                String image = bIsImage ? b : c.startsWith("http") ? c : "";
                String name = bIsImage ? c : b;
                Object used = field(profile, "S_SavedAccount.lastUsed");
                out.add(new Account(username, name.isEmpty() || name.startsWith("http") ? username : name, image, used instanceof Long ? (Long) used : 0L));
            }
        } catch (ReflectiveOperationException | RuntimeException failed) {
            android.util.Log.w("SpatchUi", "Couldn't read the saved accounts", failed);
        }
        out.sort((x, y) -> Long.compare(y.lastUsed, x.lastUsed));
        return out;
    }

    /**
     * Hands `username` to Spotify's switching screen, the way Spotify's own switcher does (p.dv.a): it signs in with the
     * stored credentials and restarts the app as that account. False if the screen couldn't be started.
     */
    static boolean switchTo(Activity activity, String username) {
        try {
            Class<?> action = Class.forName("p.S_AccountSwitchAction", true, AccountSwitcher.class.getClassLoader());
            Object switchAction = action.getConstructor(String.class, String.class, String.class).newInstance(username, null, "spatch");
            Intent intent = new Intent()
                .setClassName(activity, "com.spotify.accountswitching.switcheruiimpl.AccountSwitcherActivity")
                .putExtra("account_switch_action", (Parcelable) switchAction)
                .setFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TASK);
            activity.startActivity(intent);
            return true;
        } catch (ReflectiveOperationException | RuntimeException failed) {
            android.util.Log.w("SpatchUi", "Couldn't start Spotify's account switch", failed);
            return false;
        }
    }

    private static Object field(Object owner, String name) throws ReflectiveOperationException {
        java.lang.reflect.Field f = owner.getClass().getDeclaredField(name);
        f.setAccessible(true);
        return f.get(owner);
    }

    private static String text(Object owner, String name) throws ReflectiveOperationException {
        Object value = field(owner, name);
        return value instanceof String ? (String) value : "";
    }
}

package com.spotify.localfiles.mediastore;

import android.content.Context;

public final class LocalFileSyncMigrator {
    public LocalFileSyncMigrator(Context context) {}

    public String copyFile(String source, String title, String artist, String album, int duration,
            String displayName, String relativePath) {
        // The fixture owns one private file and never imports into shared storage.
        return null;
    }
}

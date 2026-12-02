package com.spotify.offline;

import com.spotify.esperanto.esperanto.Transport;
import java.util.Collections;
import java.util.List;

public final class NativeOfflinePluginRegistry {
    public List<Entry> getEntries() { return Collections.emptyList(); }

    public static final class Entry {
        private final byte[] metadata;
        private final Transport transport;

        public Entry(byte[] metadata, Transport transport) {
            this.metadata = metadata;
            this.transport = transport;
        }

        public byte[] getSerializedPluginMetadata() { return metadata; }
        public Transport getTransport() { return transport; }
    }
}

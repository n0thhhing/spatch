package com.spotify.offline;

import com.spotify.esperanto.esperanto.Transport;
import java.util.List;

// Read by the core through getEntries() and the Entry getters when the full scope is built.
public final class NativeOfflinePluginRegistry {
    private final List<Entry> entries;

    public static final class Entry {
        private final byte[] serializedPluginMetadata;
        private final Transport transport;

        public Entry(byte[] serializedPluginMetadata, Transport transport) {
            this.serializedPluginMetadata = serializedPluginMetadata;
            this.transport = transport;
        }

        public byte[] getSerializedPluginMetadata() { return serializedPluginMetadata; }

        public Transport getTransport() { return transport; }
    }

    public NativeOfflinePluginRegistry(List<Entry> entries) { this.entries = entries; }

    public List<Entry> getEntries() { return entries; }
}

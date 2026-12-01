package com.spotify.eventsender.api;

public interface EventPersistedCallback {
    void invoke(int result);
    void destroy();
}

package com.spotify.connectivity;

// The core maps its connection-type ints to these constants by value.
public enum ConnectionType {
    NONE(0),
    MOBILE_GPRS(1),
    MOBILE_EDGE(2),
    WLAN(5),
    ETHERNET(6),
    OTHER(8);

    private final int value;

    ConnectionType(int value) { this.value = value; }

    public static ConnectionType connectionTypeOfValue(int value) {
        for (ConnectionType type : values()) if (type.value == value) return type;
        return null;
    }

    public int getValue() { return value; }
}

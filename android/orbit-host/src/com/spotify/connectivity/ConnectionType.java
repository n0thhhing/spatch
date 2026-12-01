package com.spotify.connectivity;

public enum ConnectionType {
    UNKNOWN(-1), NONE(0), MOBILE_GPRS(1), MOBILE_EDGE(2), MOBILE_3G(3), MOBILE_4G(4),
    WLAN(5), ETHERNET(6), MOBILE_5G(7), OTHER(8);

    private final int value;

    ConnectionType(int value) {
        this.value = value;
    }

    public int getValue() {
        return value;
    }

    public static ConnectionType connectionTypeOfValue(int value) {
        for (ConnectionType type : values()) {
            if (type.value == value) return type;
        }
        return UNKNOWN;
    }
}

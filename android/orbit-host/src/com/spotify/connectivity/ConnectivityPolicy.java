package com.spotify.connectivity;

// The core maps its policy ints to these constants by value.
public enum ConnectivityPolicy {
    DISALLOW_ALL(0),
    ALLOW_ALL(1),
    ALLOW_NON_PERSISTENT_CONNECTIONS(2);

    private final int value;

    ConnectivityPolicy(int value) { this.value = value; }

    public static ConnectivityPolicy connectivityPolicyOfValue(int value) {
        for (ConnectivityPolicy policy : values()) if (policy.value == value) return policy;
        return null;
    }

    public int getValue() { return value; }
}

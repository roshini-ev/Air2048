package com.air2048.gesture;

public record HandPoint(double x, double y, double z) {
    public HandPoint(double x, double y) {
        this(x, y, 0.0);
    }
}

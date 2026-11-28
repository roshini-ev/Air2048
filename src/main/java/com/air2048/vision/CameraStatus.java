package com.air2048.vision;

public enum CameraStatus {
    OFF("Off"),
    LOADING("Loading"),
    READY("Ready"),
    UNAVAILABLE("Camera unavailable");

    private final String label;

    CameraStatus(String label) {
        this.label = label;
    }

    public String label() {
        return label;
    }
}

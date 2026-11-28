package com.air2048.model;

public record GameSettings(
        GameMode mode,
        double pinchThreshold,
        double cursorSmoothing,
        boolean openHandSwipe,
        boolean mirrorCamera
) {
    public static final GameSettings DEFAULTS = new GameSettings(
            GameMode.SWIPE,
            0.055,
            0.35,
            true,
            true
    );

    public GameSettings clamped() {
        return new GameSettings(
                mode == null ? GameMode.SWIPE : mode,
                Math.min(0.12, Math.max(0.025, pinchThreshold)),
                Math.min(0.85, Math.max(0.10, cursorSmoothing)),
                openHandSwipe,
                mirrorCamera
        );
    }

    public GameSettings withMode(GameMode nextMode) {
        return new GameSettings(nextMode, pinchThreshold, cursorSmoothing, openHandSwipe, mirrorCamera).clamped();
    }

    public GameSettings withPinchThreshold(double nextThreshold) {
        return new GameSettings(mode, nextThreshold, cursorSmoothing, openHandSwipe, mirrorCamera).clamped();
    }

    public GameSettings withCursorSmoothing(double nextSmoothing) {
        return new GameSettings(mode, pinchThreshold, nextSmoothing, openHandSwipe, mirrorCamera).clamped();
    }

    public GameSettings withOpenHandSwipe(boolean enabled) {
        return new GameSettings(mode, pinchThreshold, cursorSmoothing, enabled, mirrorCamera).clamped();
    }

    public GameSettings withMirrorCamera(boolean mirrored) {
        return new GameSettings(mode, pinchThreshold, cursorSmoothing, openHandSwipe, mirrored).clamped();
    }
}

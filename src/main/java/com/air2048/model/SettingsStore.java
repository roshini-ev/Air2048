package com.air2048.model;

import java.util.prefs.Preferences;

public final class SettingsStore {
    private static final String NODE_NAME = "com/air2048/desktop";
    private static final String KEY_BEST_SCORE = "bestScore";
    private static final String KEY_MODE = "mode";
    private static final String KEY_PINCH_THRESHOLD = "pinchThreshold";
    private static final String KEY_CURSOR_SMOOTHING = "cursorSmoothing";
    private static final String KEY_OPEN_HAND_SWIPE = "openHandSwipe";
    private static final String KEY_MIRROR_CAMERA = "mirrorCamera";

    private final Preferences prefs;

    public SettingsStore() {
        this(Preferences.userRoot().node(NODE_NAME));
    }

    public SettingsStore(Preferences prefs) {
        this.prefs = prefs;
    }

    public int loadBestScore() {
        return Math.max(0, prefs.getInt(KEY_BEST_SCORE, 0));
    }

    public void saveBestScore(int bestScore) {
        prefs.putInt(KEY_BEST_SCORE, Math.max(0, bestScore));
    }

    public GameSettings loadSettings() {
        String modeRaw = prefs.get(KEY_MODE, GameSettings.DEFAULTS.mode().name());
        GameMode mode;
        try {
            mode = GameMode.valueOf(modeRaw);
        } catch (IllegalArgumentException ex) {
            mode = GameMode.SWIPE;
        }
        double pinchThreshold = prefs.getDouble(KEY_PINCH_THRESHOLD, GameSettings.DEFAULTS.pinchThreshold());
        double cursorSmoothing = prefs.getDouble(KEY_CURSOR_SMOOTHING, GameSettings.DEFAULTS.cursorSmoothing());
        boolean openHandSwipe = prefs.getBoolean(KEY_OPEN_HAND_SWIPE, GameSettings.DEFAULTS.openHandSwipe());
        boolean mirrorCamera = prefs.getBoolean(KEY_MIRROR_CAMERA, GameSettings.DEFAULTS.mirrorCamera());
        return new GameSettings(mode, pinchThreshold, cursorSmoothing, openHandSwipe, mirrorCamera).clamped();
    }

    public void saveSettings(GameSettings settings) {
        GameSettings safe = settings.clamped();
        prefs.put(KEY_MODE, safe.mode().name());
        prefs.putDouble(KEY_PINCH_THRESHOLD, safe.pinchThreshold());
        prefs.putDouble(KEY_CURSOR_SMOOTHING, safe.cursorSmoothing());
        prefs.putBoolean(KEY_OPEN_HAND_SWIPE, safe.openHandSwipe());
        prefs.putBoolean(KEY_MIRROR_CAMERA, safe.mirrorCamera());
    }
}

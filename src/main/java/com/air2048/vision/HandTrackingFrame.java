package com.air2048.vision;

import com.air2048.gesture.HandPoint;
import java.util.List;

public record HandTrackingFrame(
        byte[] bgraPixels,
        int width,
        int height,
        boolean hasNewPreview,
        boolean hasHand,
        List<HandPoint> landmarks,
        double pinchDistance,
        int captureFps,
        long captureTimestampNs,
        double inferenceMs
) {}

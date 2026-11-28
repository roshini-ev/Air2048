package com.air2048.vision;

import java.util.ArrayList;
import java.util.List;

/**
 * Generates the 2016 SSD anchor centers matching MediaPipe's 192x192 palm detector
 * (strides [8, 16, 16, 16], 2 anchors at stride 8 and 6 anchors at stride 16).
 */
public final class PalmAnchors {
    public static final int INPUT_SIZE = 192;
    public static final int EXPECTED_ANCHOR_COUNT = 2016;

    private static final int[] STRIDES = {8, 16, 16, 16};
    private static final double ANCHOR_OFFSET_X = 0.5;
    private static final double ANCHOR_OFFSET_Y = 0.5;

    public record Anchor(double xCenter, double yCenter) {}

    private PalmAnchors() {}

    public static List<Anchor> generate() {
        List<Anchor> anchors = new ArrayList<>(EXPECTED_ANCHOR_COUNT);
        int layerId = 0;

        while (layerId < STRIDES.length) {
            int stride = STRIDES[layerId];
            int sameStrideCount = 0;
            while (layerId + sameStrideCount < STRIDES.length
                    && STRIDES[layerId + sameStrideCount] == stride) {
                sameStrideCount++;
            }

            // 2 anchors per layer per grid cell (aspect ratio 1.0 + interpolated scale)
            int anchorsPerCell = sameStrideCount * 2;
            int gridSize = (int) Math.ceil((double) INPUT_SIZE / stride);

            for (int y = 0; y < gridSize; y++) {
                double yCenter = (y + ANCHOR_OFFSET_Y) / gridSize;
                for (int x = 0; x < gridSize; x++) {
                    double xCenter = (x + ANCHOR_OFFSET_X) / gridSize;
                    for (int a = 0; a < anchorsPerCell; a++) {
                        anchors.add(new Anchor(xCenter, yCenter));
                    }
                }
            }

            layerId += sameStrideCount;
        }

        return List.copyOf(anchors);
    }
}

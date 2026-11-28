package com.air2048.ui;

import com.air2048.gesture.GestureState;
import javafx.scene.canvas.Canvas;
import javafx.scene.canvas.GraphicsContext;
import javafx.scene.paint.Color;

public final class HandCursorOverlay extends Canvas {
    public HandCursorOverlay() {
        setMouseTransparent(true);
        setManaged(false);
    }

    public void render(
            boolean active,
            boolean hasHand,
            double cursorX,
            double cursorY,
            double anchorX,
            double anchorY,
            double pinchDistance,
            double pinchThreshold,
            GestureState state
    ) {
        GraphicsContext gc = getGraphicsContext2D();
        double w = getWidth();
        double h = getHeight();
        gc.clearRect(0, 0, w, h);

        if (!active || !hasHand) {
            return;
        }

        if (state == GestureState.DRAGGING) {
            gc.setFill(Color.rgb(76, 140, 74, 0.16));
            gc.fillOval(anchorX - 5, anchorY - 5, 10, 10);

            gc.save();
            gc.setLineDashes(5, 4);
            gc.setLineWidth(2);
            gc.setStroke(Color.rgb(76, 140, 74, 0.72));
            gc.strokeLine(anchorX, anchorY, cursorX, cursorY);
            gc.restore();
        }

        double closeness = Double.isFinite(pinchDistance)
                ? Math.max(0.0, Math.min(1.0, 1.0 - (pinchDistance - pinchThreshold) / (pinchThreshold * 2.0)))
                : 0.0;

        boolean pinchActive = state == GestureState.PINCHING || state == GestureState.DRAGGING;
        boolean released = state == GestureState.RELEASED;

        double baseRadius = pinchActive ? 11.0 : (released ? 17.0 : 15.0 - closeness * 3.0);
        Color strokeColor = pinchActive
                ? Color.rgb(76, 140, 74, 0.90)
                : (released ? Color.rgb(180, 120, 60, 0.75) : Color.rgb(119, 110, 101, 0.78));
        Color fillColor = pinchActive
                ? Color.rgb(76, 140, 74, 0.18)
                : Color.rgb(119, 110, 101, 0.10);

        gc.setFill(fillColor);
        gc.fillOval(cursorX - baseRadius, cursorY - baseRadius, baseRadius * 2, baseRadius * 2);

        gc.setStroke(strokeColor);
        gc.setLineWidth(pinchActive ? 2.4 : 1.8);
        gc.strokeOval(cursorX - baseRadius, cursorY - baseRadius, baseRadius * 2, baseRadius * 2);

        double dotR = pinchActive ? 3.5 : 2.8;
        gc.setFill(strokeColor);
        gc.fillOval(cursorX - dotR, cursorY - dotR, dotR * 2, dotR * 2);
    }
}

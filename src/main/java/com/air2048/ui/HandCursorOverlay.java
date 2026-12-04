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
            gc.setFill(Color.rgb(90, 216, 106, 0.22));
            gc.fillOval(anchorX - 5, anchorY - 5, 10, 10);

            gc.save();
            gc.setLineDashes(5, 4);
            gc.setLineWidth(2.2);
            gc.setStroke(Color.rgb(90, 216, 106, 0.85));
            gc.strokeLine(anchorX, anchorY, cursorX, cursorY);
            gc.restore();
        }

        double closeness = Double.isFinite(pinchDistance)
                ? Math.max(0.0, Math.min(1.0, 1.0 - (pinchDistance - pinchThreshold) / (pinchThreshold * 2.0)))
                : 0.0;

        boolean pinchActive = state == GestureState.PINCHING || state == GestureState.DRAGGING;
        boolean released = state == GestureState.RELEASED;

        double baseRadius = pinchActive ? 11.5 : (released ? 17.5 : 15.5 - closeness * 3.0);
        Color strokeColor = pinchActive
                ? Color.rgb(90, 216, 106, 0.95)
                : (released ? Color.rgb(245, 185, 66, 0.90) : Color.rgb(255, 255, 255, 0.90));
        Color fillColor = pinchActive
                ? Color.rgb(90, 216, 106, 0.22)
                : Color.rgb(255, 255, 255, 0.12);

        gc.setFill(fillColor);
        gc.fillOval(cursorX - baseRadius, cursorY - baseRadius, baseRadius * 2, baseRadius * 2);

        // Dark outer halo ensures cursor legibility over bright camera backgrounds
        gc.setStroke(Color.rgb(0, 0, 0, 0.45));
        gc.setLineWidth(pinchActive ? 4.0 : 3.4);
        gc.strokeOval(cursorX - baseRadius, cursorY - baseRadius, baseRadius * 2, baseRadius * 2);

        gc.setStroke(strokeColor);
        gc.setLineWidth(pinchActive ? 2.4 : 1.9);
        gc.strokeOval(cursorX - baseRadius, cursorY - baseRadius, baseRadius * 2, baseRadius * 2);

        double dotR = pinchActive ? 3.5 : 2.8;
        gc.setFill(strokeColor);
        gc.fillOval(cursorX - dotR, cursorY - dotR, dotR * 2, dotR * 2);
    }
}

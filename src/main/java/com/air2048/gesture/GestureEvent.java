package com.air2048.gesture;

import com.air2048.model.Direction;

public sealed interface GestureEvent
        permits GestureEvent.PinchStart,
                GestureEvent.DragStart,
                GestureEvent.DragMove,
                GestureEvent.Swipe,
                GestureEvent.Release {

    record PinchStart(double x, double y) implements GestureEvent {}

    record DragStart(double anchorX, double anchorY, double x, double y, double dx, double dy)
            implements GestureEvent {}

    record DragMove(double anchorX, double anchorY, double x, double y, double dx, double dy)
            implements GestureEvent {}

    record Swipe(Direction direction, String source) implements GestureEvent {}

    record Release(
            boolean wasDragging,
            double anchorX,
            double anchorY,
            double x,
            double y,
            double dx,
            double dy,
            boolean swipeTriggered
    ) implements GestureEvent {}
}

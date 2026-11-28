package com.air2048;

import static org.junit.jupiter.api.Assertions.*;

import com.air2048.gesture.GestureController;
import com.air2048.gesture.GestureEvent;
import com.air2048.gesture.GestureState;
import com.air2048.gesture.HandPoint;
import com.air2048.model.Direction;
import com.air2048.model.GameMode;
import org.junit.jupiter.api.Test;

class GestureControllerTest {

    @Test
    void pinchDistanceAndSmoothingWork() {
        double dist = GestureController.computePinchDistance(
                new HandPoint(0.5, 0.5),
                new HandPoint(0.53, 0.54)
        );
        assertEquals(0.05, dist, 1e-6);

        HandPoint p1 = GestureController.smoothCursor(null, 100, 200, 0.5);
        assertEquals(100, p1.x(), 1e-6);
        HandPoint p2 = GestureController.smoothCursor(p1, 200, 200, 0.5);
        assertEquals(150, p2.x(), 1e-6);
    }

    @Test
    void stateMachineTransitionsAndPreventsMultipleSwipesPerPinch() {
        GestureController ctrl = new GestureController(GameMode.SWIPE, 0.055, false);
        ctrl.setThresholds(12.0, 60.0, 100L);

        var r = ctrl.step(true, 200, 200, 0.03, 10);
        assertEquals(GestureState.IDLE, r.state());

        r = ctrl.step(true, 200, 200, 0.03, 30);
        assertEquals(GestureState.PINCHING, r.state());

        r = ctrl.step(true, 220, 200, 0.03, 50);
        assertEquals(GestureState.DRAGGING, r.state());
        assertFalse(r.events().stream().anyMatch(e -> e instanceof GestureEvent.Swipe));

        r = ctrl.step(true, 280, 202, 0.03, 70);
        var swipes = r.events().stream()
                .filter(e -> e instanceof GestureEvent.Swipe)
                .map(e -> (GestureEvent.Swipe) e)
                .toList();
        assertEquals(1, swipes.size());
        assertEquals(Direction.RIGHT, swipes.get(0).direction());

        // Further dragging within same pinch fires no extra swipe
        r = ctrl.step(true, 390, 200, 0.03, 90);
        assertFalse(r.events().stream().anyMatch(e -> e instanceof GestureEvent.Swipe));

        // Release
        ctrl.step(true, 390, 200, 0.12, 110);
        r = ctrl.step(true, 390, 200, 0.12, 130);
        assertEquals(GestureState.RELEASED, r.state());

        // Cooldown back to IDLE
        r = ctrl.step(true, 390, 200, 0.12, 260);
        assertEquals(GestureState.IDLE, r.state());
    }

    @Test
    void dragTargetResolutionHandlesBounds() {
        assertNull(GestureController.resolveDragTargetCell(1, 1, 10, 5, 100, 0.4));
        var target = GestureController.resolveDragTargetCell(1, 1, 60, 10, 100, 0.4);
        assertNotNull(target);
        assertEquals(1, target.row());
        assertEquals(2, target.col());
        assertFalse(target.outOfBounds());

        var oob = GestureController.resolveDragTargetCell(0, 0, -60, 0, 100, 0.4);
        assertNotNull(oob);
        assertTrue(oob.outOfBounds());
    }
}

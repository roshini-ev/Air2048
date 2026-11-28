package com.air2048.gesture;

import com.air2048.model.Direction;
import com.air2048.model.GameMode;
import com.air2048.model.GameState;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;

public final class GestureController {
    private GameMode mode = GameMode.SWIPE;
    private double pinchThreshold = 0.055;
    private double dragStartPx = 14.0;
    private double pinchSwipeDistancePx = 72.0;
    private boolean openHandSwipe = true;
    private double openSwipeDistancePx = 130.0;
    private double openSwipeVelocityPxPerSec = 580.0;
    private long openSwipeCooldownMs = 700L;
    private long releaseCooldownMs = 140L;
    private long handGraceMs = 120L;

    private GestureState state = GestureState.IDLE;
    private double anchorX = 0.0;
    private double anchorY = 0.0;
    private double dx = 0.0;
    private double dy = 0.0;
    private boolean swipeTriggered = false;
    private int pinchFrames = 0;
    private int releaseFrames = 0;
    private long releasedAtMs = 0L;
    private long handLostSinceMs = -1L;
    private long openSwipeCooldownUntilMs = 0L;

    private record MotionSample(double x, double y, long timestampMs) {}
    private final Deque<MotionSample> motionSamples = new ArrayDeque<>();

    public GestureController() {}

    public GestureController(GameMode mode, double pinchThreshold, boolean openHandSwipe) {
        this.mode = mode;
        this.pinchThreshold = pinchThreshold;
        this.openHandSwipe = openHandSwipe;
    }

    public void configure(GameMode mode, double pinchThreshold, boolean openHandSwipe) {
        this.mode = mode;
        this.pinchThreshold = pinchThreshold;
        this.openHandSwipe = openHandSwipe;
    }

    public void setThresholds(double dragStartPx, double pinchSwipeDistancePx, long releaseCooldownMs) {
        this.dragStartPx = dragStartPx;
        this.pinchSwipeDistancePx = pinchSwipeDistancePx;
        this.releaseCooldownMs = releaseCooldownMs;
    }

    public void reset() {
        state = GestureState.IDLE;
        anchorX = 0.0;
        anchorY = 0.0;
        dx = 0.0;
        dy = 0.0;
        swipeTriggered = false;
        pinchFrames = 0;
        releaseFrames = 0;
        releasedAtMs = 0L;
        handLostSinceMs = -1L;
        motionSamples.clear();
    }

    public GestureState state() {
        return state;
    }

    public double anchorX() {
        return anchorX;
    }

    public double anchorY() {
        return anchorY;
    }

    public StepResult step(boolean hasHand, double x, double y, double pinchDistance, long nowMs) {
        List<GestureEvent> events = new ArrayList<>(2);
        GestureState prevState = state;

        if (!hasHand) {
            if (handLostSinceMs < 0L) {
                handLostSinceMs = nowMs;
            }
            long lostDuration = nowMs - handLostSinceMs;

            if ((state == GestureState.PINCHING || state == GestureState.DRAGGING)
                    && lostDuration >= handGraceMs) {
                boolean wasDragging = state == GestureState.DRAGGING;
                state = GestureState.RELEASED;
                releasedAtMs = nowMs;
                pinchFrames = 0;
                releaseFrames = 0;
                motionSamples.clear();
                events.add(new GestureEvent.Release(
                        wasDragging, anchorX, anchorY, anchorX + dx, anchorY + dy, dx, dy, swipeTriggered));
            } else if (state == GestureState.RELEASED && nowMs - releasedAtMs >= releaseCooldownMs) {
                state = GestureState.IDLE;
                dx = 0.0;
                dy = 0.0;
                swipeTriggered = false;
            }

            return new StepResult(state, state != prevState, anchorX, anchorY, dx, dy, events);
        }

        handLostSinceMs = -1L;
        double engageThreshold = pinchThreshold;
        double releaseThreshold = pinchThreshold * 1.38;

        boolean belowEngage = pinchDistance <= engageThreshold;
        boolean aboveRelease = pinchDistance >= releaseThreshold;

        if (belowEngage) {
            pinchFrames++;
            releaseFrames = 0;
        } else if (aboveRelease) {
            releaseFrames++;
            pinchFrames = 0;
        } else {
            pinchFrames = 0;
            releaseFrames = 0;
        }

        switch (state) {
            case RELEASED -> {
                if (nowMs - releasedAtMs >= releaseCooldownMs && !belowEngage) {
                    state = GestureState.IDLE;
                    dx = 0.0;
                    dy = 0.0;
                    swipeTriggered = false;
                }
            }
            case IDLE -> {
                if (pinchFrames >= 2) {
                    state = GestureState.PINCHING;
                    anchorX = x;
                    anchorY = y;
                    dx = 0.0;
                    dy = 0.0;
                    swipeTriggered = false;
                    motionSamples.clear();
                    events.add(new GestureEvent.PinchStart(x, y));
                } else if (mode == GameMode.SWIPE && openHandSwipe && !belowEngage) {
                    motionSamples.addLast(new MotionSample(x, y, nowMs));
                    long cutoff = nowMs - 160L;
                    while (!motionSamples.isEmpty() && motionSamples.peekFirst().timestampMs() < cutoff) {
                        motionSamples.removeFirst();
                    }

                    if (nowMs >= openSwipeCooldownUntilMs && motionSamples.size() >= 2) {
                        MotionSample oldest = motionSamples.peekFirst();
                        double dtSec = (nowMs - oldest.timestampMs()) / 1000.0;
                        if (dtSec > 0.03) {
                            double moveDx = x - oldest.x();
                            double moveDy = y - oldest.y();
                            double dist = Math.hypot(moveDx, moveDy);
                            double speed = dist / dtSec;
                            if (dist >= openSwipeDistancePx && speed >= openSwipeVelocityPxPerSec) {
                                Direction direction = vectorToCardinalDirection(moveDx, moveDy);
                                openSwipeCooldownUntilMs = nowMs + openSwipeCooldownMs;
                                motionSamples.clear();
                                events.add(new GestureEvent.Swipe(direction, "Flick"));
                            }
                        }
                    }
                }
            }
            case PINCHING -> {
                dx = x - anchorX;
                dy = y - anchorY;
                if (releaseFrames >= 2) {
                    state = GestureState.RELEASED;
                    releasedAtMs = nowMs;
                    events.add(new GestureEvent.Release(false, anchorX, anchorY, x, y, dx, dy, false));
                } else if (Math.hypot(dx, dy) >= dragStartPx) {
                    state = GestureState.DRAGGING;
                    events.add(new GestureEvent.DragStart(anchorX, anchorY, x, y, dx, dy));
                }
            }
            case DRAGGING -> {
                dx = x - anchorX;
                dy = y - anchorY;
                if (releaseFrames >= 2) {
                    state = GestureState.RELEASED;
                    releasedAtMs = nowMs;
                    events.add(new GestureEvent.Release(
                            true, anchorX, anchorY, x, y, dx, dy, swipeTriggered));
                } else {
                    events.add(new GestureEvent.DragMove(anchorX, anchorY, x, y, dx, dy));
                    if (mode == GameMode.SWIPE
                            && !swipeTriggered
                            && Math.max(Math.abs(dx), Math.abs(dy)) >= pinchSwipeDistancePx) {
                        swipeTriggered = true;
                        Direction direction = vectorToCardinalDirection(dx, dy);
                        events.add(new GestureEvent.Swipe(direction, "Pinch Swipe"));
                    }
                }
            }
        }

        return new StepResult(state, state != prevState, anchorX, anchorY, dx, dy, events);
    }

    public static double computePinchDistance(HandPoint indexTip, HandPoint thumbTip) {
        if (indexTip == null || thumbTip == null) {
            return Double.POSITIVE_INFINITY;
        }
        return Math.hypot(indexTip.x() - thumbTip.x(), indexTip.y() - thumbTip.y());
    }

    public static double smoothingToAlpha(double smoothing) {
        double clamped = Math.min(0.85, Math.max(0.10, smoothing));
        return Math.max(0.18, 1.0 - clamped * 0.9);
    }

    public static HandPoint smoothCursor(HandPoint prev, double targetX, double targetY, double alpha) {
        if (prev == null) {
            return new HandPoint(targetX, targetY);
        }
        return new HandPoint(
                prev.x() + alpha * (targetX - prev.x()),
                prev.y() + alpha * (targetY - prev.y())
        );
    }

    public static Direction vectorToCardinalDirection(double dx, double dy) {
        if (Math.abs(dx) >= Math.abs(dy)) {
            return dx >= 0 ? Direction.RIGHT : Direction.LEFT;
        }
        return dy >= 0 ? Direction.DOWN : Direction.UP;
    }

    public static DragTarget resolveDragTargetCell(
            int fromRow,
            int fromCol,
            double dx,
            double dy,
            double cellStepPx,
            double thresholdRatio
    ) {
        if (cellStepPx <= 0) {
            return null;
        }
        double minDistance = Math.max(24.0, cellStepPx * thresholdRatio);
        if (Math.max(Math.abs(dx), Math.abs(dy)) < minDistance) {
            return null;
        }
        Direction dir = vectorToCardinalDirection(dx, dy);
        int targetRow = fromRow;
        int targetCol = fromCol;
        switch (dir) {
            case LEFT -> targetCol -= 1;
            case RIGHT -> targetCol += 1;
            case UP -> targetRow -= 1;
            case DOWN -> targetRow += 1;
        }
        boolean outOfBounds = targetRow < 0
                || targetRow >= GameState.GRID_SIZE
                || targetCol < 0
                || targetCol >= GameState.GRID_SIZE;
        return new DragTarget(targetRow, targetCol, dir, outOfBounds);
    }

    public record DragTarget(int row, int col, Direction direction, boolean outOfBounds) {}

    public record StepResult(
            GestureState state,
            boolean stateChanged,
            double anchorX,
            double anchorY,
            double dx,
            double dy,
            List<GestureEvent> events
    ) {}
}

package com.air2048.web;

import com.air2048.game.GameEngine;
import com.air2048.gesture.GestureController;
import com.air2048.gesture.GestureEvent;
import com.air2048.gesture.HandPoint;
import com.air2048.model.Direction;
import com.air2048.model.GameMode;
import com.air2048.model.GameState;
import com.air2048.model.Tile;
import java.util.List;
import org.teavm.jso.JSExport;

/**
 * TeaVM browser bridge exposing the core Java GameEngine and GestureController as ES module exports.
 */
public final class Air2048WebBridge {
    private static final GameEngine ENGINE = new GameEngine();
    private static final GestureController GESTURE = new GestureController();
    private static GameState currentState = ENGINE.createNewGame(0);

    private Air2048WebBridge() {}

    public static void main(String[] args) {
        // TeaVM entry point; methods are invoked via ES module @JSExport bindings.
    }

    @JSExport
    public static String initGame(int bestScore) {
        ENGINE.resetIdCounter(1);
        currentState = ENGINE.createNewGame(Math.max(0, bestScore));
        return serializeState(currentState);
    }

    @JSExport
    public static String getState() {
        return serializeState(currentState);
    }

    @JSExport
    public static String move(String directionName) {
        Direction dir = parseDirection(directionName);
        if (dir == null) {
            return serializeOutcome(new GameEngine.MoveOutcome(
                    currentState, false, 0, GameEngine.MoveAction.INVALID, "Invalid direction"));
        }
        GameEngine.MoveOutcome outcome = ENGINE.move(currentState, dir);
        currentState = outcome.state();
        return serializeOutcome(outcome);
    }

    @JSExport
    public static String pinchMove(int fromRow, int fromCol, int toRow, int toCol) {
        GameEngine.MoveOutcome outcome = ENGINE.applyPinchDragMove(currentState, fromRow, fromCol, toRow, toCol);
        currentState = outcome.state();
        return serializeOutcome(outcome);
    }

    @JSExport
    public static String validTargets(int row, int col) {
        List<GameEngine.AdjacentCandidate> list = ENGINE.getValidAdjacentTargets(currentState.board(), row, col);
        StringBuilder sb = new StringBuilder(160);
        sb.append('[');
        for (int i = 0; i < list.size(); i++) {
            if (i > 0) sb.append(',');
            GameEngine.AdjacentCandidate c = list.get(i);
            sb.append("{\"row\":").append(c.row())
                    .append(",\"col\":").append(c.col())
                    .append(",\"direction\":\"").append(c.direction().name()).append('"')
                    .append(",\"valid\":").append(c.valid())
                    .append(",\"action\":\"").append(c.action().name()).append("\"}");
        }
        sb.append(']');
        return sb.toString();
    }

    @JSExport
    public static String checkPinchTarget(int fromRow, int fromCol, int toRow, int toCol) {
        GameEngine.TargetCheck check = ENGINE.checkPinchDragTarget(currentState.board(), fromRow, fromCol, toRow, toCol);
        return "{\"valid\":" + check.valid()
                + ",\"action\":\"" + check.action().name()
                + "\",\"reason\":\"" + escapeJson(check.reason()) + "\"}";
    }

    @JSExport
    public static String undo() {
        currentState = ENGINE.undo(currentState);
        return serializeState(currentState);
    }

    @JSExport
    public static String continuePlaying() {
        currentState = ENGINE.continuePlaying(currentState);
        return serializeState(currentState);
    }

    @JSExport
    public static void configureGesture(String modeName, double pinchThreshold, boolean openHandSwipe) {
        GameMode mode = "PINCH_DRAG".equals(modeName) ? GameMode.PINCH_DRAG : GameMode.SWIPE;
        GESTURE.configure(mode, pinchThreshold, openHandSwipe);
    }

    @JSExport
    public static void setGestureThresholds(double dragStartPx, double pinchSwipeDistancePx, int releaseCooldownMs) {
        GESTURE.setThresholds(dragStartPx, pinchSwipeDistancePx, releaseCooldownMs);
    }

    @JSExport
    public static void resetGesture() {
        GESTURE.reset();
    }

    @JSExport
    public static String stepGesture(boolean hasHand, double x, double y, double pinchDistance, double nowMs) {
        double safePinch = Double.isFinite(pinchDistance) ? pinchDistance : Double.POSITIVE_INFINITY;
        GestureController.StepResult res = GESTURE.step(hasHand, x, y, safePinch, (long) nowMs);
        StringBuilder sb = new StringBuilder(256);
        sb.append("{\"state\":\"").append(res.state().name()).append('"')
                .append(",\"stateChanged\":").append(res.stateChanged())
                .append(",\"anchorX\":").append(res.anchorX())
                .append(",\"anchorY\":").append(res.anchorY())
                .append(",\"dx\":").append(res.dx())
                .append(",\"dy\":").append(res.dy())
                .append(",\"events\":[");
        List<GestureEvent> events = res.events();
        for (int i = 0; i < events.size(); i++) {
            if (i > 0) sb.append(',');
            appendEvent(sb, events.get(i));
        }
        sb.append("]}");
        return sb.toString();
    }

    @JSExport
    public static String resolveDragTarget(
            int fromRow,
            int fromCol,
            double dx,
            double dy,
            double cellStepPx,
            double thresholdRatio
    ) {
        GestureController.DragTarget t = GestureController.resolveDragTargetCell(
                fromRow, fromCol, dx, dy, cellStepPx, thresholdRatio);
        if (t == null) {
            return "null";
        }
        return "{\"row\":" + t.row()
                + ",\"col\":" + t.col()
                + ",\"direction\":\"" + t.direction().name()
                + "\",\"outOfBounds\":" + t.outOfBounds() + "}";
    }

    @JSExport
    public static String smoothCursor(
            double prevX,
            double prevY,
            boolean hasPrev,
            double targetX,
            double targetY,
            double smoothing
    ) {
        double alpha = GestureController.smoothingToAlpha(smoothing);
        HandPoint next = GestureController.smoothCursor(
                hasPrev ? new HandPoint(prevX, prevY) : null, targetX, targetY, alpha);
        return "{\"x\":" + next.x() + ",\"y\":" + next.y() + "}";
    }

    @JSExport
    public static double computePinchDistance(double x1, double y1, double x2, double y2) {
        return GestureController.computePinchDistance(new HandPoint(x1, y1), new HandPoint(x2, y2));
    }

    private static void appendEvent(StringBuilder sb, GestureEvent ev) {
        if (ev instanceof GestureEvent.PinchStart p) {
            sb.append("{\"type\":\"PinchStart\",\"x\":").append(p.x()).append(",\"y\":").append(p.y()).append('}');
        } else if (ev instanceof GestureEvent.DragStart ds) {
            sb.append("{\"type\":\"DragStart\",\"anchorX\":").append(ds.anchorX())
                    .append(",\"anchorY\":").append(ds.anchorY())
                    .append(",\"x\":").append(ds.x())
                    .append(",\"y\":").append(ds.y())
                    .append(",\"dx\":").append(ds.dx())
                    .append(",\"dy\":").append(ds.dy()).append('}');
        } else if (ev instanceof GestureEvent.DragMove dm) {
            sb.append("{\"type\":\"DragMove\",\"anchorX\":").append(dm.anchorX())
                    .append(",\"anchorY\":").append(dm.anchorY())
                    .append(",\"x\":").append(dm.x())
                    .append(",\"y\":").append(dm.y())
                    .append(",\"dx\":").append(dm.dx())
                    .append(",\"dy\":").append(dm.dy()).append('}');
        } else if (ev instanceof GestureEvent.Swipe sw) {
            sb.append("{\"type\":\"Swipe\",\"direction\":\"").append(sw.direction().name())
                    .append("\",\"source\":\"").append(escapeJson(sw.source())).append("\"}");
        } else if (ev instanceof GestureEvent.Release rel) {
            sb.append("{\"type\":\"Release\",\"wasDragging\":").append(rel.wasDragging())
                    .append(",\"anchorX\":").append(rel.anchorX())
                    .append(",\"anchorY\":").append(rel.anchorY())
                    .append(",\"x\":").append(rel.x())
                    .append(",\"y\":").append(rel.y())
                    .append(",\"dx\":").append(rel.dx())
                    .append(",\"dy\":").append(rel.dy())
                    .append(",\"swipeTriggered\":").append(rel.swipeTriggered()).append('}');
        }
    }

    private static String serializeOutcome(GameEngine.MoveOutcome outcome) {
        return "{\"moved\":" + outcome.moved()
                + ",\"scoreDelta\":" + outcome.scoreDelta()
                + ",\"action\":\"" + outcome.action().name()
                + "\",\"reason\":\"" + escapeJson(outcome.reason())
                + "\",\"state\":" + serializeState(outcome.state()) + "}";
    }

    private static String serializeState(GameState state) {
        StringBuilder sb = new StringBuilder(512);
        sb.append("{\"score\":").append(state.score())
                .append(",\"bestScore\":").append(state.bestScore())
                .append(",\"lastScoreDelta\":").append(state.lastScoreDelta())
                .append(",\"won\":").append(state.won())
                .append(",\"keepPlaying\":").append(state.keepPlaying())
                .append(",\"gameOver\":").append(state.gameOver())
                .append(",\"overlayBlocking\":").append(state.isOverlayBlocking())
                .append(",\"canUndo\":").append(state.canUndo())
                .append(",\"undoCount\":").append(state.undoCount())
                .append(",\"tiles\":[");

        List<GameState.PositionedTile> tiles = state.flattenedTiles();
        for (int i = 0; i < tiles.size(); i++) {
            if (i > 0) sb.append(',');
            GameState.PositionedTile pt = tiles.get(i);
            Tile t = pt.tile();
            sb.append("{\"id\":").append(t.id())
                    .append(",\"value\":").append(t.value())
                    .append(",\"isNew\":").append(t.isNew())
                    .append(",\"isMerged\":").append(t.isMerged())
                    .append(",\"row\":").append(pt.row())
                    .append(",\"col\":").append(pt.col()).append('}');
        }
        sb.append("]}");
        return sb.toString();
    }

    private static Direction parseDirection(String raw) {
        if (raw == null) return null;
        return switch (raw.toUpperCase()) {
            case "UP" -> Direction.UP;
            case "DOWN" -> Direction.DOWN;
            case "LEFT" -> Direction.LEFT;
            case "RIGHT" -> Direction.RIGHT;
            default -> null;
        };
    }

    private static String escapeJson(String input) {
        if (input == null) return "";
        StringBuilder sb = new StringBuilder(input.length());
        for (int i = 0; i < input.length(); i++) {
            char ch = input.charAt(i);
            switch (ch) {
                case '"' -> sb.append("\\\"");
                case '\\' -> sb.append("\\\\");
                case '\n' -> sb.append("\\n");
                case '\r' -> sb.append("\\r");
                case '\t' -> sb.append("\\t");
                default -> sb.append(ch);
            }
        }
        return sb.toString();
    }
}

package com.air2048;

import com.air2048.game.GameEngine;
import com.air2048.gesture.GestureController;
import com.air2048.gesture.GestureEvent;
import com.air2048.gesture.GestureState;
import com.air2048.gesture.HandPoint;
import com.air2048.model.Direction;
import com.air2048.model.GameMode;
import com.air2048.model.GameSettings;
import com.air2048.model.GameState;
import com.air2048.model.SettingsStore;
import com.air2048.ui.CameraPanelView;
import com.air2048.ui.GameBoardView;
import com.air2048.ui.GameHeaderView;
import com.air2048.ui.HandCursorOverlay;
import com.air2048.ui.ModeSelectorView;
import com.air2048.vision.CameraStatus;
import com.air2048.vision.HandTrackingFrame;
import com.air2048.vision.WebcamService;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
import javafx.application.Application;
import javafx.application.Platform;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.Scene;
import javafx.scene.control.ScrollPane;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;
import javafx.stage.Stage;

public final class Air2048App extends Application {
    private final GameEngine engine = new GameEngine();
    private final SettingsStore settingsStore = new SettingsStore();
    private final WebcamService webcamService = new WebcamService();

    private GameState gameState;
    private GameSettings settings;
    private GestureController gestureController;
    private CameraStatus cameraStatus = CameraStatus.OFF;

    private HandPoint smoothedCursor = null;
    private GameBoardView.CellCoord activeHandGrab = null;
    private String lastHoverKey = "";

    private final AtomicReference<HandTrackingFrame> latestFrameRef = new AtomicReference<>();
    private final AtomicBoolean frameUiScheduled = new AtomicBoolean(false);

    private GameHeaderView headerView;
    private GameBoardView boardView;
    private CameraPanelView cameraPanelView;
    private ModeSelectorView modeSelectorView;
    private HandCursorOverlay cursorOverlay;
    private Scene mainScene;

    @Override
    public void start(Stage stage) {
        this.settings = settingsStore.loadSettings();
        int bestScore = settingsStore.loadBestScore();
        this.gameState = engine.createNewGame(bestScore);
        this.gestureController = new GestureController(
                settings.mode(), settings.pinchThreshold(), settings.openHandSwipe());
        webcamService.setMirrorCamera(settings.mirrorCamera());

        headerView = new GameHeaderView(this::handleUndo, this::handleRestart);
        boardView = new GameBoardView(
                engine,
                dir -> handleSwipeMove(dir, null),
                this::handlePinchDragMove,
                this::handleContinuePlaying,
                this::handleRestart,
                this::handleUndo
        );
        cameraPanelView = new CameraPanelView(
                settings,
                this::enableCamera,
                this::disableCamera,
                this::onPinchThresholdChanged,
                this::onCursorSmoothingChanged,
                this::onMirrorCameraChanged
        );
        modeSelectorView = new ModeSelectorView(
                settings.mode(),
                settings.openHandSwipe(),
                this::onModeChanged,
                this::onOpenHandSwipeChanged
        );
        cursorOverlay = new HandCursorOverlay();

        VBox sideColumn = new VBox(12, cameraPanelView, modeSelectorView);
        sideColumn.setMinWidth(290);
        sideColumn.setPrefWidth(315);
        sideColumn.setMaxWidth(340);

        HBox workspace = new HBox(20, boardView, sideColumn);
        workspace.setAlignment(Pos.TOP_CENTER);
        HBox.setHgrow(sideColumn, Priority.SOMETIMES);

        VBox container = new VBox(12, headerView, workspace);
        container.setMaxWidth(820);
        container.setPadding(new Insets(12, 18, 16, 18));
        container.setAlignment(Pos.TOP_CENTER);

        StackPane centeringPane = new StackPane(container);
        centeringPane.setAlignment(Pos.TOP_CENTER);

        ScrollPane scrollPane = new ScrollPane(centeringPane);
        scrollPane.setFitToWidth(true);
        scrollPane.getStyleClass().add("app-scroll");

        StackPane root = new StackPane(scrollPane, cursorOverlay);
        cursorOverlay.widthProperty().bind(root.widthProperty());
        cursorOverlay.heightProperty().bind(root.heightProperty());

        mainScene = new Scene(root, 860, 690);
        var cssUrl = getClass().getResource("/styles/air2048.css");
        if (cssUrl != null) {
            mainScene.getStylesheets().add(cssUrl.toExternalForm());
        }

        mainScene.addEventFilter(KeyEvent.KEY_PRESSED, this::handleKeyPressed);

        syncAllViews();

        stage.setTitle("Air 2048");
        stage.setMinWidth(800);
        stage.setMinHeight(600);
        stage.setScene(mainScene);
        stage.show();
    }

    @Override
    public void stop() {
        webcamService.stop();
    }

    private void handleKeyPressed(KeyEvent e) {
        if (e.isControlDown() || e.isMetaDown()) {
            if (e.getCode() == KeyCode.Z) {
                e.consume();
                handleUndo();
            }
            return;
        }
        if (e.isAltDown()) {
            return;
        }

        switch (e.getCode()) {
            case LEFT, A -> {
                e.consume();
                handleSwipeMove(Direction.LEFT, null);
            }
            case RIGHT, D -> {
                e.consume();
                handleSwipeMove(Direction.RIGHT, null);
            }
            case UP, W -> {
                e.consume();
                handleSwipeMove(Direction.UP, null);
            }
            case DOWN, S -> {
                e.consume();
                handleSwipeMove(Direction.DOWN, null);
            }
            case Z -> {
                e.consume();
                handleUndo();
            }
            case R -> {
                e.consume();
                handleRestart();
            }
            default -> {
                // Ignore other keys
            }
        }
    }

    private void handleSwipeMove(Direction direction, String sourceLabel) {
        GameEngine.MoveOutcome outcome = engine.move(gameState, direction);
        if (!outcome.moved()) {
            return;
        }
        gameState = outcome.state();
        settingsStore.saveBestScore(gameState.bestScore());
        syncAllViews();
        if (sourceLabel != null) {
            boardView.showToast("Swiped " + direction.name() + " (" + sourceLabel + ")", "success");
        }
    }

    private void handlePinchDragMove(int fromRow, int fromCol, int toRow, int toCol) {
        GameEngine.MoveOutcome outcome = engine.applyPinchDragMove(gameState, fromRow, fromCol, toRow, toCol);
        if (!outcome.moved()) {
            boardView.showToast(outcome.reason(), "danger");
            return;
        }
        gameState = outcome.state();
        settingsStore.saveBestScore(gameState.bestScore());
        syncAllViews();
        if (outcome.action() == GameEngine.MoveAction.MERGE) {
            boardView.showToast("Merged! +" + outcome.scoreDelta(), "success");
        } else {
            boardView.showToast("Tile moved", "neutral");
        }
    }

    private void handleUndo() {
        if (!gameState.canUndo()) return;
        gameState = engine.undo(gameState);
        syncAllViews();
        boardView.showToast("Undid last move", "neutral");
    }

    private void handleRestart() {
        activeHandGrab = null;
        boardView.setHandDrag(null);
        boardView.setHoveredCell(null);
        gameState = engine.createNewGame(gameState.bestScore());
        syncAllViews();
        boardView.showToast("New game started", "neutral");
    }

    private void handleContinuePlaying() {
        gameState = engine.continuePlaying(gameState);
        syncAllViews();
    }

    private void onModeChanged(GameMode nextMode) {
        activeHandGrab = null;
        boardView.setHandDrag(null);
        boardView.setHoveredCell(null);
        gestureController.reset();
        cameraPanelView.setGestureState(GestureState.IDLE);
        settings = settings.withMode(nextMode);
        persistAndApplySettings();
        modeSelectorView.update(settings.mode(), settings.openHandSwipe());
        boardView.renderState(gameState, settings.mode());
    }

    private void onOpenHandSwipeChanged(boolean enabled) {
        settings = settings.withOpenHandSwipe(enabled);
        persistAndApplySettings();
        modeSelectorView.update(settings.mode(), settings.openHandSwipe());
    }

    private void onPinchThresholdChanged(double val) {
        settings = settings.withPinchThreshold(val);
        persistAndApplySettings();
    }

    private void onCursorSmoothingChanged(double val) {
        settings = settings.withCursorSmoothing(val);
        persistAndApplySettings();
    }

    private void onMirrorCameraChanged(boolean mirrored) {
        settings = settings.withMirrorCamera(mirrored);
        webcamService.setMirrorCamera(mirrored);
        persistAndApplySettings();
    }

    private void persistAndApplySettings() {
        settingsStore.saveSettings(settings);
        gestureController.configure(settings.mode(), settings.pinchThreshold(), settings.openHandSwipe());
    }

    private void enableCamera() {
        smoothedCursor = null;
        activeHandGrab = null;
        gestureController.reset();
        webcamService.start(
                (status, message) -> Platform.runLater(() -> {
                    cameraStatus = status;
                    cameraPanelView.setStatus(status, message);
                    if (status != CameraStatus.READY) {
                        cursorOverlay.render(false, false, 0, 0, 0, 0, Double.POSITIVE_INFINITY,
                                settings.pinchThreshold(), GestureState.IDLE);
                    }
                }),
                frame -> {
                    latestFrameRef.set(frame);
                    if (frameUiScheduled.compareAndSet(false, true)) {
                        Platform.runLater(this::processLatestCameraFrame);
                    }
                }
        );
    }

    private void disableCamera() {
        webcamService.stop();
        cameraStatus = CameraStatus.OFF;
        smoothedCursor = null;
        activeHandGrab = null;
        lastHoverKey = "";
        gestureController.reset();
        cameraPanelView.setStatus(CameraStatus.OFF, "");
        cameraPanelView.setGestureState(GestureState.IDLE);
        boardView.setHoveredCell(null);
        boardView.setHandDrag(null);
        cursorOverlay.render(false, false, 0, 0, 0, 0, Double.POSITIVE_INFINITY,
                settings.pinchThreshold(), GestureState.IDLE);
    }

    private void processLatestCameraFrame() {
        frameUiScheduled.set(false);
        HandTrackingFrame frame = latestFrameRef.getAndSet(null);
        if (frame == null || cameraStatus != CameraStatus.READY) {
            return;
        }

        cameraPanelView.renderFrame(frame, settings.pinchThreshold());

        double cursorX = smoothedCursor != null ? smoothedCursor.x() : 0.0;
        double cursorY = smoothedCursor != null ? smoothedCursor.y() : 0.0;

        if (frame.hasHand() && frame.landmarks().size() > 8 && mainScene != null) {
            HandPoint indexTip = frame.landmarks().get(8);
            double mappedX = mapComfortZone(indexTip.x());
            double mappedY = mapComfortZone(indexTip.y());
            double targetX = mappedX * mainScene.getWidth();
            double targetY = mappedY * mainScene.getHeight();

            double alpha = GestureController.smoothingToAlpha(settings.cursorSmoothing());
            smoothedCursor = GestureController.smoothCursor(smoothedCursor, targetX, targetY, alpha);
            cursorX = smoothedCursor.x();
            cursorY = smoothedCursor.y();
        }

        long nowMs = System.currentTimeMillis();
        GestureController.StepResult step = gestureController.step(
                frame.hasHand(), cursorX, cursorY, frame.pinchDistance(), nowMs);

        if (step.stateChanged()) {
            cameraPanelView.setGestureState(step.state());
        }

        cursorOverlay.render(
                true,
                frame.hasHand(),
                cursorX,
                cursorY,
                step.anchorX(),
                step.anchorY(),
                frame.pinchDistance(),
                settings.pinchThreshold(),
                step.state()
        );

        boolean blocked = gameState.isOverlayBlocking();
        if (settings.mode() == GameMode.PINCH_DRAG
                && step.state() == GestureState.IDLE
                && frame.hasHand()
                && !blocked) {
            GameBoardView.CellCoord hit = boardView.getCellAtScenePoint(cursorX, cursorY);
            boolean hasTile = hit != null && gameState.tileAt(hit.row(), hit.col()) != null;
            String key = hasTile ? hit.row() + "-" + hit.col() : "";
            if (!key.equals(lastHoverKey)) {
                lastHoverKey = key;
                boardView.setHoveredCell(hasTile ? hit : null);
            }
        } else if (!lastHoverKey.isEmpty()) {
            lastHoverKey = "";
            boardView.setHoveredCell(null);
        }

        for (GestureEvent ev : step.events()) {
            if (blocked) {
                activeHandGrab = null;
                boardView.setHandDrag(null);
                continue;
            }
            if (ev instanceof GestureEvent.Swipe swipe) {
                handleSwipeMove(swipe.direction(), swipe.source());
            } else if (ev instanceof GestureEvent.PinchStart pinch && settings.mode() == GameMode.PINCH_DRAG) {
                GameBoardView.CellCoord hit = boardView.getCellAtScenePoint(pinch.x(), pinch.y());
                if (hit != null && gameState.tileAt(hit.row(), hit.col()) != null) {
                    activeHandGrab = hit;
                    boardView.setHandDrag(new GameBoardView.DragPreview(hit.row(), hit.col(), 0, 0, null));
                } else {
                    activeHandGrab = null;
                }
            } else if (ev instanceof GestureEvent.DragMove move
                    && settings.mode() == GameMode.PINCH_DRAG
                    && activeHandGrab != null) {
                double limit = activeHandGrab.cellStepPx() * 1.05;
                double clampedDx = Math.max(-limit, Math.min(limit, move.dx()));
                double clampedDy = Math.max(-limit, Math.min(limit, move.dy()));
                GestureController.DragTarget target = GestureController.resolveDragTargetCell(
                        activeHandGrab.row(), activeHandGrab.col(),
                        move.dx(), move.dy(), activeHandGrab.cellStepPx(), 0.38);
                boardView.setHandDrag(new GameBoardView.DragPreview(
                        activeHandGrab.row(), activeHandGrab.col(), clampedDx, clampedDy, target));
            } else if (ev instanceof GestureEvent.Release rel) {
                if (settings.mode() == GameMode.PINCH_DRAG && activeHandGrab != null) {
                    GameBoardView.CellCoord grab = activeHandGrab;
                    activeHandGrab = null;
                    boardView.setHandDrag(null);
                    GestureController.DragTarget target = GestureController.resolveDragTargetCell(
                            grab.row(), grab.col(), rel.dx(), rel.dy(), grab.cellStepPx(), 0.38);
                    if (target != null) {
                        if (target.outOfBounds()) {
                            boardView.showToast("Out of bounds — drag toward an adjacent cell", "danger");
                        } else {
                            handlePinchDragMove(grab.row(), grab.col(), target.row(), target.col());
                        }
                    }
                }
            }
        }
    }

    private void syncAllViews() {
        headerView.update(
                gameState.score(),
                gameState.bestScore(),
                gameState.lastScoreDelta(),
                gameState.canUndo(),
                gameState.undoCount()
        );
        boardView.renderState(gameState, settings.mode());
        modeSelectorView.update(settings.mode(), settings.openHandSwipe());
    }

    private static double mapComfortZone(double normValue) {
        double margin = 0.09;
        double span = 1.0 - margin * 2.0;
        double scaled = (normValue - margin) / span;
        return Math.min(1.0, Math.max(0.0, scaled));
    }

    public static void main(String[] args) {
        launch(args);
    }
}

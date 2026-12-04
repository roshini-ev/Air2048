package com.air2048.ui;

import com.air2048.game.GameEngine;
import com.air2048.gesture.GestureController;
import com.air2048.model.Direction;
import com.air2048.model.GameMode;
import com.air2048.model.GameState;
import com.air2048.model.Tile;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Consumer;
import javafx.animation.PauseTransition;
import javafx.animation.ScaleTransition;
import javafx.animation.TranslateTransition;
import javafx.geometry.Bounds;
import javafx.geometry.Pos;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Pane;
import javafx.scene.layout.Region;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;
import javafx.util.Duration;

public final class GameBoardView extends VBox {
    private static final double GRID_GAP = 10.0;
    private static final double BOARD_INNER_SIZE = 416.0;
    private static final double CELL_SIZE = (BOARD_INNER_SIZE - 3 * GRID_GAP) / GameState.GRID_SIZE;
    private static final double CELL_STEP = CELL_SIZE + GRID_GAP;

    public record DragPreview(
            int fromRow,
            int fromCol,
            double dx,
            double dy,
            GestureController.DragTarget targetCell
    ) {}

    public record CellCoord(int row, int col, double cellStepPx) {}

    @FunctionalInterface
    public interface PinchDragMoveHandler {
        void onMove(int fromRow, int fromCol, int toRow, int toCol);
    }

    private final StackPane boardContainer = new StackPane();
    private final Pane gridBgPane = new Pane();
    private final Pane tileLayerPane = new Pane();
    private final StackPane gridRoot = new StackPane(gridBgPane, tileLayerPane);

    private final Region[][] bgCells = new Region[GameState.GRID_SIZE][GameState.GRID_SIZE];
    private final Map<Integer, StackPane> tileNodes = new HashMap<>();

    // Overlays
    private final VBox winOverlay = new VBox(10);
    private final VBox gameOverOverlay = new VBox(10);
    private final Button gameOverUndoBtn = new Button("Undo Last Move");
    private final Label feedbackPill = new Label();
    private PauseTransition toastTimer;

    private GameState currentState;
    private GameMode currentMode = GameMode.SWIPE;
    private CellCoord hoveredCell = null;
    private DragPreview handDrag = null;
    private DragPreview mouseDrag = null;
    private boolean draggingTileActive = false;

    private double mouseStartX;
    private double mouseStartY;
    private int mouseFromRow = -1;
    private int mouseFromCol = -1;
    private boolean mouseActive = false;

    private final GameEngine engine;
    private final Consumer<Direction> onSwipeMove;
    private final PinchDragMoveHandler onPinchDragMove;

    public GameBoardView(
            GameEngine engine,
            Consumer<Direction> onSwipeMove,
            PinchDragMoveHandler onPinchDragMove,
            Runnable onContinuePlaying,
            Runnable onRestart,
            Runnable onUndo
    ) {
        this.engine = engine;
        this.onSwipeMove = onSwipeMove;
        this.onPinchDragMove = onPinchDragMove;

        setAlignment(Pos.TOP_CENTER);
        setSpacing(10);
        setMaxSize(Region.USE_PREF_SIZE, Region.USE_PREF_SIZE);
        setPickOnBounds(false);

        gridBgPane.setPrefSize(BOARD_INNER_SIZE, BOARD_INNER_SIZE);
        gridBgPane.setMinSize(BOARD_INNER_SIZE, BOARD_INNER_SIZE);
        gridBgPane.setMaxSize(BOARD_INNER_SIZE, BOARD_INNER_SIZE);

        tileLayerPane.setPrefSize(BOARD_INNER_SIZE, BOARD_INNER_SIZE);
        tileLayerPane.setMinSize(BOARD_INNER_SIZE, BOARD_INNER_SIZE);
        tileLayerPane.setMaxSize(BOARD_INNER_SIZE, BOARD_INNER_SIZE);
        tileLayerPane.setMouseTransparent(true);

        for (int r = 0; r < GameState.GRID_SIZE; r++) {
            for (int c = 0; c < GameState.GRID_SIZE; c++) {
                Region cell = new Region();
                cell.getStyleClass().add("grid-cell");
                cell.setPrefSize(CELL_SIZE, CELL_SIZE);
                cell.setLayoutX(c * CELL_STEP);
                cell.setLayoutY(r * CELL_STEP);
                bgCells[r][c] = cell;
                gridBgPane.getChildren().add(cell);
            }
        }

        gridRoot.setPrefSize(BOARD_INNER_SIZE, BOARD_INNER_SIZE);
        gridRoot.setMinSize(BOARD_INNER_SIZE, BOARD_INNER_SIZE);
        gridRoot.setMaxSize(BOARD_INNER_SIZE, BOARD_INNER_SIZE);

        buildWinOverlay(onContinuePlaying, onRestart);
        buildGameOverOverlay(onUndo, onRestart);

        boardContainer.getStyleClass().add("board-container");
        boardContainer.setPrefSize(BOARD_INNER_SIZE + 24, BOARD_INNER_SIZE + 24);
        boardContainer.setMinSize(BOARD_INNER_SIZE + 24, BOARD_INNER_SIZE + 24);
        boardContainer.setMaxSize(BOARD_INNER_SIZE + 24, BOARD_INNER_SIZE + 24);
        boardContainer.getChildren().addAll(gridRoot, winOverlay, gameOverOverlay);

        feedbackPill.getStyleClass().add("feedback-pill");
        feedbackPill.setText("Classic 2048: Swipe with your hand or press Arrow keys / WASD.");

        setupMouseHandlers();
        getChildren().addAll(boardContainer, feedbackPill);
    }

    private void buildWinOverlay(Runnable onContinuePlaying, Runnable onRestart) {
        Label title = new Label("You reached 2048!");
        title.getStyleClass().add("overlay-title");
        Label desc = new Label("Keep playing to reach higher tiles or start a new game.");
        desc.getStyleClass().add("overlay-desc");
        desc.setWrapText(true);

        Button contBtn = new Button("Continue");
        contBtn.getStyleClass().addAll("btn", "btn-primary");
        contBtn.setOnAction(e -> onContinuePlaying.run());

        Button newBtn = new Button("New Game");
        newBtn.getStyleClass().addAll("btn", "btn-secondary");
        newBtn.setOnAction(e -> onRestart.run());

        HBox actions = new HBox(10, contBtn, newBtn);
        actions.setAlignment(Pos.CENTER);

        VBox card = new VBox(12, title, desc, actions);
        card.getStyleClass().add("overlay-card");
        card.setAlignment(Pos.CENTER);

        winOverlay.getStyleClass().add("board-overlay");
        winOverlay.setAlignment(Pos.CENTER);
        winOverlay.getChildren().add(card);
        winOverlay.setVisible(false);
    }

    private void buildGameOverOverlay(Runnable onUndo, Runnable onRestart) {
        Label title = new Label("Game Over");
        title.getStyleClass().add("overlay-title");
        Label desc = new Label("No valid moves remain.");
        desc.getStyleClass().add("overlay-desc");
        desc.setWrapText(true);

        gameOverUndoBtn.getStyleClass().addAll("btn", "btn-secondary");
        gameOverUndoBtn.setOnAction(e -> onUndo.run());

        Button retryBtn = new Button("Try Again");
        retryBtn.getStyleClass().addAll("btn", "btn-primary");
        retryBtn.setOnAction(e -> onRestart.run());

        HBox actions = new HBox(10, gameOverUndoBtn, retryBtn);
        actions.setAlignment(Pos.CENTER);

        VBox card = new VBox(12, title, desc, actions);
        card.getStyleClass().add("overlay-card");
        card.setAlignment(Pos.CENTER);

        gameOverOverlay.getStyleClass().add("board-overlay");
        gameOverOverlay.setAlignment(Pos.CENTER);
        gameOverOverlay.getChildren().add(card);
        gameOverOverlay.setVisible(false);
    }

    private void setupMouseHandlers() {
        gridRoot.setOnMousePressed(e -> {
            if (currentState == null || currentState.isOverlayBlocking()) return;
            CellCoord hit = getCellAtScenePoint(e.getSceneX(), e.getSceneY());
            if (hit == null) return;
            if (currentMode == GameMode.PINCH_DRAG && currentState.tileAt(hit.row(), hit.col()) == null) {
                return;
            }
            mouseActive = true;
            mouseStartX = e.getSceneX();
            mouseStartY = e.getSceneY();
            mouseFromRow = hit.row();
            mouseFromCol = hit.col();

            if (currentMode == GameMode.PINCH_DRAG) {
                mouseDrag = new DragPreview(hit.row(), hit.col(), 0, 0, null);
                refreshInteractionHighlights();
            }
        });

        gridRoot.setOnMouseDragged(e -> {
            if (!mouseActive || currentMode != GameMode.PINCH_DRAG) return;
            double sceneDx = e.getSceneX() - mouseStartX;
            double sceneDy = e.getSceneY() - mouseStartY;
            Bounds bounds = gridRoot.localToScene(gridRoot.getBoundsInLocal());
            double sceneStep = (bounds != null && bounds.getWidth() > 0)
                    ? bounds.getWidth() / GameState.GRID_SIZE
                    : CELL_STEP;
            double scale = Math.max(0.2, sceneStep / CELL_STEP);
            double localDx = sceneDx / scale;
            double localDy = sceneDy / scale;
            double limit = CELL_STEP * 1.05;
            double clampedDx = Math.max(-limit, Math.min(limit, localDx));
            double clampedDy = Math.max(-limit, Math.min(limit, localDy));
            GestureController.DragTarget target = GestureController.resolveDragTargetCell(
                    mouseFromRow, mouseFromCol, sceneDx, sceneDy, sceneStep, 0.38);
            mouseDrag = new DragPreview(mouseFromRow, mouseFromCol, clampedDx, clampedDy, target);
            refreshInteractionHighlights();
        });

        gridRoot.setOnMouseReleased(e -> {
            if (!mouseActive) return;
            mouseActive = false;
            double dx = e.getSceneX() - mouseStartX;
            double dy = e.getSceneY() - mouseStartY;
            Bounds bounds = gridRoot.localToScene(gridRoot.getBoundsInLocal());
            double sceneStep = (bounds != null && bounds.getWidth() > 0)
                    ? bounds.getWidth() / GameState.GRID_SIZE
                    : CELL_STEP;

            if (currentMode == GameMode.PINCH_DRAG) {
                GestureController.DragTarget target = GestureController.resolveDragTargetCell(
                        mouseFromRow, mouseFromCol, dx, dy, sceneStep, 0.38);
                mouseDrag = null;
                refreshInteractionHighlights();
                if (target != null) {
                    if (target.outOfBounds()) {
                        showToast("Out of bounds — drag toward an adjacent cell", "danger");
                    } else {
                        onPinchDragMove.onMove(mouseFromRow, mouseFromCol, target.row(), target.col());
                    }
                }
            } else if (Math.max(Math.abs(dx), Math.abs(dy)) >= 36.0) {
                onSwipeMove.accept(GestureController.vectorToCardinalDirection(dx, dy));
            }
        });
    }

    public double getCellStepPx() {
        return CELL_STEP;
    }

    public CellCoord getCellAtScenePoint(double sceneX, double sceneY) {
        Bounds bounds = gridRoot.localToScene(gridRoot.getBoundsInLocal());
        if (bounds == null || !bounds.contains(sceneX, sceneY)) {
            return null;
        }
        int col = Math.min(GameState.GRID_SIZE - 1,
                Math.max(0, (int) Math.floor(((sceneX - bounds.getMinX()) / bounds.getWidth()) * GameState.GRID_SIZE)));
        int row = Math.min(GameState.GRID_SIZE - 1,
                Math.max(0, (int) Math.floor(((sceneY - bounds.getMinY()) / bounds.getHeight()) * GameState.GRID_SIZE)));
        return new CellCoord(row, col, bounds.getWidth() / GameState.GRID_SIZE);
    }

    public void setHoveredCell(CellCoord cell) {
        this.hoveredCell = cell;
        refreshInteractionHighlights();
    }

    public void setHandDrag(DragPreview preview) {
        this.handDrag = preview;
        refreshInteractionHighlights();
    }

    public void renderState(GameState state, GameMode mode) {
        this.currentState = state;
        this.currentMode = mode;

        boardContainer.getStyleClass().remove("board-container-custom");
        if (mode == GameMode.PINCH_DRAG) {
            boardContainer.getStyleClass().add("board-container-custom");
        }

        winOverlay.setVisible(state.won() && !state.keepPlaying());
        gameOverOverlay.setVisible(state.gameOver());
        gameOverUndoBtn.setVisible(state.canUndo());
        gameOverUndoBtn.setManaged(state.canUndo());

        List<GameState.PositionedTile> positioned = state.flattenedTiles();
        Set<Integer> liveIds = new HashSet<>();

        for (GameState.PositionedTile pt : positioned) {
            Tile tile = pt.tile();
            liveIds.add(tile.id());
            double targetX = pt.col() * CELL_STEP;
            double targetY = pt.row() * CELL_STEP;

            StackPane node = tileNodes.get(tile.id());
            if (node == null) {
                node = createTileNode(tile);
                node.setTranslateX(targetX);
                node.setTranslateY(targetY);
                tileNodes.put(tile.id(), node);
                tileLayerPane.getChildren().add(node);

                if (tile.isNew() || tile.isMerged()) {
                    ScaleTransition st = new ScaleTransition(Duration.millis(tile.isMerged() ? 120 : 110), node);
                    st.setFromX(tile.isMerged() ? 1.08 : 0.84);
                    st.setFromY(tile.isMerged() ? 1.08 : 0.84);
                    st.setToX(1.0);
                    st.setToY(1.0);
                    st.play();
                }
            } else {
                updateTileStyle(node, tile);
                if (Math.abs(node.getTranslateX() - targetX) > 0.5
                        || Math.abs(node.getTranslateY() - targetY) > 0.5) {
                    TranslateTransition tt = new TranslateTransition(Duration.millis(95), node);
                    tt.setToX(targetX);
                    tt.setToY(targetY);
                    tt.play();
                }
            }
        }

        tileNodes.entrySet().removeIf(entry -> {
            if (!liveIds.contains(entry.getKey())) {
                tileLayerPane.getChildren().remove(entry.getValue());
                return true;
            }
            return false;
        });

        refreshInteractionHighlights();
        if (toastTimer == null) {
            resetDefaultFeedback();
        }
    }

    public void showToast(String message, String tone) {
        if (toastTimer != null) {
            toastTimer.stop();
        }
        feedbackPill.getStyleClass().removeAll("feedback-success", "feedback-danger");
        if ("success".equals(tone)) {
            feedbackPill.getStyleClass().add("feedback-success");
        } else if ("danger".equals(tone)) {
            feedbackPill.getStyleClass().add("feedback-danger");
        }
        feedbackPill.setText(message);

        toastTimer = new PauseTransition(Duration.millis(1800));
        toastTimer.setOnFinished(ev -> {
            toastTimer = null;
            resetDefaultFeedback();
        });
        toastTimer.play();
    }

    private void resetDefaultFeedback() {
        feedbackPill.getStyleClass().removeAll("feedback-success", "feedback-danger");
        feedbackPill.setText(currentMode == GameMode.PINCH_DRAG
                ? "Custom Mode: Pinch or click a tile and drag 1 cell to move or merge."
                : "Classic 2048: Swipe with your hand or press Arrow keys / WASD.");
    }

    private void refreshInteractionHighlights() {
        if (currentState == null) return;
        DragPreview activeDrag = handDrag != null ? handDrag : mouseDrag;

        // Reset all background cells
        for (int r = 0; r < GameState.GRID_SIZE; r++) {
            for (int c = 0; c < GameState.GRID_SIZE; c++) {
                bgCells[r][c].getStyleClass().removeAll(
                        "grid-cell-candidate", "grid-cell-target-valid", "grid-cell-target-invalid");
            }
        }

        if (currentMode == GameMode.PINCH_DRAG && activeDrag != null) {
            for (GameEngine.AdjacentCandidate cand :
                    engine.getValidAdjacentTargets(currentState.board(), activeDrag.fromRow(), activeDrag.fromCol())) {
                if (cand.valid()) {
                    bgCells[cand.row()][cand.col()].getStyleClass().add("grid-cell-candidate");
                }
            }
            if (activeDrag.targetCell() != null && !activeDrag.targetCell().outOfBounds()) {
                int tr = activeDrag.targetCell().row();
                int tc = activeDrag.targetCell().col();
                GameEngine.TargetCheck check = engine.checkPinchDragTarget(
                        currentState.board(), activeDrag.fromRow(), activeDrag.fromCol(), tr, tc);
                bgCells[tr][tc].getStyleClass().add(
                        check.valid() ? "grid-cell-target-valid" : "grid-cell-target-invalid");
            }
        }

        boolean isDraggingNow = activeDrag != null;

        for (GameState.PositionedTile pt : currentState.flattenedTiles()) {
            StackPane node = tileNodes.get(pt.tile().id());
            if (node == null) continue;
            node.getStyleClass().removeAll("tile-hovered", "tile-selected");

            boolean isSelected = activeDrag != null
                    && activeDrag.fromRow() == pt.row()
                    && activeDrag.fromCol() == pt.col();
            boolean isHovered = activeDrag == null
                    && currentMode == GameMode.PINCH_DRAG
                    && hoveredCell != null
                    && hoveredCell.row() == pt.row()
                    && hoveredCell.col() == pt.col();

            double baseX = pt.col() * CELL_STEP;
            double baseY = pt.row() * CELL_STEP;

            if (isSelected) {
                node.getStyleClass().add("tile-selected");
                node.toFront();
                double scale = Math.max(0.2, gridRoot.getLocalToSceneTransform().getMxx());
                double dragOffsetX = (activeDrag == handDrag) ? activeDrag.dx() / scale : activeDrag.dx();
                double dragOffsetY = (activeDrag == handDrag) ? activeDrag.dy() / scale : activeDrag.dy();
                node.setTranslateX(baseX + dragOffsetX);
                node.setTranslateY(baseY + dragOffsetY);
            } else {
                if (isHovered) {
                    node.getStyleClass().add("tile-hovered");
                }
                if (draggingTileActive && !isDraggingNow) {
                    node.setTranslateX(baseX);
                    node.setTranslateY(baseY);
                }
            }
        }
        draggingTileActive = isDraggingNow;
    }

    private StackPane createTileNode(Tile tile) {
        Label valueLabel = new Label(String.valueOf(tile.value()));
        valueLabel.getStyleClass().add("tile-value");
        StackPane pane = new StackPane(valueLabel);
        pane.setPrefSize(CELL_SIZE, CELL_SIZE);
        pane.setMinSize(CELL_SIZE, CELL_SIZE);
        pane.setMaxSize(CELL_SIZE, CELL_SIZE);
        updateTileStyle(pane, tile);
        return pane;
    }

    private void updateTileStyle(StackPane pane, Tile tile) {
        pane.getStyleClass().setAll("tile-base", tileColorClass(tile.value()));
        Label label = (Label) pane.getChildren().get(0);
        label.setText(String.valueOf(tile.value()));
        String fontSize = tile.value() >= 1024 ? "24px" : (tile.value() >= 128 ? "30px" : "36px");
        label.setStyle("-fx-font-size: " + fontSize + ";");
    }

    private static String tileColorClass(int value) {
        return value > 2048 ? "tile-super" : "tile-" + value;
    }
}

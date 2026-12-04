package com.air2048.ui;

import com.air2048.gesture.GestureState;
import com.air2048.vision.CameraStatus;
import javafx.animation.FadeTransition;
import javafx.animation.ParallelTransition;
import javafx.animation.TranslateTransition;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.ToggleButton;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;
import javafx.util.Duration;

public final class GameHeaderView extends HBox {
    private final Label scoreValueLabel = new Label("0");
    private final Label bestValueLabel = new Label("0");
    private final Label scoreDeltaLabel = new Label();
    private final Button undoButton = new Button("Undo");
    private final Button restartButton = new Button("Restart");
    private final Button cameraButton = new Button("Camera Off");
    private final ToggleButton settingsButton = new ToggleButton("⚙");
    private final Label gestureBadge = new Label("IDLE");

    public GameHeaderView(
            Node modeSelectorNode,
            Runnable onUndo,
            Runnable onRestart,
            Runnable onToggleCamera,
            Runnable onToggleSettings
    ) {
        getStyleClass().add("ar-hud-bar");
        setAlignment(Pos.CENTER_LEFT);
        setSpacing(10);
        setPickOnBounds(false);

        Label title = new Label("Air 2048");
        title.getStyleClass().add("ar-brand-title");

        gestureBadge.getStyleClass().addAll("ar-gesture-chip", "state-idle");
        gestureBadge.setVisible(false);
        gestureBadge.setManaged(false);

        HBox leftGroup = new HBox(8, title, modeSelectorNode, gestureBadge);
        leftGroup.setAlignment(Pos.CENTER_LEFT);
        leftGroup.setPickOnBounds(false);

        Region spacer = new Region();
        HBox.setHgrow(spacer, Priority.ALWAYS);
        spacer.setMouseTransparent(true);

        Label scoreCaption = new Label("SCORE");
        scoreCaption.getStyleClass().add("ar-score-label");
        scoreValueLabel.getStyleClass().add("ar-score-value");
        VBox scoreBox = new VBox(-1, scoreCaption, scoreValueLabel);
        scoreBox.setAlignment(Pos.CENTER);

        scoreDeltaLabel.getStyleClass().add("ar-score-delta");
        scoreDeltaLabel.setVisible(false);
        StackPane scoreCard = new StackPane(scoreBox, scoreDeltaLabel);
        scoreCard.getStyleClass().add("ar-score-pill");
        StackPane.setAlignment(scoreDeltaLabel, Pos.TOP_RIGHT);

        Label bestCaption = new Label("BEST");
        bestCaption.getStyleClass().add("ar-score-label");
        bestValueLabel.getStyleClass().add("ar-score-value");
        VBox bestCard = new VBox(-1, bestCaption, bestValueLabel);
        bestCard.getStyleClass().add("ar-score-pill");

        undoButton.getStyleClass().addAll("ar-btn", "ar-btn-glass");
        undoButton.setFocusTraversable(false);
        undoButton.setOnAction(e -> onUndo.run());

        restartButton.getStyleClass().addAll("ar-btn", "ar-btn-glass");
        restartButton.setFocusTraversable(false);
        restartButton.setOnAction(e -> onRestart.run());

        cameraButton.getStyleClass().addAll("ar-btn", "ar-btn-accent");
        cameraButton.setFocusTraversable(false);
        cameraButton.setOnAction(e -> onToggleCamera.run());

        settingsButton.getStyleClass().addAll("ar-btn", "ar-btn-glass");
        settingsButton.setFocusTraversable(false);
        settingsButton.setOnAction(e -> onToggleSettings.run());

        HBox rightHud = new HBox(7, scoreCard, bestCard, undoButton, restartButton, cameraButton, settingsButton);
        rightHud.setAlignment(Pos.CENTER_RIGHT);
        rightHud.setPickOnBounds(false);

        getChildren().addAll(leftGroup, spacer, rightHud);
    }

    public ToggleButton getSettingsButton() {
        return settingsButton;
    }

    public void updateCameraStatus(CameraStatus status) {
        cameraButton.getStyleClass().removeAll("ar-btn-accent", "ar-btn-live", "ar-btn-danger");
        switch (status) {
            case OFF -> {
                cameraButton.setText("Camera On");
                cameraButton.getStyleClass().add("ar-btn-accent");
                gestureBadge.setVisible(false);
                gestureBadge.setManaged(false);
            }
            case LOADING -> {
                cameraButton.setText("Starting...");
                cameraButton.getStyleClass().add("ar-btn-danger");
                gestureBadge.setVisible(false);
                gestureBadge.setManaged(false);
            }
            case READY -> {
                cameraButton.setText("Stop Cam");
                cameraButton.getStyleClass().add("ar-btn-live");
                gestureBadge.setVisible(true);
                gestureBadge.setManaged(true);
            }
            case UNAVAILABLE -> {
                cameraButton.setText("Retry Cam");
                cameraButton.getStyleClass().add("ar-btn-accent");
                gestureBadge.setVisible(false);
                gestureBadge.setManaged(false);
            }
        }
    }

    public void updateGestureState(GestureState state) {
        gestureBadge.setText(state.name());
        gestureBadge.getStyleClass().removeAll("state-idle", "state-pinching", "state-dragging", "state-released");
        gestureBadge.getStyleClass().add("state-" + state.name().toLowerCase());
    }

    public void update(int score, int bestScore, int lastDelta, boolean canUndo, int undoCount) {
        scoreValueLabel.setText(String.valueOf(score));
        bestValueLabel.setText(String.valueOf(bestScore));
        undoButton.setDisable(!canUndo);
        undoButton.setText(undoCount > 0 ? "Undo (" + undoCount + ")" : "Undo");

        if (lastDelta > 0) {
            scoreDeltaLabel.setText("+" + lastDelta);
            scoreDeltaLabel.setVisible(true);
            scoreDeltaLabel.setOpacity(1.0);
            scoreDeltaLabel.setTranslateY(0);

            TranslateTransition tt = new TranslateTransition(Duration.millis(520), scoreDeltaLabel);
            tt.setFromY(0);
            tt.setToY(-12);
            FadeTransition ft = new FadeTransition(Duration.millis(520), scoreDeltaLabel);
            ft.setFromValue(1.0);
            ft.setToValue(0.0);
            ParallelTransition pt = new ParallelTransition(tt, ft);
            pt.setOnFinished(ev -> scoreDeltaLabel.setVisible(false));
            pt.play();
        }
    }
}

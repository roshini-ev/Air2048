package com.air2048.ui;

import javafx.animation.FadeTransition;
import javafx.animation.ParallelTransition;
import javafx.animation.TranslateTransition;
import javafx.geometry.Pos;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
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

    public GameHeaderView(Runnable onUndo, Runnable onRestart) {
        getStyleClass().add("game-header");
        setAlignment(Pos.CENTER_LEFT);
        setSpacing(14);

        Label title = new Label("Air 2048");
        title.getStyleClass().add("brand-title");

        Label subtitle = new Label("Play with hand gestures or keyboard.");
        subtitle.getStyleClass().add("brand-subtitle");

        VBox brandBlock = new VBox(2, title, subtitle);

        Region spacer = new Region();
        HBox.setHgrow(spacer, Priority.ALWAYS);

        Label scoreCaption = new Label("SCORE");
        scoreCaption.getStyleClass().add("score-label");
        scoreValueLabel.getStyleClass().add("score-value");
        VBox scoreBox = new VBox(0, scoreCaption, scoreValueLabel);
        scoreBox.setAlignment(Pos.CENTER);

        scoreDeltaLabel.getStyleClass().add("score-delta");
        scoreDeltaLabel.setVisible(false);
        StackPane scoreCard = new StackPane(scoreBox, scoreDeltaLabel);
        scoreCard.getStyleClass().add("score-card");
        StackPane.setAlignment(scoreDeltaLabel, Pos.TOP_RIGHT);

        Label bestCaption = new Label("BEST");
        bestCaption.getStyleClass().add("score-label");
        bestValueLabel.getStyleClass().add("score-value");
        VBox bestCard = new VBox(0, bestCaption, bestValueLabel);
        bestCard.getStyleClass().add("score-card");

        undoButton.getStyleClass().addAll("btn", "btn-secondary");
        undoButton.setFocusTraversable(false);
        undoButton.setOnAction(e -> onUndo.run());

        restartButton.getStyleClass().addAll("btn", "btn-primary");
        restartButton.setFocusTraversable(false);
        restartButton.setOnAction(e -> onRestart.run());

        HBox rightHud = new HBox(8, scoreCard, bestCard, undoButton, restartButton);
        rightHud.setAlignment(Pos.CENTER_RIGHT);

        getChildren().addAll(brandBlock, spacer, rightHud);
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

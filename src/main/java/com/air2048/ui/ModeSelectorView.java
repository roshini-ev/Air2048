package com.air2048.ui;

import com.air2048.model.GameMode;
import java.util.function.Consumer;
import javafx.geometry.Pos;
import javafx.scene.control.CheckBox;
import javafx.scene.control.Label;
import javafx.scene.control.ToggleButton;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.VBox;

public final class ModeSelectorView extends VBox {
    private final ToggleButton swipeTab = new ToggleButton();
    private final ToggleButton pinchDragTab = new ToggleButton();
    private final Label explanationLabel = new Label();
    private final CheckBox openHandCheck = new CheckBox("Allow open-hand flicks");
    private final Label hintLabel = new Label();

    public ModeSelectorView(
            GameMode initialMode,
            boolean initialOpenHandSwipe,
            Consumer<GameMode> onModeChange,
            Consumer<Boolean> onOpenHandSwipeChange
    ) {
        getStyleClass().add("panel-card");
        setSpacing(6);

        Label title = new Label("Game Mode");
        title.getStyleClass().add("panel-title");

        configureTab(swipeTab, "Gesture Swipe", "Classic 2048");
        configureTab(pinchDragTab, "Pinch & Drag", "Custom Mode");

        swipeTab.setMaxWidth(Double.MAX_VALUE);
        pinchDragTab.setMaxWidth(Double.MAX_VALUE);
        HBox.setHgrow(swipeTab, Priority.ALWAYS);
        HBox.setHgrow(pinchDragTab, Priority.ALWAYS);

        swipeTab.setOnAction(e -> onModeChange.accept(GameMode.SWIPE));
        pinchDragTab.setOnAction(e -> onModeChange.accept(GameMode.PINCH_DRAG));

        HBox tabRow = new HBox(8, swipeTab, pinchDragTab);

        explanationLabel.setWrapText(true);
        explanationLabel.setStyle("-fx-text-fill: #6b6259; -fx-font-size: 11.5px;");
        VBox explanationBox = new VBox(explanationLabel);
        explanationBox.getStyleClass().add("mode-explanation");

        openHandCheck.setSelected(initialOpenHandSwipe);
        openHandCheck.setFocusTraversable(false);
        openHandCheck.setOnAction(e -> onOpenHandSwipeChange.accept(openHandCheck.isSelected()));

        hintLabel.setWrapText(true);
        hintLabel.setStyle("-fx-font-size: 11.5px; -fx-text-fill: #8f867d;");

        getChildren().addAll(title, tabRow, explanationBox, openHandCheck, hintLabel);
        update(initialMode, initialOpenHandSwipe);
    }

    private void configureTab(ToggleButton btn, String titleText, String tagText) {
        btn.getStyleClass().add("mode-tab");
        btn.setFocusTraversable(false);
        btn.setAlignment(Pos.CENTER_LEFT);

        Label main = new Label(titleText);
        main.setStyle("-fx-font-size: 12.5px; -fx-font-weight: 700; -fx-text-fill: #5f574f;");
        Label tag = new Label(tagText);
        tag.setStyle("-fx-font-size: 11px; -fx-text-fill: #8f867d;");

        VBox content = new VBox(1, main, tag);
        btn.setGraphic(content);
    }

    public void update(GameMode mode, boolean openHandSwipe) {
        boolean isSwipe = mode == GameMode.SWIPE;
        swipeTab.setSelected(isSwipe);
        pinchDragTab.setSelected(!isSwipe);

        swipeTab.getStyleClass().remove("mode-tab-active");
        pinchDragTab.getStyleClass().remove("mode-tab-active");
        if (isSwipe) {
            swipeTab.getStyleClass().add("mode-tab-active");
        } else {
            pinchDragTab.getStyleClass().add("mode-tab-active");
        }

        openHandCheck.setSelected(openHandSwipe);
        openHandCheck.setVisible(isSwipe);
        openHandCheck.setManaged(isSwipe);

        if (isSwipe) {
            explanationLabel.setText(
                    "Classic 2048 rules: slide all tiles together with a directional swipe. "
                            + "Matching tiles merge once per move.");
            hintLabel.setText(
                    "Hand: Pinch & swipe" + (openHandSwipe ? " (or quick flick)" : "")
                            + " · Keys: Arrows / WASD · Z = Undo · R = Restart");
        } else {
            explanationLabel.setText(
                    "Custom mode inspired by 2048: pinch any tile, drag it into an empty "
                            + "or matching neighbor cell, and release.");
            hintLabel.setText(
                    "Hand: Point, pinch, drag 1 cell, release · Mouse: Click & drag · Keys: Arrows / WASD");
        }
    }
}

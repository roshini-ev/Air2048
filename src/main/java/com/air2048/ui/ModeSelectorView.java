package com.air2048.ui;

import com.air2048.model.GameMode;
import java.util.function.Consumer;
import javafx.geometry.Pos;
import javafx.scene.control.CheckBox;
import javafx.scene.control.Label;
import javafx.scene.control.ToggleButton;
import javafx.scene.layout.HBox;

public final class ModeSelectorView extends HBox {
    private final ToggleButton swipeTab = new ToggleButton("Swipe");
    private final ToggleButton pinchDragTab = new ToggleButton("Pinch & Drag");
    private final CheckBox openHandCheck = new CheckBox("Allow open-hand flicks");
    private final Label hintLabel = new Label();

    public ModeSelectorView(
            GameMode initialMode,
            boolean initialOpenHandSwipe,
            Consumer<GameMode> onModeChange,
            Consumer<Boolean> onOpenHandSwipeChange
    ) {
        getStyleClass().add("ar-segmented");
        setAlignment(Pos.CENTER);
        setSpacing(2);

        swipeTab.getStyleClass().add("ar-seg-btn");
        swipeTab.setFocusTraversable(false);
        swipeTab.setOnAction(e -> onModeChange.accept(GameMode.SWIPE));

        pinchDragTab.getStyleClass().add("ar-seg-btn");
        pinchDragTab.setFocusTraversable(false);
        pinchDragTab.setOnAction(e -> onModeChange.accept(GameMode.PINCH_DRAG));

        openHandCheck.setSelected(initialOpenHandSwipe);
        openHandCheck.setFocusTraversable(false);
        openHandCheck.getStyleClass().add("ar-check-box");
        openHandCheck.setOnAction(e -> onOpenHandSwipeChange.accept(openHandCheck.isSelected()));

        hintLabel.setWrapText(true);
        hintLabel.getStyleClass().add("ar-muted-text");

        getChildren().addAll(swipeTab, pinchDragTab);
        update(initialMode, initialOpenHandSwipe);
    }

    public CheckBox getOpenHandCheck() {
        return openHandCheck;
    }

    public Label getHintLabel() {
        return hintLabel;
    }

    public void update(GameMode mode, boolean openHandSwipe) {
        boolean isSwipe = mode == GameMode.SWIPE;
        swipeTab.setSelected(isSwipe);
        pinchDragTab.setSelected(!isSwipe);

        swipeTab.getStyleClass().remove("ar-seg-btn-active");
        pinchDragTab.getStyleClass().remove("ar-seg-btn-active");
        if (isSwipe) {
            swipeTab.getStyleClass().add("ar-seg-btn-active");
        } else {
            pinchDragTab.getStyleClass().add("ar-seg-btn-active");
        }

        openHandCheck.setSelected(openHandSwipe);
        openHandCheck.setVisible(isSwipe);
        openHandCheck.setManaged(isSwipe);

        if (isSwipe) {
            hintLabel.setText(
                    "Hand: Pinch & swipe" + (openHandSwipe ? " (or flick)" : "")
                            + " · Keys: Arrows / WASD · Z = Undo · R = Restart");
        } else {
            hintLabel.setText(
                    "Hand: Point, pinch a tile, drag 1 cell, release · Mouse: Click & drag");
        }
    }
}

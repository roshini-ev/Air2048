package com.air2048.ui;

import com.air2048.gesture.GestureState;
import com.air2048.gesture.HandPoint;
import com.air2048.model.GameSettings;
import com.air2048.vision.CameraStatus;
import com.air2048.vision.HandTrackingFrame;
import java.nio.ByteBuffer;
import java.util.List;
import java.util.function.Consumer;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.canvas.Canvas;
import javafx.scene.canvas.GraphicsContext;
import javafx.scene.control.Button;
import javafx.scene.control.CheckBox;
import javafx.scene.control.Label;
import javafx.scene.control.ProgressIndicator;
import javafx.scene.control.Slider;
import javafx.scene.image.ImageView;
import javafx.scene.image.PixelBuffer;
import javafx.scene.image.PixelFormat;
import javafx.scene.image.WritableImage;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Pane;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;
import javafx.scene.paint.Color;
import javafx.scene.shape.Rectangle;

public final class CameraPanelView extends VBox {
    private static final int[][] HAND_CONNECTIONS = {
            {0, 1}, {1, 2}, {2, 3}, {3, 4},
            {0, 5}, {5, 6}, {6, 7}, {7, 8},
            {5, 9}, {9, 10}, {10, 11}, {11, 12},
            {9, 13}, {13, 14}, {14, 15}, {15, 16},
            {13, 17}, {17, 18}, {18, 19}, {19, 20},
            {0, 17}
    };

    private final Label statusBadge = new Label("Off");
    private final ImageView videoView = new ImageView();
    private final Canvas overlayCanvas = new Canvas();
    private final VBox placeholderBox = new VBox(8);
    private final ProgressIndicator spinner = new ProgressIndicator();
    private final Label placeholderTitle = new Label();
    private final Label placeholderHint = new Label();
    private final Button toggleCameraBtn = new Button("Enable Camera");

    private final Label gestureStatePill = new Label("IDLE");
    private final Label pinchValueLabel = new Label("Off");
    private final Region pinchMeterFill = new Region();
    private final Region pinchThresholdMarker = new Region();
    private final Pane pinchMeterPane = new Pane(pinchMeterFill, pinchThresholdMarker) {
        @Override
        protected void layoutChildren() {
            layoutPinchMeter();
        }
    };
    private final StackPane viewport;

    private final Slider thresholdSlider = new Slider(0.025, 0.110, 0.055);
    private final Label thresholdValLabel = new Label("0.055");
    private final Slider smoothingSlider = new Slider(0.10, 0.80, 0.35);
    private final Label smoothingValLabel = new Label("35%");
    private final CheckBox mirrorCheck = new CheckBox("Mirror webcam");

    private WritableImage writableImage;
    private PixelBuffer<ByteBuffer> pixelBuffer;
    private ByteBuffer pixelByteBuffer;
    private int imageWidth = 0;
    private int imageHeight = 0;
    private double pinchFillRatio = 0.0;

    private CameraStatus currentStatus = CameraStatus.OFF;

    public CameraPanelView(
            GameSettings initialSettings,
            Runnable onEnableCamera,
            Runnable onDisableCamera,
            Consumer<Double> onThresholdChange,
            Consumer<Double> onSmoothingChange,
            Consumer<Boolean> onMirrorChange
    ) {
        getStyleClass().add("panel-card");
        setSpacing(7);

        Label title = new Label("Camera");
        title.getStyleClass().add("panel-title");

        Region headerSpacer = new Region();
        HBox.setHgrow(headerSpacer, Priority.ALWAYS);

        statusBadge.getStyleClass().addAll("status-badge", "status-off");
        HBox header = new HBox(8, title, headerSpacer, statusBadge);
        header.setAlignment(Pos.CENTER_LEFT);

        // Camera preview box (4:3 aspect) — unmanaged media nodes prevent parent-child sizing loops
        videoView.setPreserveRatio(true);
        videoView.setManaged(false);
        videoView.setFitWidth(280);
        videoView.setFitHeight(152);

        overlayCanvas.setManaged(false);
        overlayCanvas.setWidth(280);
        overlayCanvas.setHeight(152);
        overlayCanvas.setMouseTransparent(true);

        spinner.setMaxSize(24, 24);
        placeholderTitle.setWrapText(true);
        placeholderTitle.setStyle("-fx-font-size: 12px; -fx-text-fill: #6b6259; -fx-text-alignment: center;");
        placeholderHint.setWrapText(true);
        placeholderHint.setStyle("-fx-font-size: 11px; -fx-text-fill: #8f867d; -fx-text-alignment: center;");

        placeholderBox.setAlignment(Pos.CENTER);
        placeholderBox.setMinWidth(0);
        placeholderBox.setStyle("-fx-background-color: #ebe5d9; -fx-padding: 14;");
        placeholderBox.getChildren().addAll(spinner, placeholderTitle, placeholderHint);

        Rectangle clip = new Rectangle();
        clip.setArcWidth(10);
        clip.setArcHeight(10);

        viewport = new StackPane(videoView, overlayCanvas, placeholderBox) {
            @Override
            protected void layoutChildren() {
                super.layoutChildren();
                Insets insets = getInsets();
                double left = insets.getLeft();
                double top = insets.getTop();
                double contentW = Math.max(1.0, getWidth() - left - insets.getRight());
                double contentH = Math.max(1.0, getHeight() - top - insets.getBottom());

                double aspect = (imageWidth > 0 && imageHeight > 0)
                        ? (double) imageWidth / imageHeight
                        : (4.0 / 3.0);

                double drawW = Math.min(contentW, contentH * aspect);
                double drawH = drawW / aspect;
                double drawX = left + (contentW - drawW) * 0.5;
                double drawY = top + (contentH - drawH) * 0.5;

                videoView.setFitWidth(drawW);
                videoView.setFitHeight(drawH);
                videoView.relocate(drawX, drawY);

                if (Math.abs(overlayCanvas.getWidth() - drawW) > 0.5
                        || Math.abs(overlayCanvas.getHeight() - drawH) > 0.5) {
                    overlayCanvas.setWidth(drawW);
                    overlayCanvas.setHeight(drawH);
                }
                overlayCanvas.relocate(drawX, drawY);

                clip.setWidth(getWidth());
                clip.setHeight(getHeight());
            }
        };
        viewport.getStyleClass().add("camera-viewport");
        viewport.setMinWidth(0);
        viewport.setPrefWidth(0);
        viewport.setMinHeight(145);
        viewport.setPrefHeight(152);
        viewport.setMaxHeight(160);
        viewport.setClip(clip);

        toggleCameraBtn.getStyleClass().addAll("btn", "btn-primary");
        toggleCameraBtn.setMaxWidth(Double.MAX_VALUE);
        toggleCameraBtn.setFocusTraversable(false);
        toggleCameraBtn.setOnAction(e -> {
            if (currentStatus == CameraStatus.READY || currentStatus == CameraStatus.LOADING) {
                onDisableCamera.run();
            } else {
                onEnableCamera.run();
            }
        });

        // Telemetry row
        Label stateCaption = new Label("State");
        stateCaption.getStyleClass().add("muted-text");
        gestureStatePill.getStyleClass().addAll("state-pill", "state-idle");
        VBox stateBox = new VBox(4, stateCaption, gestureStatePill);
        stateBox.getStyleClass().add("telemetry-box");
        stateBox.setMinWidth(88);

        Label pinchCaption = new Label("Pinch");
        pinchCaption.getStyleClass().add("muted-text");
        pinchValueLabel.getStyleClass().add("mono-text");
        Region pinchSpacer = new Region();
        HBox.setHgrow(pinchSpacer, Priority.ALWAYS);
        HBox pinchHeader = new HBox(6, pinchCaption, pinchSpacer, pinchValueLabel);

        pinchMeterPane.setMinWidth(0);
        pinchMeterPane.setPrefWidth(0);
        pinchMeterPane.setMinHeight(8);
        pinchMeterPane.setPrefHeight(8);
        pinchMeterPane.setMaxHeight(8);
        pinchMeterPane.setStyle("-fx-background-color: #e6dfd3; -fx-background-radius: 4;");

        pinchMeterFill.setManaged(false);
        pinchMeterFill.setStyle("-fx-background-color: #8f7a66; -fx-background-radius: 4;");

        pinchThresholdMarker.setManaged(false);
        pinchThresholdMarker.setStyle("-fx-background-color: #c97a2b;");

        VBox pinchBox = new VBox(6, pinchHeader, pinchMeterPane);
        pinchBox.getStyleClass().add("telemetry-box");
        HBox.setHgrow(pinchBox, Priority.ALWAYS);

        HBox telemetryRow = new HBox(8, stateBox, pinchBox);

        // Settings sliders
        thresholdSlider.setValue(initialSettings.pinchThreshold());
        thresholdSlider.setBlockIncrement(0.005);
        thresholdSlider.setFocusTraversable(false);
        thresholdValLabel.setText(String.format("%.3f", initialSettings.pinchThreshold()));
        thresholdValLabel.getStyleClass().add("mono-text");
        thresholdSlider.valueProperty().addListener((obs, oldV, newV) -> {
            double val = Math.round(newV.doubleValue() * 200.0) / 200.0;
            thresholdValLabel.setText(String.format("%.3f", val));
            layoutPinchMeter();
            onThresholdChange.accept(val);
        });

        smoothingSlider.setValue(initialSettings.cursorSmoothing());
        smoothingSlider.setBlockIncrement(0.05);
        smoothingSlider.setFocusTraversable(false);
        smoothingValLabel.setText(Math.round(initialSettings.cursorSmoothing() * 100) + "%");
        smoothingValLabel.getStyleClass().add("mono-text");
        smoothingSlider.valueProperty().addListener((obs, oldV, newV) -> {
            double val = Math.round(newV.doubleValue() * 20.0) / 20.0;
            smoothingValLabel.setText(Math.round(val * 100) + "%");
            onSmoothingChange.accept(val);
        });

        mirrorCheck.setSelected(initialSettings.mirrorCamera());
        mirrorCheck.setFocusTraversable(false);
        mirrorCheck.setOnAction(e -> onMirrorChange.accept(mirrorCheck.isSelected()));

        VBox thresholdCol = sliderBlock("Threshold", thresholdValLabel, thresholdSlider);
        VBox smoothingCol = sliderBlock("Smoothing", smoothingValLabel, smoothingSlider);
        HBox.setHgrow(thresholdCol, Priority.ALWAYS);
        HBox.setHgrow(smoothingCol, Priority.ALWAYS);
        HBox slidersRow = new HBox(10, thresholdCol, smoothingCol);

        VBox settingsGroup = new VBox(6, slidersRow, mirrorCheck);
        settingsGroup.setStyle("-fx-border-color: #e2dacb transparent transparent transparent; -fx-padding: 6 0 0 0;");

        getChildren().addAll(header, viewport, toggleCameraBtn, telemetryRow, settingsGroup);
        setStatus(CameraStatus.OFF, "");
    }

    private VBox sliderBlock(String label, Label valueLabel, Slider slider) {
        Label left = new Label(label);
        left.getStyleClass().add("muted-text");
        Region sp = new Region();
        HBox.setHgrow(sp, Priority.ALWAYS);
        HBox row = new HBox(6, left, sp, valueLabel);
        return new VBox(3, row, slider);
    }

    private void layoutPinchMeter() {
        double width = pinchMeterPane.getWidth();
        double height = pinchMeterPane.getHeight();
        if (width <= 0 || height <= 0) return;

        double fillW = Math.max(0.0, Math.min(width, pinchFillRatio * width));
        pinchMeterFill.resizeRelocate(0.0, 0.0, fillW, height);

        double thresholdRatio = Math.max(0.0, Math.min(1.0, 1.0 - thresholdSlider.getValue() / 0.18));
        double markerX = thresholdRatio * Math.max(0.0, width - 2.0);
        pinchThresholdMarker.resizeRelocate(markerX, 0.0, 2.0, height);
    }

    public void setStatus(CameraStatus status, String errorMessage) {
        this.currentStatus = status;
        statusBadge.setText(status.label());
        statusBadge.getStyleClass().removeAll("status-off", "status-loading", "status-ready", "status-unavailable");
        statusBadge.getStyleClass().add(switch (status) {
            case OFF -> "status-off";
            case LOADING -> "status-loading";
            case READY -> "status-ready";
            case UNAVAILABLE -> "status-unavailable";
        });

        toggleCameraBtn.getStyleClass().removeAll("btn-primary", "btn-danger");
        if (status == CameraStatus.READY || status == CameraStatus.LOADING) {
            toggleCameraBtn.setText("Disable Camera");
            toggleCameraBtn.getStyleClass().add("btn-danger");
        } else if (status == CameraStatus.UNAVAILABLE) {
            toggleCameraBtn.setText("Retry Camera");
            toggleCameraBtn.getStyleClass().add("btn-primary");
        } else {
            toggleCameraBtn.setText("Enable Camera");
            toggleCameraBtn.getStyleClass().add("btn-primary");
        }

        boolean showPlaceholder = status != CameraStatus.READY;
        placeholderBox.setVisible(showPlaceholder);
        spinner.setVisible(status == CameraStatus.LOADING);
        spinner.setManaged(status == CameraStatus.LOADING);

        switch (status) {
            case OFF -> {
                placeholderTitle.setText("Camera is off.");
                placeholderHint.setText("Enable to play with hand gestures.");
                clearFrame();
            }
            case LOADING -> {
                placeholderTitle.setText("Starting camera...");
                placeholderHint.setText("Loading hand tracking.");
            }
            case READY -> {
                placeholderTitle.setText("");
                placeholderHint.setText("");
            }
            case UNAVAILABLE -> {
                placeholderTitle.setText(errorMessage != null && !errorMessage.isBlank()
                        ? errorMessage
                        : "Camera unavailable.");
                placeholderHint.setText("Keyboard and mouse controls remain active.");
                clearFrame();
            }
        }
    }

    public void setGestureState(GestureState state) {
        gestureStatePill.setText(state.name());
        gestureStatePill.getStyleClass().removeAll("state-idle", "state-pinching", "state-dragging", "state-released");
        gestureStatePill.getStyleClass().add("state-" + state.name().toLowerCase());
    }

    public void renderFrame(HandTrackingFrame frame, double pinchThreshold) {
        if (currentStatus != CameraStatus.READY) return;

        ensureImageBuffer(frame.width(), frame.height());
        pixelByteBuffer.clear();
        pixelByteBuffer.put(frame.bgraPixels());
        pixelByteBuffer.flip();
        pixelBuffer.updateBuffer(pb -> null);

        boolean isPinching = frame.hasHand() && frame.pinchDistance() <= pinchThreshold;
        drawLandmarks(frame.landmarks(), frame.hasHand(), isPinching);

        if (frame.hasHand() && Double.isFinite(frame.pinchDistance())) {
            pinchFillRatio = Math.max(0.0, Math.min(1.0, 1.0 - Math.min(frame.pinchDistance(), 0.18) / 0.18));
            pinchMeterFill.setStyle(isPinching
                    ? "-fx-background-color: #4c8c4a; -fx-background-radius: 4;"
                    : "-fx-background-color: #8f7a66; -fx-background-radius: 4;");
            pinchValueLabel.setText(String.format("%.3f", frame.pinchDistance()));
        } else {
            pinchFillRatio = 0.0;
            pinchValueLabel.setText("No hand");
        }
        layoutPinchMeter();
    }

    private void ensureImageBuffer(int w, int h) {
        if (writableImage != null && imageWidth == w && imageHeight == h) {
            return;
        }
        imageWidth = w;
        imageHeight = h;
        pixelByteBuffer = ByteBuffer.allocateDirect(w * h * 4);
        pixelBuffer = new PixelBuffer<>(w, h, pixelByteBuffer, PixelFormat.getByteBgraPreInstance());
        writableImage = new WritableImage(pixelBuffer);
        videoView.setImage(writableImage);
        viewport.requestLayout();
    }

    private void drawLandmarks(List<HandPoint> landmarks, boolean hasHand, boolean isPinching) {
        GraphicsContext gc = overlayCanvas.getGraphicsContext2D();
        double w = overlayCanvas.getWidth();
        double h = overlayCanvas.getHeight();
        gc.clearRect(0, 0, w, h);

        if (!hasHand || landmarks == null || landmarks.size() < 21) {
            return;
        }

        gc.setLineWidth(1.5);
        gc.setStroke(isPinching ? Color.rgb(120, 210, 120, 0.85) : Color.rgb(255, 255, 255, 0.72));

        for (int[] conn : HAND_CONNECTIONS) {
            HandPoint a = landmarks.get(conn[0]);
            HandPoint b = landmarks.get(conn[1]);
            gc.strokeLine(a.x() * w, a.y() * h, b.x() * w, b.y() * h);
        }

        gc.setFill(Color.rgb(255, 255, 255, 0.85));
        for (int i = 0; i < landmarks.size(); i++) {
            if (i == 4 || i == 8) continue;
            HandPoint pt = landmarks.get(i);
            gc.fillOval(pt.x() * w - 2.2, pt.y() * h - 2.2, 4.4, 4.4);
        }

        HandPoint thumb = landmarks.get(4);
        HandPoint index = landmarks.get(8);

        gc.save();
        gc.setLineWidth(isPinching ? 2.5 : 1.5);
        if (!isPinching) {
            gc.setLineDashes(3, 3);
        }
        gc.setStroke(isPinching ? Color.web("#66bb6a") : Color.web("#f59563"));
        gc.strokeLine(thumb.x() * w, thumb.y() * h, index.x() * w, index.y() * h);
        gc.restore();

        drawTipDot(gc, thumb.x() * w, thumb.y() * h, Color.web("#f59563"));
        drawTipDot(gc, index.x() * w, index.y() * h,
                isPinching ? Color.web("#66bb6a") : Color.web("#f9f6f2"));
    }

    private void drawTipDot(GraphicsContext gc, double x, double y, Color color) {
        gc.setFill(color);
        gc.fillOval(x - 4.5, y - 4.5, 9, 9);
        gc.setStroke(Color.rgb(40, 35, 30, 0.8));
        gc.setLineWidth(1.5);
        gc.strokeOval(x - 4.5, y - 4.5, 9, 9);
    }

    private void clearFrame() {
        videoView.setImage(null);
        writableImage = null;
        pixelBuffer = null;
        imageWidth = 0;
        imageHeight = 0;
        GraphicsContext gc = overlayCanvas.getGraphicsContext2D();
        gc.clearRect(0, 0, overlayCanvas.getWidth(), overlayCanvas.getHeight());
        pinchFillRatio = 0.0;
        layoutPinchMeter();
        pinchValueLabel.setText("Off");
    }
}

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
import javafx.scene.Node;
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

public final class CameraPanelView extends StackPane {
    private static final int[][] HAND_CONNECTIONS = {
            {0, 1}, {1, 2}, {2, 3}, {3, 4},
            {0, 5}, {5, 6}, {6, 7}, {7, 8},
            {5, 9}, {9, 10}, {10, 11}, {11, 12},
            {9, 13}, {13, 14}, {14, 15}, {15, 16},
            {13, 17}, {17, 18}, {18, 19}, {19, 20},
            {0, 17}
    };

    private final ImageView videoView = new ImageView();
    private final Canvas overlayCanvas = new Canvas();
    private final Region scrimOverlay = new Region();
    private final Rectangle clip = new Rectangle();

    // Bottom floating status banner shown only when camera is not active
    private final ProgressIndicator spinner = new ProgressIndicator();
    private final Label statusMessageLabel = new Label();
    private final Button quickActionBtn = new Button("Enable Camera");
    private final HBox bottomStatusBar = new HBox(10);

    // Collapsible AR settings & telemetry popover
    private final Label statusBadge = new Label("Off");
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
    private final Slider thresholdSlider = new Slider(0.025, 0.110, 0.055);
    private final Label thresholdValLabel = new Label("0.055");
    private final Slider smoothingSlider = new Slider(0.10, 0.80, 0.35);
    private final Label smoothingValLabel = new Label("35%");
    private final CheckBox mirrorCheck = new CheckBox("Mirror webcam");
    private final VBox settingsPopover = new VBox(10);

    private WritableImage writableImage;
    private PixelBuffer<ByteBuffer> pixelBuffer;
    private ByteBuffer pixelByteBuffer;
    private int imageWidth = 0;
    private int imageHeight = 0;
    private double pinchFillRatio = 0.0;
    private Boolean lastPinchFillStyle = null;

    private CameraStatus currentStatus = CameraStatus.OFF;

    public CameraPanelView(
            GameSettings initialSettings,
            Runnable onEnableCamera,
            Runnable onDisableCamera,
            Consumer<Double> onThresholdChange,
            Consumer<Double> onSmoothingChange,
            Consumer<Boolean> onMirrorChange
    ) {
        getStyleClass().add("ar-camera-stage");
        setMinSize(0, 0);
        setMaxSize(Double.MAX_VALUE, Double.MAX_VALUE);

        // Full-screen unmanaged media nodes avoid parent-child sizing loops
        videoView.setPreserveRatio(true);
        videoView.setManaged(false);
        videoView.setVisible(false);

        overlayCanvas.setManaged(false);
        overlayCanvas.setMouseTransparent(true);
        overlayCanvas.setVisible(false);

        scrimOverlay.getStyleClass().add("ar-scrim");
        scrimOverlay.setMaxSize(Double.MAX_VALUE, Double.MAX_VALUE);
        scrimOverlay.setMouseTransparent(true);

        spinner.setMaxSize(18, 18);
        spinner.setPrefSize(18, 18);
        statusMessageLabel.getStyleClass().add("ar-status-text");
        quickActionBtn.getStyleClass().addAll("ar-btn", "ar-btn-accent");
        quickActionBtn.setFocusTraversable(false);
        quickActionBtn.setOnAction(e -> {
            if (currentStatus == CameraStatus.READY || currentStatus == CameraStatus.LOADING) {
                onDisableCamera.run();
            } else {
                onEnableCamera.run();
            }
        });

        bottomStatusBar.getStyleClass().add("ar-bottom-pill");
        bottomStatusBar.setAlignment(Pos.CENTER);
        bottomStatusBar.setMaxSize(Region.USE_PREF_SIZE, Region.USE_PREF_SIZE);
        bottomStatusBar.getChildren().addAll(spinner, statusMessageLabel, quickActionBtn);
        StackPane.setAlignment(bottomStatusBar, Pos.BOTTOM_CENTER);
        StackPane.setMargin(bottomStatusBar, new Insets(0, 16, 18, 16));

        setClip(clip);
        getChildren().addAll(videoView, overlayCanvas, scrimOverlay, bottomStatusBar);

        buildSettingsPopover(initialSettings, onThresholdChange, onSmoothingChange, onMirrorChange);
        setStatus(CameraStatus.OFF, "");
    }

    private void buildSettingsPopover(
            GameSettings initialSettings,
            Consumer<Double> onThresholdChange,
            Consumer<Double> onSmoothingChange,
            Consumer<Boolean> onMirrorChange
    ) {
        settingsPopover.getStyleClass().add("ar-popover");
        settingsPopover.setMinWidth(265);
        settingsPopover.setPrefWidth(275);
        settingsPopover.setMaxWidth(285);
        settingsPopover.setMaxHeight(Region.USE_PREF_SIZE);
        settingsPopover.setVisible(false);
        settingsPopover.setManaged(false);

        Label title = new Label("AR Camera & Gestures");
        title.getStyleClass().add("ar-popover-title");
        Region spacer = new Region();
        HBox.setHgrow(spacer, Priority.ALWAYS);
        statusBadge.getStyleClass().addAll("status-badge", "status-off");
        HBox header = new HBox(8, title, spacer, statusBadge);
        header.setAlignment(Pos.CENTER_LEFT);

        Label stateCaption = new Label("State");
        stateCaption.getStyleClass().add("ar-muted-text");
        gestureStatePill.getStyleClass().addAll("state-pill", "state-idle");
        VBox stateBox = new VBox(4, stateCaption, gestureStatePill);
        stateBox.getStyleClass().add("ar-telemetry-box");
        stateBox.setMinWidth(82);

        Label pinchCaption = new Label("Pinch");
        pinchCaption.getStyleClass().add("ar-muted-text");
        pinchValueLabel.getStyleClass().add("ar-mono-text");
        Region pinchSpacer = new Region();
        HBox.setHgrow(pinchSpacer, Priority.ALWAYS);
        HBox pinchHeader = new HBox(6, pinchCaption, pinchSpacer, pinchValueLabel);

        pinchMeterPane.setMinWidth(0);
        pinchMeterPane.setPrefWidth(0);
        pinchMeterPane.setMinHeight(7);
        pinchMeterPane.setPrefHeight(7);
        pinchMeterPane.setMaxHeight(7);
        pinchMeterPane.setStyle("-fx-background-color: rgba(255,255,255,0.18); -fx-background-radius: 4;");

        pinchMeterFill.setManaged(false);
        pinchMeterFill.setStyle("-fx-background-color: #d6cfc7; -fx-background-radius: 4;");

        pinchThresholdMarker.setManaged(false);
        pinchThresholdMarker.setStyle("-fx-background-color: #f5b942;");

        VBox pinchBox = new VBox(6, pinchHeader, pinchMeterPane);
        pinchBox.getStyleClass().add("ar-telemetry-box");
        HBox.setHgrow(pinchBox, Priority.ALWAYS);

        HBox telemetryRow = new HBox(8, stateBox, pinchBox);

        thresholdSlider.setValue(initialSettings.pinchThreshold());
        thresholdSlider.setBlockIncrement(0.005);
        thresholdSlider.setFocusTraversable(false);
        thresholdValLabel.setText(String.format("%.3f", initialSettings.pinchThreshold()));
        thresholdValLabel.getStyleClass().add("ar-mono-text");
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
        smoothingValLabel.getStyleClass().add("ar-mono-text");
        smoothingSlider.valueProperty().addListener((obs, oldV, newV) -> {
            double val = Math.round(newV.doubleValue() * 20.0) / 20.0;
            smoothingValLabel.setText(Math.round(val * 100) + "%");
            onSmoothingChange.accept(val);
        });

        mirrorCheck.setSelected(initialSettings.mirrorCamera());
        mirrorCheck.setFocusTraversable(false);
        mirrorCheck.getStyleClass().add("ar-check-box");
        mirrorCheck.setOnAction(e -> onMirrorChange.accept(mirrorCheck.isSelected()));

        settingsPopover.getChildren().addAll(
                header,
                telemetryRow,
                sliderBlock("Pinch Threshold", thresholdValLabel, thresholdSlider),
                sliderBlock("Cursor Smoothing", smoothingValLabel, smoothingSlider),
                mirrorCheck
        );
    }

    public VBox getSettingsPopover() {
        return settingsPopover;
    }

    public void addExtraSettingNode(Node node) {
        settingsPopover.getChildren().add(node);
    }

    @Override
    protected void layoutChildren() {
        super.layoutChildren();
        double w = getWidth();
        double h = getHeight();
        if (w <= 0 || h <= 0) {
            return;
        }

        double aspect = (imageWidth > 0 && imageHeight > 0)
                ? (double) imageWidth / imageHeight
                : (4.0 / 3.0);

        // Cover-fill full window without distorting camera aspect ratio
        double drawW = Math.max(w, h * aspect);
        double drawH = drawW / aspect;
        double drawX = (w - drawW) * 0.5;
        double drawY = (h - drawH) * 0.5;

        videoView.setFitWidth(drawW);
        videoView.setFitHeight(drawH);
        videoView.relocate(drawX, drawY);

        if (Math.abs(overlayCanvas.getWidth() - drawW) > 0.5
                || Math.abs(overlayCanvas.getHeight() - drawH) > 0.5) {
            overlayCanvas.setWidth(drawW);
            overlayCanvas.setHeight(drawH);
        }
        overlayCanvas.relocate(drawX, drawY);

        clip.setWidth(w);
        clip.setHeight(h);
    }

    private VBox sliderBlock(String label, Label valueLabel, Slider slider) {
        Label left = new Label(label);
        left.getStyleClass().add("ar-muted-text");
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

        boolean isReady = status == CameraStatus.READY;
        videoView.setVisible(isReady);
        overlayCanvas.setVisible(isReady);

        bottomStatusBar.setVisible(!isReady);
        bottomStatusBar.setManaged(!isReady);

        spinner.setVisible(status == CameraStatus.LOADING);
        spinner.setManaged(status == CameraStatus.LOADING);

        switch (status) {
            case OFF -> {
                statusMessageLabel.setText("Camera off · Play with keyboard/mouse or enable AR camera");
                quickActionBtn.setText("Enable Camera");
                quickActionBtn.setVisible(true);
                quickActionBtn.setManaged(true);
                pinchValueLabel.setText("Off");
                clearFrame();
            }
            case LOADING -> {
                statusMessageLabel.setText("Starting AR camera & hand tracking...");
                quickActionBtn.setVisible(false);
                quickActionBtn.setManaged(false);
            }
            case READY -> statusMessageLabel.setText("");
            case UNAVAILABLE -> {
                statusMessageLabel.setText(errorMessage != null && !errorMessage.isBlank()
                        ? errorMessage
                        : "Camera unavailable · Keyboard and mouse remain active.");
                quickActionBtn.setText("Retry Camera");
                quickActionBtn.setVisible(true);
                quickActionBtn.setManaged(true);
                pinchValueLabel.setText("Unavailable");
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
        if (currentStatus != CameraStatus.READY || frame == null) return;

        if (frame.hasNewPreview() && frame.bgraPixels() != null) {
            ensureImageBuffer(frame.width(), frame.height());
            pixelByteBuffer.clear();
            pixelByteBuffer.put(frame.bgraPixels());
            pixelByteBuffer.flip();
            pixelBuffer.updateBuffer(pb -> null);
        }

        boolean isPinching = frame.hasHand() && frame.pinchDistance() <= pinchThreshold;
        drawLandmarks(frame.landmarks(), frame.hasHand(), isPinching);

        if (frame.hasHand() && Double.isFinite(frame.pinchDistance())) {
            pinchFillRatio = Math.max(0.0, Math.min(1.0, 1.0 - Math.min(frame.pinchDistance(), 0.18) / 0.18));
            if (lastPinchFillStyle == null || lastPinchFillStyle != isPinching) {
                lastPinchFillStyle = isPinching;
                pinchMeterFill.setStyle(isPinching
                        ? "-fx-background-color: #5ad86a; -fx-background-radius: 4;"
                        : "-fx-background-color: #d6cfc7; -fx-background-radius: 4;");
            }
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
        requestLayout();
    }

    private void drawLandmarks(List<HandPoint> landmarks, boolean hasHand, boolean isPinching) {
        GraphicsContext gc = overlayCanvas.getGraphicsContext2D();
        double w = overlayCanvas.getWidth();
        double h = overlayCanvas.getHeight();
        gc.clearRect(0, 0, w, h);

        if (!hasHand || landmarks == null || landmarks.size() < 21) {
            return;
        }

        gc.setLineWidth(1.6);
        gc.setStroke(isPinching ? Color.rgb(90, 216, 106, 0.85) : Color.rgb(255, 255, 255, 0.55));

        for (int[] conn : HAND_CONNECTIONS) {
            HandPoint a = landmarks.get(conn[0]);
            HandPoint b = landmarks.get(conn[1]);
            gc.strokeLine(a.x() * w, a.y() * h, b.x() * w, b.y() * h);
        }

        gc.setFill(Color.rgb(255, 255, 255, 0.80));
        for (int i = 0; i < landmarks.size(); i++) {
            if (i == 4 || i == 8) continue;
            HandPoint pt = landmarks.get(i);
            gc.fillOval(pt.x() * w - 2.0, pt.y() * h - 2.0, 4.0, 4.0);
        }

        HandPoint thumb = landmarks.get(4);
        HandPoint index = landmarks.get(8);

        gc.save();
        gc.setLineWidth(isPinching ? 2.4 : 1.5);
        if (!isPinching) {
            gc.setLineDashes(3, 3);
        }
        gc.setStroke(isPinching ? Color.rgb(90, 216, 106) : Color.rgb(245, 165, 92));
        gc.strokeLine(thumb.x() * w, thumb.y() * h, index.x() * w, index.y() * h);
        gc.restore();

        drawTipDot(gc, thumb.x() * w, thumb.y() * h, Color.rgb(245, 165, 92));
        drawTipDot(gc, index.x() * w, index.y() * h,
                isPinching ? Color.rgb(90, 216, 106) : Color.rgb(255, 255, 255));
    }

    private void drawTipDot(GraphicsContext gc, double x, double y, Color color) {
        gc.setFill(color);
        gc.fillOval(x - 4.0, y - 4.0, 8, 8);
        gc.setStroke(Color.rgb(0, 0, 0, 0.65));
        gc.setLineWidth(1.3);
        gc.strokeOval(x - 4.0, y - 4.0, 8, 8);
    }

    private void clearFrame() {
        videoView.setImage(null);
        writableImage = null;
        pixelBuffer = null;
        imageWidth = 0;
        imageHeight = 0;
        GraphicsContext gc = overlayCanvas.getGraphicsContext2D();
        gc.clearRect(0, 0, overlayCanvas.getWidth(), overlayCanvas.getHeight());
    }
}

package com.air2048.vision;

import static org.bytedeco.tensorflowlite.global.tensorflowlite.*;

import com.air2048.gesture.HandPoint;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import org.bytedeco.javacpp.FloatPointer;
import org.bytedeco.tensorflowlite.TfLiteInterpreter;
import org.bytedeco.tensorflowlite.TfLiteInterpreterOptions;
import org.bytedeco.tensorflowlite.TfLiteModel;
import org.bytedeco.tensorflowlite.TfLiteTensor;
import org.opencv.core.Core;
import org.opencv.core.CvType;
import org.opencv.core.Mat;
import org.opencv.core.MatOfPoint2f;
import org.opencv.core.Point;
import org.opencv.core.Scalar;
import org.opencv.core.Size;
import org.opencv.imgproc.Imgproc;

/**
 * Runs Google's two-stage MediaPipe Hand Landmarker TFLite models:
 * 1) hand_detector.tflite (192x192 palm SSD detector with 2016 anchors)
 * 2) hand_landmarks_detector.tflite (224x224 upright 21-landmark 3D hand regressor)
 * Uses temporal ROI tracking across consecutive frames for low-latency CPU execution.
 */
public final class MediaPipeHandTracker implements AutoCloseable {
    private static final int DETECTOR_SIZE = 192;
    private static final int LANDMARK_SIZE = 224;
    private static final double PALM_SCORE_THRESHOLD = 0.50;
    private static final double NMS_IOU_THRESHOLD = 0.30;
    private static final double PRESENCE_THRESHOLD = 0.50;
    private static final int LANDMARK_COUNT = 21;

    private final List<PalmAnchors.Anchor> anchors = PalmAnchors.generate();

    private final Path palmModelFile;
    private final Path landmarkModelFile;
    private final TfLiteModel palmModel;
    private final TfLiteModel landmarkModel;
    private final TfLiteInterpreterOptions options;
    private final TfLiteInterpreter palmInterpreter;
    private final TfLiteInterpreter landmarkInterpreter;

    private final float[] palmInputBuf = new float[DETECTOR_SIZE * DETECTOR_SIZE * 3];
    private final float[] palmBoxesBuf = new float[PalmAnchors.EXPECTED_ANCHOR_COUNT * 18];
    private final float[] palmScoresBuf = new float[PalmAnchors.EXPECTED_ANCHOR_COUNT];

    private final float[] landmarkInputBuf = new float[LANDMARK_SIZE * LANDMARK_SIZE * 3];
    private final float[] landmarkCoordsBuf = new float[LANDMARK_COUNT * 3];
    private final float[] landmarkPresenceBuf = new float[1];

    private final Mat rgbMat = new Mat();
    private final Mat letterboxMat = new Mat(DETECTOR_SIZE, DETECTOR_SIZE, CvType.CV_8UC3);
    private final Mat resizedMat = new Mat();
    private final Mat cropMat = new Mat(LANDMARK_SIZE, LANDMARK_SIZE, CvType.CV_8UC3);
    private final byte[] palmByteBuf = new byte[DETECTOR_SIZE * DETECTOR_SIZE * 3];
    private final byte[] cropByteBuf = new byte[LANDMARK_SIZE * LANDMARK_SIZE * 3];

    private HandRoi trackedRoi = null;
    private boolean closed = false;

    public record HandRoi(double cx, double cy, double boxSize, double ux, double uy) {}

    public record DetectionResult(
            boolean hasHand,
            List<HandPoint> landmarks,
            double presenceScore
    ) {
        public static final DetectionResult EMPTY = new DetectionResult(false, List.of(), 0.0);
    }

    public MediaPipeHandTracker() throws IOException {
        this.palmModelFile = extractModel("/models/hand_detector.tflite");
        this.landmarkModelFile = extractModel("/models/hand_landmarks_detector.tflite");

        this.options = TfLiteInterpreterOptionsCreate();
        TfLiteInterpreterOptionsSetNumThreads(options, 4);

        this.palmModel = TfLiteModelCreateFromFile(palmModelFile.toAbsolutePath().toString());
        this.landmarkModel = TfLiteModelCreateFromFile(landmarkModelFile.toAbsolutePath().toString());

        if (palmModel == null || palmModel.isNull() || landmarkModel == null || landmarkModel.isNull()) {
            close();
            throw new IOException("Failed to load MediaPipe TFLite hand models.");
        }

        this.palmInterpreter = TfLiteInterpreterCreate(palmModel, options);
        this.landmarkInterpreter = TfLiteInterpreterCreate(landmarkModel, options);

        if (palmInterpreter == null || palmInterpreter.isNull()
                || landmarkInterpreter == null || landmarkInterpreter.isNull()) {
            close();
            throw new IOException("Failed to create TensorFlow Lite interpreters.");
        }

        if (TfLiteInterpreterAllocateTensors(palmInterpreter) != kTfLiteOk
                || TfLiteInterpreterAllocateTensors(landmarkInterpreter) != kTfLiteOk) {
            close();
            throw new IOException("Failed to allocate TensorFlow Lite tensors.");
        }
    }

    public DetectionResult detect(Mat bgrFrame) {
        if (closed || bgrFrame == null || bgrFrame.empty()) {
            return DetectionResult.EMPTY;
        }

        Imgproc.cvtColor(bgrFrame, rgbMat, Imgproc.COLOR_BGR2RGB);
        int frameW = rgbMat.cols();
        int frameH = rgbMat.rows();

        HandRoi roi = trackedRoi;
        if (roi == null) {
            roi = detectPalmRoi(rgbMat, frameW, frameH);
            if (roi == null) {
                return DetectionResult.EMPTY;
            }
        }

        DetectionResult result = runLandmarkStage(rgbMat, frameW, frameH, roi);
        if (!result.hasHand()) {
            // If temporal ROI lost the hand, re-run full palm detection once on this frame
            if (trackedRoi != null) {
                trackedRoi = null;
                HandRoi freshRoi = detectPalmRoi(rgbMat, frameW, frameH);
                if (freshRoi != null) {
                    result = runLandmarkStage(rgbMat, frameW, frameH, freshRoi);
                }
            }
        }

        if (result.hasHand()) {
            trackedRoi = roiFromLandmarks(result.landmarks(), frameW, frameH);
        } else {
            trackedRoi = null;
        }

        return result;
    }

    public void resetTracking() {
        trackedRoi = null;
    }

    private HandRoi detectPalmRoi(Mat rgb, int frameW, int frameH) {
        double scale = Math.min((double) DETECTOR_SIZE / frameW, (double) DETECTOR_SIZE / frameH);
        int scaledW = Math.max(1, (int) Math.round(frameW * scale));
        int scaledH = Math.max(1, (int) Math.round(frameH * scale));
        int padX = (DETECTOR_SIZE - scaledW) / 2;
        int padY = (DETECTOR_SIZE - scaledH) / 2;

        Imgproc.resize(rgb, resizedMat, new Size(scaledW, scaledH), 0, 0, Imgproc.INTER_LINEAR);
        letterboxMat.setTo(new Scalar(0, 0, 0));
        Mat dstRoi = letterboxMat.submat(padY, padY + scaledH, padX, padX + scaledW);
        resizedMat.copyTo(dstRoi);
        dstRoi.release();

        letterboxMat.get(0, 0, palmByteBuf);
        for (int i = 0; i < palmByteBuf.length; i++) {
            palmInputBuf[i] = (palmByteBuf[i] & 0xFF) / 255.0f;
        }

        TfLiteTensor inputTensor = TfLiteInterpreterGetInputTensor(palmInterpreter, 0);
        new FloatPointer(TfLiteTensorData(inputTensor)).put(palmInputBuf);

        if (TfLiteInterpreterInvoke(palmInterpreter) != kTfLiteOk) {
            return null;
        }

        TfLiteTensor boxesTensor = TfLiteInterpreterGetOutputTensor(palmInterpreter, 0);
        TfLiteTensor scoresTensor = TfLiteInterpreterGetOutputTensor(palmInterpreter, 1);
        new FloatPointer(TfLiteTensorData(boxesTensor)).get(palmBoxesBuf);
        new FloatPointer(TfLiteTensorData(scoresTensor)).get(palmScoresBuf);

        List<PalmDetection> candidates = new ArrayList<>();
        for (int i = 0; i < PalmAnchors.EXPECTED_ANCHOR_COUNT; i++) {
            double score = sigmoid(palmScoresBuf[i]);
            if (score < PALM_SCORE_THRESHOLD) {
                continue;
            }
            PalmAnchors.Anchor anchor = anchors.get(i);
            int base = i * 18;
            double cx = palmBoxesBuf[base] / DETECTOR_SIZE + anchor.xCenter();
            double cy = palmBoxesBuf[base + 1] / DETECTOR_SIZE + anchor.yCenter();
            double w = palmBoxesBuf[base + 2] / DETECTOR_SIZE;
            double h = palmBoxesBuf[base + 3] / DETECTOR_SIZE;
            if (w <= 0 || h <= 0) {
                continue;
            }
            double kp0x = palmBoxesBuf[base + 4] / DETECTOR_SIZE + anchor.xCenter();
            double kp0y = palmBoxesBuf[base + 5] / DETECTOR_SIZE + anchor.yCenter();
            double kp2x = palmBoxesBuf[base + 8] / DETECTOR_SIZE + anchor.xCenter();
            double kp2y = palmBoxesBuf[base + 9] / DETECTOR_SIZE + anchor.yCenter();

            candidates.add(new PalmDetection(score, cx, cy, w, h, kp0x, kp0y, kp2x, kp2y));
        }

        if (candidates.isEmpty()) {
            return null;
        }

        PalmDetection best = weightedNmsBest(candidates);
        if (best == null) {
            return null;
        }

        // Un-letterbox from [0..1] detector space back to frame pixel coordinates
        double normPadX = (double) padX / DETECTOR_SIZE;
        double normPadY = (double) padY / DETECTOR_SIZE;
        double normScaleX = (double) scaledW / DETECTOR_SIZE;
        double normScaleY = (double) scaledH / DETECTOR_SIZE;

        double frameCx = ((best.cx - normPadX) / normScaleX) * frameW;
        double frameCy = ((best.cy - normPadY) / normScaleY) * frameH;
        double frameWBox = (best.w / normScaleX) * frameW;
        double frameHBox = (best.h / normScaleY) * frameH;

        double wristX = ((best.kp0x - normPadX) / normScaleX) * frameW;
        double wristY = ((best.kp0y - normPadY) / normScaleY) * frameH;
        double midX = ((best.kp2x - normPadX) / normScaleX) * frameW;
        double midY = ((best.kp2y - normPadY) / normScaleY) * frameH;

        double vx = midX - wristX;
        double vy = midY - wristY;
        double len = Math.hypot(vx, vy);
        double ux = len > 1e-3 ? vx / len : 0.0;
        double uy = len > 1e-3 ? vy / len : -1.0;

        double boxSize = Math.max(frameWBox, frameHBox) * 2.6;
        double shiftedCx = frameCx + 0.5 * boxSize * ux;
        double shiftedCy = frameCy + 0.5 * boxSize * uy;

        return new HandRoi(shiftedCx, shiftedCy, boxSize, ux, uy);
    }

    private DetectionResult runLandmarkStage(Mat rgb, int frameW, int frameH, HandRoi roi) {
        double half = roi.boxSize() * 0.5;
        double ux = roi.ux();
        double uy = roi.uy();
        // Right vector in image coordinates (+y down) is (-uy, ux)
        double rx = -uy;
        double ry = ux;

        Point srcTopLeft = new Point(roi.cx() - half * rx + half * ux, roi.cy() - half * ry + half * uy);
        Point srcTopRight = new Point(roi.cx() + half * rx + half * ux, roi.cy() + half * ry + half * uy);
        Point srcBottomLeft = new Point(roi.cx() - half * rx - half * ux, roi.cy() - half * ry - half * uy);

        Point dstTopLeft = new Point(0, 0);
        Point dstTopRight = new Point(LANDMARK_SIZE, 0);
        Point dstBottomLeft = new Point(0, LANDMARK_SIZE);

        MatOfPoint2f srcTri = new MatOfPoint2f(srcTopLeft, srcTopRight, srcBottomLeft);
        MatOfPoint2f dstTri = new MatOfPoint2f(dstTopLeft, dstTopRight, dstBottomLeft);
        Mat warp = Imgproc.getAffineTransform(srcTri, dstTri);
        Mat invWarp = Imgproc.getAffineTransform(dstTri, srcTri);

        try {
            Imgproc.warpAffine(
                    rgb,
                    cropMat,
                    warp,
                    new Size(LANDMARK_SIZE, LANDMARK_SIZE),
                    Imgproc.INTER_LINEAR,
                    Core.BORDER_CONSTANT,
                    new Scalar(0, 0, 0)
            );

            cropMat.get(0, 0, cropByteBuf);
            for (int i = 0; i < cropByteBuf.length; i++) {
                landmarkInputBuf[i] = (cropByteBuf[i] & 0xFF) / 255.0f;
            }

            TfLiteTensor inputTensor = TfLiteInterpreterGetInputTensor(landmarkInterpreter, 0);
            new FloatPointer(TfLiteTensorData(inputTensor)).put(landmarkInputBuf);

            if (TfLiteInterpreterInvoke(landmarkInterpreter) != kTfLiteOk) {
                return DetectionResult.EMPTY;
            }

            TfLiteTensor coordsTensor = TfLiteInterpreterGetOutputTensor(landmarkInterpreter, 0);
            TfLiteTensor presenceTensor = TfLiteInterpreterGetOutputTensor(landmarkInterpreter, 1);
            new FloatPointer(TfLiteTensorData(coordsTensor)).get(landmarkCoordsBuf);
            new FloatPointer(TfLiteTensorData(presenceTensor)).get(landmarkPresenceBuf);

            double rawPresence = landmarkPresenceBuf[0];
            double presence = (rawPresence >= 0.0 && rawPresence <= 1.0)
                    ? rawPresence
                    : sigmoid(rawPresence);

            if (presence < PRESENCE_THRESHOLD) {
                return new DetectionResult(false, List.of(), presence);
            }

            double m00 = invWarp.get(0, 0)[0];
            double m01 = invWarp.get(0, 1)[0];
            double m02 = invWarp.get(0, 2)[0];
            double m10 = invWarp.get(1, 0)[0];
            double m11 = invWarp.get(1, 1)[0];
            double m12 = invWarp.get(1, 2)[0];

            List<HandPoint> points = new ArrayList<>(LANDMARK_COUNT);
            for (int i = 0; i < LANDMARK_COUNT; i++) {
                double lx = landmarkCoordsBuf[i * 3];
                double ly = landmarkCoordsBuf[i * 3 + 1];
                double lz = landmarkCoordsBuf[i * 3 + 2] / LANDMARK_SIZE;

                double fx = m00 * lx + m01 * ly + m02;
                double fy = m10 * lx + m11 * ly + m12;
                points.add(new HandPoint(fx / frameW, fy / frameH, lz));
            }

            return new DetectionResult(true, List.copyOf(points), presence);
        } finally {
            srcTri.release();
            dstTri.release();
            warp.release();
            invWarp.release();
        }
    }

    private static HandRoi roiFromLandmarks(List<HandPoint> landmarks, int frameW, int frameH) {
        double minX = Double.POSITIVE_INFINITY;
        double minY = Double.POSITIVE_INFINITY;
        double maxX = Double.NEGATIVE_INFINITY;
        double maxY = Double.NEGATIVE_INFINITY;

        for (HandPoint pt : landmarks) {
            double px = pt.x() * frameW;
            double py = pt.y() * frameH;
            if (px < minX) minX = px;
            if (py < minY) minY = py;
            if (px > maxX) maxX = px;
            if (py > maxY) maxY = py;
        }

        double cx = (minX + maxX) * 0.5;
        double cy = (minY + maxY) * 0.5;
        double boxSize = Math.max(80.0, Math.max(maxX - minX, maxY - minY) * 1.65);

        HandPoint wrist = landmarks.get(0);
        HandPoint middleMcp = landmarks.get(9);
        double vx = (middleMcp.x() - wrist.x()) * frameW;
        double vy = (middleMcp.y() - wrist.y()) * frameH;
        double len = Math.hypot(vx, vy);
        double ux = len > 1e-3 ? vx / len : 0.0;
        double uy = len > 1e-3 ? vy / len : -1.0;

        return new HandRoi(cx + 0.08 * boxSize * ux, cy + 0.08 * boxSize * uy, boxSize, ux, uy);
    }

    private static PalmDetection weightedNmsBest(List<PalmDetection> detections) {
        detections.sort(Comparator.comparingDouble((PalmDetection d) -> d.score).reversed());
        PalmDetection seed = detections.get(0);

        double weightSum = 0.0;
        double wCx = 0.0;
        double wCy = 0.0;
        double wW = 0.0;
        double wH = 0.0;
        double wKp0x = 0.0;
        double wKp0y = 0.0;
        double wKp2x = 0.0;
        double wKp2y = 0.0;

        for (PalmDetection det : detections) {
            if (iou(seed, det) >= NMS_IOU_THRESHOLD || det == seed) {
                double w = det.score;
                weightSum += w;
                wCx += det.cx * w;
                wCy += det.cy * w;
                wW += det.w * w;
                wH += det.h * w;
                wKp0x += det.kp0x * w;
                wKp0y += det.kp0y * w;
                wKp2x += det.kp2x * w;
                wKp2y += det.kp2y * w;
            }
        }

        if (weightSum <= 0.0) {
            return seed;
        }
        return new PalmDetection(
                seed.score,
                wCx / weightSum,
                wCy / weightSum,
                wW / weightSum,
                wH / weightSum,
                wKp0x / weightSum,
                wKp0y / weightSum,
                wKp2x / weightSum,
                wKp2y / weightSum
        );
    }

    private static double iou(PalmDetection a, PalmDetection b) {
        double aMinX = a.cx - a.w * 0.5;
        double aMaxX = a.cx + a.w * 0.5;
        double aMinY = a.cy - a.h * 0.5;
        double aMaxY = a.cy + a.h * 0.5;

        double bMinX = b.cx - b.w * 0.5;
        double bMaxX = b.cx + b.w * 0.5;
        double bMinY = b.cy - b.h * 0.5;
        double bMaxY = b.cy + b.h * 0.5;

        double interW = Math.max(0.0, Math.min(aMaxX, bMaxX) - Math.max(aMinX, bMinX));
        double interH = Math.max(0.0, Math.min(aMaxY, bMaxY) - Math.max(aMinY, bMinY));
        double interArea = interW * interH;
        double unionArea = a.w * a.h + b.w * b.h - interArea;
        return unionArea > 0.0 ? interArea / unionArea : 0.0;
    }

    private static double sigmoid(double x) {
        double clamped = Math.max(-40.0, Math.min(40.0, x));
        return 1.0 / (1.0 + Math.exp(-clamped));
    }

    private static Path extractModel(String resourcePath) throws IOException {
        Path temp = Files.createTempFile("air2048-tflite-", ".tflite");
        temp.toFile().deleteOnExit();
        try (InputStream in = MediaPipeHandTracker.class.getResourceAsStream(resourcePath)) {
            if (in == null) {
                throw new IOException("Missing bundled model resource: " + resourcePath);
            }
            Files.copy(in, temp, StandardCopyOption.REPLACE_EXISTING);
        }
        return temp;
    }

    @Override
    public void close() {
        closed = true;
        if (palmInterpreter != null && !palmInterpreter.isNull()) {
            TfLiteInterpreterDelete(palmInterpreter);
        }
        if (landmarkInterpreter != null && !landmarkInterpreter.isNull()) {
            TfLiteInterpreterDelete(landmarkInterpreter);
        }
        if (palmModel != null && !palmModel.isNull()) {
            TfLiteModelDelete(palmModel);
        }
        if (landmarkModel != null && !landmarkModel.isNull()) {
            TfLiteModelDelete(landmarkModel);
        }
        if (options != null && !options.isNull()) {
            TfLiteInterpreterOptionsDelete(options);
        }
        rgbMat.release();
        letterboxMat.release();
        resizedMat.release();
        cropMat.release();
        try {
            if (palmModelFile != null) Files.deleteIfExists(palmModelFile);
            if (landmarkModelFile != null) Files.deleteIfExists(landmarkModelFile);
        } catch (IOException ignored) {
            // Best-effort cleanup
        }
    }

    private record PalmDetection(
            double score,
            double cx,
            double cy,
            double w,
            double h,
            double kp0x,
            double kp0y,
            double kp2x,
            double kp2y
    ) {}
}

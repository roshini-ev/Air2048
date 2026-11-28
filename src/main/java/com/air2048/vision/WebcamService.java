package com.air2048.vision;

import com.air2048.gesture.GestureController;
import com.air2048.gesture.HandPoint;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.BiConsumer;
import java.util.function.Consumer;
import nu.pattern.OpenCV;
import org.opencv.core.Core;
import org.opencv.core.Mat;
import org.opencv.imgproc.Imgproc;
import org.opencv.videoio.VideoCapture;
import org.opencv.videoio.Videoio;

public final class WebcamService {
    private static volatile boolean openCvLoaded = false;

    private final AtomicInteger sessionCounter = new AtomicInteger(0);
    private final AtomicBoolean running = new AtomicBoolean(false);
    private volatile boolean mirrorCamera = true;
    private volatile Thread workerThread;

    public static synchronized void ensureOpenCvLoaded() {
        if (!openCvLoaded) {
            OpenCV.loadLocally();
            openCvLoaded = true;
        }
    }

    public void setMirrorCamera(boolean mirrorCamera) {
        this.mirrorCamera = mirrorCamera;
    }

    public boolean isRunning() {
        return running.get();
    }

    public synchronized void start(
            BiConsumer<CameraStatus, String> statusCallback,
            Consumer<HandTrackingFrame> frameCallback
    ) {
        stop();
        int sessionId = sessionCounter.incrementAndGet();
        running.set(true);
        statusCallback.accept(CameraStatus.LOADING, "");

        Thread thread = new Thread(() -> runWorker(sessionId, statusCallback, frameCallback),
                "air2048-webcam-worker-" + sessionId);
        thread.setDaemon(true);
        this.workerThread = thread;
        thread.start();
    }

    public synchronized void stop() {
        sessionCounter.incrementAndGet();
        running.set(false);
        Thread t = workerThread;
        workerThread = null;
        if (t != null && t != Thread.currentThread()) {
            try {
                t.join(1200);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        }
    }

    private void runWorker(
            int sessionId,
            BiConsumer<CameraStatus, String> statusCallback,
            Consumer<HandTrackingFrame> frameCallback
    ) {
        VideoCapture capture = null;
        MediaPipeHandTracker tracker = null;
        Mat rawFrame = null;
        Mat procFrame = null;
        Mat bgraFrame = null;

        try {
            ensureOpenCvLoaded();
            if (!isSessionActive(sessionId)) return;

            tracker = new MediaPipeHandTracker();
            if (!isSessionActive(sessionId)) return;

            capture = openDefaultCamera();
            if (capture == null || !capture.isOpened()) {
                statusCallback.accept(
                        CameraStatus.UNAVAILABLE,
                        "No accessible webcam found or camera permission is blocked in OS settings.");
                return;
            }

            capture.set(Videoio.CAP_PROP_FRAME_WIDTH, 640);
            capture.set(Videoio.CAP_PROP_FRAME_HEIGHT, 480);

            rawFrame = new Mat();
            procFrame = new Mat();
            bgraFrame = new Mat();

            // Verify at least one valid frame before marking Ready
            boolean gotFirstFrame = false;
            for (int attempt = 0; attempt < 25 && isSessionActive(sessionId); attempt++) {
                if (capture.read(rawFrame) && !rawFrame.empty()) {
                    gotFirstFrame = true;
                    break;
                }
                Thread.sleep(40);
            }

            if (!gotFirstFrame) {
                if (isSessionActive(sessionId)) {
                    statusCallback.accept(
                            CameraStatus.UNAVAILABLE,
                            "Webcam opened but produced no video frames.");
                }
                return;
            }

            if (!isSessionActive(sessionId)) return;
            statusCallback.accept(CameraStatus.READY, "");

            long fpsWindowStart = System.nanoTime();
            int fpsFrames = 0;
            int currentFps = 0;

            while (isSessionActive(sessionId)) {
                if (!capture.read(rawFrame) || rawFrame.empty()) {
                    Thread.sleep(15);
                    continue;
                }

                if (mirrorCamera) {
                    Core.flip(rawFrame, procFrame, 1);
                } else {
                    rawFrame.copyTo(procFrame);
                }

                MediaPipeHandTracker.DetectionResult detection = tracker.detect(procFrame);
                Imgproc.cvtColor(procFrame, bgraFrame, Imgproc.COLOR_BGR2BGRA);

                int width = bgraFrame.cols();
                int height = bgraFrame.rows();
                byte[] bgraBytes = new byte[width * height * 4];
                bgraFrame.get(0, 0, bgraBytes);

                fpsFrames++;
                long nowNs = System.nanoTime();
                if (nowNs - fpsWindowStart >= 500_000_000L) {
                    currentFps = (int) Math.round((fpsFrames * 1_000_000_000.0) / (nowNs - fpsWindowStart));
                    fpsFrames = 0;
                    fpsWindowStart = nowNs;
                }

                double pinchDist = Double.POSITIVE_INFINITY;
                List<HandPoint> landmarks = detection.landmarks();
                if (detection.hasHand() && landmarks.size() > 8) {
                    pinchDist = GestureController.computePinchDistance(landmarks.get(8), landmarks.get(4));
                }

                frameCallback.accept(new HandTrackingFrame(
                        bgraBytes,
                        width,
                        height,
                        detection.hasHand(),
                        landmarks,
                        pinchDist,
                        currentFps
                ));

                // Target ~30-35 FPS ceiling to keep CPU cool and UI snappy
                Thread.sleep(8);
            }
        } catch (InterruptedException ignored) {
            Thread.currentThread().interrupt();
        } catch (Throwable ex) {
            if (isSessionActive(sessionId)) {
                statusCallback.accept(
                        CameraStatus.UNAVAILABLE,
                        "Webcam/hand-tracking error: " + ex.getMessage());
            }
        } finally {
            running.set(false);
            if (rawFrame != null) rawFrame.release();
            if (procFrame != null) procFrame.release();
            if (bgraFrame != null) bgraFrame.release();
            if (capture != null && capture.isOpened()) {
                capture.release();
            }
            if (tracker != null) {
                tracker.close();
            }
        }
    }

    private boolean isSessionActive(int sessionId) {
        return running.get() && sessionCounter.get() == sessionId && !Thread.currentThread().isInterrupted();
    }

    private static VideoCapture openDefaultCamera() {
        // DirectShow opens webcams rapidly on Windows; fall back to default backend if unavailable
        VideoCapture cap = new VideoCapture(0, Videoio.CAP_DSHOW);
        if (cap.isOpened()) {
            return cap;
        }
        cap.release();

        VideoCapture fallback = new VideoCapture(0);
        if (fallback.isOpened()) {
            return fallback;
        }
        fallback.release();
        return null;
    }
}

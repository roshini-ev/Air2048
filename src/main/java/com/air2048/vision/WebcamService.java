package com.air2048.vision;

import com.air2048.gesture.GestureController;
import com.air2048.gesture.HandPoint;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import java.util.concurrent.locks.Condition;
import java.util.concurrent.locks.ReentrantLock;
import java.util.function.BiConsumer;
import java.util.function.Consumer;
import nu.pattern.OpenCV;
import org.opencv.core.Core;
import org.opencv.core.Mat;
import org.opencv.core.Size;
import org.opencv.imgproc.Imgproc;
import org.opencv.videoio.VideoCapture;
import org.opencv.videoio.Videoio;

public final class WebcamService {
    public static final int TARGET_CAPTURE_WIDTH = 640;
    public static final int TARGET_CAPTURE_HEIGHT = 480;
    public static final int PREVIEW_WIDTH = 320;
    public static final int PREVIEW_HEIGHT = 240;
    private static final long PREVIEW_INTERVAL_NS = 36_000_000L; // ~25-28 FPS preview cadence without 30Hz aliasing

    private static volatile boolean openCvLoaded = false;

    private final AtomicInteger sessionCounter = new AtomicInteger(0);
    private final AtomicBoolean running = new AtomicBoolean(false);
    private volatile boolean mirrorCamera = true;

    private final ReentrantLock inferenceLock = new ReentrantLock();
    private final Condition frameReadyCond = inferenceLock.newCondition();
    private Mat pendingInferenceMat;
    private boolean hasPendingFrame = false;
    private long pendingCaptureTimestampNs = 0L;

    private final AtomicInteger latestCaptureFps = new AtomicInteger(0);
    private final AtomicReference<TrackingSnapshot> latestTracking =
            new AtomicReference<>(TrackingSnapshot.EMPTY);

    private volatile Thread captureThread;
    private volatile Thread inferenceThread;

    private record TrackingSnapshot(
            boolean hasHand,
            List<HandPoint> landmarks,
            double pinchDistance,
            long captureTimestampNs,
            double inferenceMs
    ) {
        static final TrackingSnapshot EMPTY =
                new TrackingSnapshot(false, List.of(), Double.POSITIVE_INFINITY, 0L, 0.0);
    }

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
        latestCaptureFps.set(0);
        latestTracking.set(TrackingSnapshot.EMPTY);

        inferenceLock.lock();
        try {
            hasPendingFrame = false;
            pendingCaptureTimestampNs = 0L;
        } finally {
            inferenceLock.unlock();
        }

        statusCallback.accept(CameraStatus.LOADING, "");

        Thread capThread = new Thread(
                () -> runCaptureWorker(sessionId, statusCallback, frameCallback),
                "air2048-webcam-capture-" + sessionId);
        capThread.setDaemon(true);

        Thread infThread = new Thread(
                () -> runInferenceWorker(sessionId, statusCallback, frameCallback),
                "air2048-hand-inference-" + sessionId);
        infThread.setDaemon(true);
        infThread.setPriority(Thread.NORM_PRIORITY - 1);

        this.captureThread = capThread;
        this.inferenceThread = infThread;

        infThread.start();
        capThread.start();
    }

    public synchronized void stop() {
        sessionCounter.incrementAndGet();
        running.set(false);

        inferenceLock.lock();
        try {
            hasPendingFrame = false;
            frameReadyCond.signalAll();
        } finally {
            inferenceLock.unlock();
        }

        Thread cap = captureThread;
        Thread inf = inferenceThread;
        captureThread = null;
        inferenceThread = null;

        joinThread(cap);
        joinThread(inf);

        inferenceLock.lock();
        try {
            if (pendingInferenceMat != null) {
                pendingInferenceMat.release();
                pendingInferenceMat = null;
            }
        } finally {
            inferenceLock.unlock();
        }
    }

    private static void joinThread(Thread t) {
        if (t != null && t != Thread.currentThread()) {
            try {
                t.join(1500);
                if (t.isAlive()) {
                    t.interrupt();
                    t.join(500);
                }
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        }
    }

    private void runCaptureWorker(
            int sessionId,
            BiConsumer<CameraStatus, String> statusCallback,
            Consumer<HandTrackingFrame> frameCallback
    ) {
        VideoCapture capture = null;
        Mat rawFrame = null;
        Mat scaledFrame = null;
        Mat mirroredFrame = null;
        Mat previewBgr = null;
        Mat previewBgra = null;

        try {
            ensureOpenCvLoaded();
            if (!isSessionActive(sessionId)) return;

            capture = openDefaultCamera();
            if (capture == null || !capture.isOpened()) {
                failSession(sessionId, statusCallback,
                        "No accessible webcam found or camera permission is blocked in OS settings.");
                return;
            }

            capture.set(Videoio.CAP_PROP_FRAME_WIDTH, TARGET_CAPTURE_WIDTH);
            capture.set(Videoio.CAP_PROP_FRAME_HEIGHT, TARGET_CAPTURE_HEIGHT);
            capture.set(Videoio.CAP_PROP_BUFFERSIZE, 1);

            rawFrame = new Mat();
            scaledFrame = new Mat();
            mirroredFrame = new Mat();
            previewBgr = new Mat();
            previewBgra = new Mat();

            boolean gotFirstFrame = false;
            for (int attempt = 0; attempt < 25 && isSessionActive(sessionId); attempt++) {
                if (capture.read(rawFrame) && !rawFrame.empty()) {
                    gotFirstFrame = true;
                    break;
                }
                Thread.sleep(30);
            }

            if (!gotFirstFrame) {
                if (isSessionActive(sessionId)) {
                    failSession(sessionId, statusCallback,
                            "Webcam opened but produced no video frames.");
                }
                return;
            }

            // Drain a few initial frames so camera stream & auto-exposure stabilize before READY
            for (int w = 0; w < 4 && isSessionActive(sessionId); w++) {
                capture.read(rawFrame);
            }
            if (!isSessionActive(sessionId)) return;
            statusCallback.accept(CameraStatus.READY, "");

            final Size targetCaptureSize = new Size(TARGET_CAPTURE_WIDTH, TARGET_CAPTURE_HEIGHT);
            final Size previewSize = new Size(PREVIEW_WIDTH, PREVIEW_HEIGHT);
            final byte[][] previewRing = {
                    new byte[PREVIEW_WIDTH * PREVIEW_HEIGHT * 4],
                    new byte[PREVIEW_WIDTH * PREVIEW_HEIGHT * 4]
            };
            int ringIdx = 0;

            long fpsWindowStart = System.nanoTime();
            int fpsFrames = 0;
            long nextPreviewEmitNs = 0L;

            while (isSessionActive(sessionId)) {
                if (!capture.read(rawFrame) || rawFrame.empty()) {
                    Thread.sleep(10);
                    continue;
                }

                long captureNs = System.nanoTime();

                Mat normalizedFrame = rawFrame;
                if (rawFrame.cols() > TARGET_CAPTURE_WIDTH || rawFrame.rows() > TARGET_CAPTURE_HEIGHT) {
                    Imgproc.resize(rawFrame, scaledFrame, targetCaptureSize, 0, 0, Imgproc.INTER_LINEAR);
                    normalizedFrame = scaledFrame;
                }

                Mat procFrame = normalizedFrame;
                if (mirrorCamera) {
                    Core.flip(normalizedFrame, mirroredFrame, 1);
                    procFrame = mirroredFrame;
                }

                // Latest-frame-only slot for serialized hand inference (overwrites older unprocessed frames)
                inferenceLock.lock();
                try {
                    if (pendingInferenceMat == null) {
                        pendingInferenceMat = new Mat();
                    }
                    procFrame.copyTo(pendingInferenceMat);
                    pendingCaptureTimestampNs = captureNs;
                    hasPendingFrame = true;
                    frameReadyCond.signal();
                } finally {
                    inferenceLock.unlock();
                }

                fpsFrames++;
                if (captureNs - fpsWindowStart >= 500_000_000L) {
                    int fps = (int) Math.round((fpsFrames * 1_000_000_000.0) / (captureNs - fpsWindowStart));
                    latestCaptureFps.set(fps);
                    fpsFrames = 0;
                    fpsWindowStart = captureNs;
                }

                // Limit preview image conversion & JavaFX upload to 25 FPS using a phase accumulator
                if (captureNs >= nextPreviewEmitNs) {
                    if (nextPreviewEmitNs == 0L || captureNs - nextPreviewEmitNs > PREVIEW_INTERVAL_NS) {
                        nextPreviewEmitNs = captureNs + PREVIEW_INTERVAL_NS;
                    } else {
                        nextPreviewEmitNs += PREVIEW_INTERVAL_NS;
                    }
                    Imgproc.resize(procFrame, previewBgr, previewSize, 0, 0, Imgproc.INTER_LINEAR);
                    Imgproc.cvtColor(previewBgr, previewBgra, Imgproc.COLOR_BGR2BGRA);

                    byte[] buf = previewRing[ringIdx];
                    ringIdx ^= 1;
                    previewBgra.get(0, 0, buf);

                    TrackingSnapshot snap = latestTracking.get();
                    frameCallback.accept(new HandTrackingFrame(
                            buf,
                            PREVIEW_WIDTH,
                            PREVIEW_HEIGHT,
                            true,
                            snap.hasHand(),
                            snap.landmarks(),
                            snap.pinchDistance(),
                            latestCaptureFps.get(),
                            snap.captureTimestampNs(),
                            snap.inferenceMs()
                    ));
                }
            }
        } catch (InterruptedException ignored) {
            Thread.currentThread().interrupt();
        } catch (Throwable ex) {
            failSession(sessionId, statusCallback,
                    "Webcam capture error: " + ex.getMessage());
        } finally {
            if (rawFrame != null) rawFrame.release();
            if (scaledFrame != null) scaledFrame.release();
            if (mirroredFrame != null) mirroredFrame.release();
            if (previewBgr != null) previewBgr.release();
            if (previewBgra != null) previewBgra.release();
            if (capture != null && capture.isOpened()) {
                capture.release();
            }
        }
    }

    private void runInferenceWorker(
            int sessionId,
            BiConsumer<CameraStatus, String> statusCallback,
            Consumer<HandTrackingFrame> frameCallback
    ) {
        MediaPipeHandTracker tracker = null;
        Mat workingMat = null;

        try {
            ensureOpenCvLoaded();
            if (!isSessionActive(sessionId)) return;

            workingMat = new Mat();
            tracker = new MediaPipeHandTracker();

            while (isSessionActive(sessionId)) {
                long captureTsNs;
                inferenceLock.lock();
                try {
                    while (!hasPendingFrame && isSessionActive(sessionId)) {
                        frameReadyCond.await();
                    }
                    if (!isSessionActive(sessionId) || pendingInferenceMat == null || pendingInferenceMat.empty()) {
                        continue;
                    }
                    pendingInferenceMat.copyTo(workingMat);
                    captureTsNs = pendingCaptureTimestampNs;
                    hasPendingFrame = false;
                } finally {
                    inferenceLock.unlock();
                }

                long infStartNs = System.nanoTime();
                MediaPipeHandTracker.DetectionResult detection = tracker.detect(workingMat);
                double inferenceMs = (System.nanoTime() - infStartNs) / 1_000_000.0;

                double pinchDist = Double.POSITIVE_INFINITY;
                List<HandPoint> landmarks = detection.landmarks();
                if (detection.hasHand() && landmarks.size() > 8) {
                    pinchDist = GestureController.computePinchDistance(landmarks.get(8), landmarks.get(4));
                }

                latestTracking.set(new TrackingSnapshot(
                        detection.hasHand(),
                        landmarks,
                        pinchDist,
                        captureTsNs,
                        inferenceMs
                ));

                // Emit immediate tracking-only update so hand cursor & pinch stay responsive
                frameCallback.accept(new HandTrackingFrame(
                        null,
                        0,
                        0,
                        false,
                        detection.hasHand(),
                        landmarks,
                        pinchDist,
                        latestCaptureFps.get(),
                        captureTsNs,
                        inferenceMs
                ));
            }
        } catch (InterruptedException ignored) {
            Thread.currentThread().interrupt();
        } catch (Throwable ex) {
            failSession(sessionId, statusCallback,
                    "Hand-tracking error: " + ex.getMessage());
        } finally {
            if (workingMat != null) {
                workingMat.release();
            }
            if (tracker != null) {
                tracker.close();
            }
        }
    }

    private void failSession(
            int sessionId,
            BiConsumer<CameraStatus, String> statusCallback,
            String message
    ) {
        if (isSessionActive(sessionId)) {
            running.set(false);
            inferenceLock.lock();
            try {
                frameReadyCond.signalAll();
            } finally {
                inferenceLock.unlock();
            }
            statusCallback.accept(CameraStatus.UNAVAILABLE, message);
        }
    }

    private boolean isSessionActive(int sessionId) {
        return running.get() && sessionCounter.get() == sessionId && !Thread.currentThread().isInterrupted();
    }

    private static VideoCapture openDefaultCamera() {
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

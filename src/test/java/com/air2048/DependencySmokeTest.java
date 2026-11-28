package com.air2048;

import static org.bytedeco.tensorflowlite.global.tensorflowlite.*;
import static org.junit.jupiter.api.Assertions.*;

import com.air2048.vision.MediaPipeHandTracker;
import com.air2048.vision.PalmAnchors;
import com.air2048.vision.WebcamService;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import nu.pattern.OpenCV;
import org.bytedeco.tensorflowlite.TfLiteInterpreter;
import org.bytedeco.tensorflowlite.TfLiteInterpreterOptions;
import org.bytedeco.tensorflowlite.TfLiteModel;
import org.bytedeco.tensorflowlite.TfLiteTensor;
import org.junit.jupiter.api.Test;
import org.opencv.core.CvType;
import org.opencv.core.Mat;
import org.opencv.core.Scalar;

class DependencySmokeTest {

    @Test
    void openCvLoadsOnJava21Windows() {
        OpenCV.loadLocally();
        Mat mat = new Mat(4, 4, CvType.CV_8UC3);
        assertEquals(4, mat.rows());
        assertEquals(4, mat.cols());
        mat.release();
    }

    @Test
    void tfliteLoadsMediaPipeHandModelsAndReportsShapes() throws Exception {
        inspectModel("/models/hand_detector.tflite");
        inspectModel("/models/hand_landmarks_detector.tflite");
    }

    @Test
    void palmAnchorsMatchExpectedCountAndTrackerHandlesBlankFrame() throws Exception {
        WebcamService.ensureOpenCvLoaded();
        assertEquals(PalmAnchors.EXPECTED_ANCHOR_COUNT, PalmAnchors.generate().size());
        try (MediaPipeHandTracker tracker = new MediaPipeHandTracker()) {
            Mat blank = new Mat(480, 640, CvType.CV_8UC3, new Scalar(0, 0, 0));
            MediaPipeHandTracker.DetectionResult res = tracker.detect(blank);
            assertFalse(res.hasHand());
            blank.release();
        }
    }

    private void inspectModel(String resourcePath) throws Exception {
        Path temp = Files.createTempFile("air2048-model-", ".tflite");
        temp.toFile().deleteOnExit();
        try (InputStream in = getClass().getResourceAsStream(resourcePath)) {
            assertNotNull(in, "Missing resource: " + resourcePath);
            Files.copy(in, temp, StandardCopyOption.REPLACE_EXISTING);
        }

        TfLiteModel model = TfLiteModelCreateFromFile(temp.toAbsolutePath().toString());
        assertFalse(model == null || model.isNull(), "Failed to load " + resourcePath);

        TfLiteInterpreterOptions options = TfLiteInterpreterOptionsCreate();
        TfLiteInterpreterOptionsSetNumThreads(options, 2);
        TfLiteInterpreter interpreter = TfLiteInterpreterCreate(model, options);
        assertFalse(interpreter == null || interpreter.isNull());
        assertEquals(kTfLiteOk, TfLiteInterpreterAllocateTensors(interpreter));

        int inCount = TfLiteInterpreterGetInputTensorCount(interpreter);
        int outCount = TfLiteInterpreterGetOutputTensorCount(interpreter);
        System.out.println("=== Model: " + resourcePath + " ===");
        for (int i = 0; i < inCount; i++) {
            TfLiteTensor t = TfLiteInterpreterGetInputTensor(interpreter, i);
            System.out.println("  Input[" + i + "] name=" + TfLiteTensorName(t).getString() + " shape=" + shapeString(t));
        }
        for (int i = 0; i < outCount; i++) {
            TfLiteTensor t = TfLiteInterpreterGetOutputTensor(interpreter, i);
            System.out.println("  Output[" + i + "] name=" + TfLiteTensorName(t).getString() + " shape=" + shapeString(t));
        }

        assertTrue(inCount >= 1);
        assertTrue(outCount >= 2);

        TfLiteInterpreterDelete(interpreter);
        TfLiteInterpreterOptionsDelete(options);
        TfLiteModelDelete(model);
    }

    private String shapeString(TfLiteTensor tensor) {
        int dims = TfLiteTensorNumDims(tensor);
        StringBuilder sb = new StringBuilder("[");
        for (int d = 0; d < dims; d++) {
            if (d > 0) sb.append(", ");
            sb.append(TfLiteTensorDim(tensor, d));
        }
        sb.append("]");
        return sb.toString();
    }
}

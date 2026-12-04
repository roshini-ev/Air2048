import { FilesetResolver, HandLandmarker } from '@mediapipe/tasks-vision';

export const QUALITY_PRESETS = {
  eco: { width: 480, height: 360, intervalMs: 66 }, // ~15 FPS
  balanced: { width: 640, height: 480, intervalMs: 50 }, // ~20 FPS
  smooth: { width: 640, height: 480, intervalMs: 33 } // ~30 FPS
};

export const CAMERA_STATUS = {
  OFF: 'OFF',
  LOADING: 'LOADING',
  READY: 'READY',
  DENIED: 'DENIED',
  UNAVAILABLE: 'UNAVAILABLE'
};

function resolveAssetUrl(relativePath) {
  const base = import.meta.env.BASE_URL || './';
  if (base.startsWith('/')) {
    return new URL(`${base}${relativePath}`, window.location.origin).href;
  }
  return new URL(`./${relativePath}`, window.location.href).href;
}

/**
 * Manages browser getUserMedia camera access and throttled non-overlapping
 * MediaPipe HandLandmarker inference for desktop & mobile browsers.
 */
export class WebHandTracker {
  constructor({ videoEl, onStatus, onResult }) {
    this.videoEl = videoEl;
    this.onStatus = onStatus;
    this.onResult = onResult;

    this.stream = null;
    this.handLandmarker = null;
    this.running = false;
    this.rafId = 0;
    this.inferring = false;
    this.lastVideoTime = -1;
    this.lastDetectTimestampMs = 0;
    this.lastRunWallMs = 0;
    this.quality = 'balanced';
    this.sessionToken = 0;
  }

  setQuality(quality) {
    this.quality = QUALITY_PRESETS[quality] ? quality : 'balanced';
  }

  isRunning() {
    return this.running;
  }

  async start(quality = this.quality) {
    this.setQuality(quality);
    this.stop({ emitStatus: false });
    const token = ++this.sessionToken;
    this.running = true;

    if (!window.isSecureContext && !['localhost', '127.0.0.1'].includes(window.location.hostname)) {
      this.running = false;
      this.onStatus(
        CAMERA_STATUS.UNAVAILABLE,
        'Camera access requires HTTPS or localhost. Touch & keyboard controls remain active.'
      );
      return;
    }

    if (!navigator.mediaDevices || typeof navigator.mediaDevices.getUserMedia !== 'function') {
      this.running = false;
      this.onStatus(
        CAMERA_STATUS.UNAVAILABLE,
        'Camera API is not supported in this browser. Touch & keyboard controls remain active.'
      );
      return;
    }

    this.onStatus(CAMERA_STATUS.LOADING, 'Requesting camera access and loading hand tracking...');

    const preset = QUALITY_PRESETS[this.quality];
    let stream;
    try {
      stream = await navigator.mediaDevices.getUserMedia({
        audio: false,
        video: {
          facingMode: { ideal: 'user' },
          width: { ideal: preset.width },
          height: { ideal: preset.height }
        }
      });
    } catch (err) {
      if (token !== this.sessionToken) return;
      this.running = false;
      const name = err && err.name ? err.name : '';
      if (name === 'NotAllowedError' || name === 'PermissionDeniedError' || name === 'SecurityError') {
        this.onStatus(
          CAMERA_STATUS.DENIED,
          'Camera permission denied. Allow camera access or play with touch & keyboard.'
        );
      } else {
        this.onStatus(
          CAMERA_STATUS.UNAVAILABLE,
          'No accessible camera detected. Touch & keyboard controls remain active.'
        );
      }
      return;
    }

    if (token !== this.sessionToken || !this.running) {
      stream.getTracks().forEach((t) => t.stop());
      return;
    }

    this.stream = stream;
    this.videoEl.srcObject = stream;
    this.videoEl.setAttribute('playsinline', '');
    this.videoEl.muted = true;

    try {
      await this.videoEl.play();
    } catch {
      // Some browsers resolve play() automatically once metadata loads
    }

    try {
      await this.ensureLandmarker();
    } catch (err) {
      if (token !== this.sessionToken) return;
      this.stop({ emitStatus: false });
      this.onStatus(
        CAMERA_STATUS.UNAVAILABLE,
        `Failed to initialize MediaPipe Hand Landmarker: ${err?.message || 'Unknown error'}`
      );
      return;
    }

    if (token !== this.sessionToken || !this.running) {
      this.stop({ emitStatus: false });
      return;
    }

    this.lastVideoTime = -1;
    this.lastRunWallMs = 0;
    this.onStatus(CAMERA_STATUS.READY, '');
    this.scheduleNextFrame();
  }

  async ensureLandmarker() {
    if (this.handLandmarker) {
      return this.handLandmarker;
    }
    const wasmPath = resolveAssetUrl('mediapipe/wasm');
    const modelPath = resolveAssetUrl('mediapipe/models/hand_landmarker.task');
    const vision = await FilesetResolver.forVisionTasks(wasmPath);

    try {
      this.handLandmarker = await HandLandmarker.createFromOptions(vision, {
        baseOptions: {
          modelAssetPath: modelPath,
          delegate: 'GPU'
        },
        runningMode: 'VIDEO',
        numHands: 1,
        minHandDetectionConfidence: 0.5,
        minHandPresenceConfidence: 0.5,
        minTrackingConfidence: 0.5
      });
    } catch {
      // Fallback to CPU delegate when WebGL GPU delegate is unsupported
      this.handLandmarker = await HandLandmarker.createFromOptions(vision, {
        baseOptions: {
          modelAssetPath: modelPath,
          delegate: 'CPU'
        },
        runningMode: 'VIDEO',
        numHands: 1,
        minHandDetectionConfidence: 0.5,
        minHandPresenceConfidence: 0.5,
        minTrackingConfidence: 0.5
      });
    }
    return this.handLandmarker;
  }

  scheduleNextFrame() {
    if (!this.running) return;
    this.rafId = window.requestAnimationFrame((nowMs) => this.processLoop(nowMs));
  }

  processLoop(nowMs) {
    if (!this.running) return;

    const preset = QUALITY_PRESETS[this.quality];
    const video = this.videoEl;

    if (
      !this.inferring &&
      this.handLandmarker &&
      video &&
      video.readyState >= 2 &&
      video.videoWidth > 0 &&
      video.currentTime !== this.lastVideoTime &&
      nowMs - this.lastRunWallMs >= preset.intervalMs
    ) {
      this.inferring = true;
      this.lastVideoTime = video.currentTime;
      this.lastRunWallMs = nowMs;

      try {
        const ts = Math.max(this.lastDetectTimestampMs + 1, Math.round(performance.now()));
        this.lastDetectTimestampMs = ts;
        const result = this.handLandmarker.detectForVideo(video, ts);
        const rawLandmarks = result?.landmarks?.[0] || null;
        this.onResult({
          hasHand: Boolean(rawLandmarks && rawLandmarks.length >= 21),
          landmarks: rawLandmarks || [],
          timestampMs: ts
        });
      } catch (err) {
        console.warn('Hand tracking frame skipped:', err);
      } finally {
        this.inferring = false;
      }
    }

    this.scheduleNextFrame();
  }

  stop({ emitStatus = true } = {}) {
    this.sessionToken++;
    this.running = false;
    this.inferring = false;

    if (this.rafId) {
      window.cancelAnimationFrame(this.rafId);
      this.rafId = 0;
    }

    if (this.stream) {
      for (const track of this.stream.getTracks()) {
        try {
          track.stop();
        } catch {
          // Ignore track stop failures during cleanup
        }
      }
      this.stream = null;
    }

    if (this.videoEl) {
      this.videoEl.srcObject = null;
    }

    if (emitStatus) {
      this.onStatus(CAMERA_STATUS.OFF, '');
    }
  }
}

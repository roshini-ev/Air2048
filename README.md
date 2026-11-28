# Air 2048

A native Java 21 desktop 2048 puzzle game controlled by webcam hand gestures, keyboard, or mouse.

## Tech Stack

- **Java 21** & **JavaFX 21** (`javafx-controls`, `javafx-graphics`)
- **Maven** for build and dependency management
- **OpenCV 4.9.0** (`org.openpnp:opencv`) for local webcam capture
- **TensorFlow Lite** (`org.bytedeco:tensorflow-lite`) running bundled MediaPipe palm detection (`hand_detector.tflite`) and 21-keypoint hand landmark (`hand_landmarks_detector.tflite`) models
- **JUnit 5** for unit and integration tests

## Features

- **Mode A — Gesture Swipe (Classic 2048):** Standard 4×4 sliding and single-merge-per-tile rules controlled via pinch-and-swipe or quick open-hand flicks.
- **Mode B — Pinch & Drag (Custom Mode):** Custom mode inspired by 2048 where you pinch a tile to grab it and drag it into an adjacent empty or matching-value cell.
- **Webcam Hand Tracking:** Live camera preview with landmark overlay (thumb tip landmark 4 & index tip landmark 8), subtle screen cursor overlay, configurable pinch threshold, cursor smoothing, and camera mirror toggle.
- **Keyboard & Mouse Fallbacks:** Arrow keys / `WASD`, mouse drag on the board, `Z` / `Ctrl+Z` (Undo up to 50 moves), `R` (Restart), win overlay (`Continue` / `New Game`), game-over detection, and persistent best score & settings via Java `Preferences`.

## Requirements

- **JDK 21**
- **Apache Maven 3.8+**
- Optional: A connected webcam for hand-gesture mode (the game is fully playable with keyboard and mouse without a camera).

## Run Locally

```bash
mvn test
mvn javafx:run
```

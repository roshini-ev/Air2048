# Air 2048

Play 2048 in your browser or as a native Java 21 desktop application using **webcam hand gestures**, **touch swipes**, **mouse**, or **keyboard controls**.

**Live Web Game (GitHub Pages):** https://roshini-ev.github.io/Air2048/

---

## Architecture Overview

Air 2048 keeps its authoritative game and gesture logic in Java 21 and reuses it across both platforms:

- **Core Java Engine (`src/main/java/com/air2048/game`, `model`, `gesture`):**
  - `GameEngine.java`, `GameState.java`, `Tile.java`, `GestureController.java` implement 4×4 sliding, single-merge-per-tile rules, custom Pinch & Drag cell moves, 50-move Undo history, score/best score tracking, win (`2048`) & game-over detection, and pinch/drag hysteresis.
- **Browser Version (`web/` + `web-engine/`):**
  - **TeaVM (`web-engine/pom.xml`):** Compiles the actual Java `GameEngine` and `GestureController` classes directly into an ES2015 JavaScript module (`web/src/generated/air2048-engine.js`) — no duplicated game rules.
  - **MediaPipe Tasks Vision (`@mediapipe/tasks-vision`):** Runs real-time hand landmark detection locally in Chrome, Edge, and mobile browsers with self-hosted WASM and `hand_landmarker.task` assets.
  - **No External Server Needed:** Single-player gameplay, `localStorage` best score/settings persistence, and hand tracking run entirely client-side over HTTPS, making it compatible with static GitHub Pages hosting and standalone Nginx Docker containers.
- **Desktop Version (`pom.xml`, `src/main/java/com/air2048/ui`, `vision`):**
  - The original Java 21 + JavaFX + OpenCV + TensorFlow Lite desktop application remains preserved and runnable via `mvn javafx:run`.

---

## Play in Browser (Local Development)

### Prerequisites
- **JDK 21** + **Maven 3.8+** (optional if using pre-generated `web/src/generated/air2048-engine.js`)
- **Node.js 20+** and **npm**

```bash
# 1. (Optional) Recompile Java GameEngine & GestureController to JS via TeaVM
mvn -f web-engine/pom.xml process-classes

# 2. Install frontend dependencies & prepare MediaPipe WASM/model assets
cd web
npm install

# 3. Start local dev server
npm run dev
```

Open `http://localhost:5173` in Chrome or Edge. *(Note: Browsers require `localhost` or `HTTPS` for webcam access; touch and keyboard controls work everywhere.)*

### Production Build & Web Tests

```bash
cd web
npm test                       # Vitest unit tests against TeaVM-compiled Java engine
VITE_BASE_PATH=/Air2048/ npm run build   # GitHub Pages subpath build
```

---

## Docker Setup

Docker builds both the TeaVM Java engine and the Vite frontend in a multi-stage build and serves the static bundle via `nginx:1.27-alpine` with `.wasm` / `.task` MIME types and `/healthz` checks.

### Build & Run with Docker Compose

```bash
# Build production image
docker compose build

# Start container in detached mode (serves on http://localhost:8080)
docker compose up -d

# Check container status & health
docker compose ps

# Stop and remove container
docker compose down
```

Optional custom port:
```bash
AIR2048_PORT=3000 docker compose up -d
```

> **Note:** For mobile/remote camera access outside `localhost`, terminate TLS/HTTPS in front of the Nginx container (e.g. Caddy, Nginx reverse proxy, or Cloudflare Tunnel) because browsers restrict `getUserMedia()` to HTTPS origins.

---

## Desktop JavaFX Application (Preserved)

```bash
mvn test
mvn javafx:run
```

---

## GitHub Pages Deployment

`.github/workflows/deploy-pages.yml` automatically runs on every push to `main`:
1. Runs `mvn -B test` (existing JUnit 5 suite)
2. Compiles Java game/gesture engine with TeaVM (`mvn -f web-engine/pom.xml -B process-classes`)
3. Runs Vitest unit tests (`npm test`)
4. Builds `web/dist` with `VITE_BASE_PATH=/Air2048/`
5. Deploys to GitHub Pages (`https://roshini-ev.github.io/Air2048/`)

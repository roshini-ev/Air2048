import fs from 'node:fs';
import path from 'node:path';
import { fileURLToPath } from 'node:url';

const __dirname = path.dirname(fileURLToPath(import.meta.url));
const webRoot = path.resolve(__dirname, '..');
const srcWasmDir = path.join(webRoot, 'node_modules', '@mediapipe', 'tasks-vision', 'wasm');
const destWasmDir = path.join(webRoot, 'public', 'mediapipe', 'wasm');
const destModelPath = path.join(webRoot, 'public', 'mediapipe', 'models', 'hand_landmarker.task');

const MODEL_URL =
  'https://storage.googleapis.com/mediapipe-models/hand_landmarker/hand_landmarker/float16/1/hand_landmarker.task';

if (fs.existsSync(srcWasmDir)) {
  fs.mkdirSync(destWasmDir, { recursive: true });
  for (const file of fs.readdirSync(srcWasmDir)) {
    fs.copyFileSync(path.join(srcWasmDir, file), path.join(destWasmDir, file));
  }
  console.log(`Copied MediaPipe WASM files to ${destWasmDir}`);
} else {
  console.warn(`Warning: MediaPipe WASM directory not found at ${srcWasmDir}`);
}

fs.mkdirSync(path.dirname(destModelPath), { recursive: true });
if (!fs.existsSync(destModelPath) || fs.statSync(destModelPath).size < 1_000_000) {
  console.log(`Downloading hand_landmarker.task from ${MODEL_URL}...`);
  const res = await fetch(MODEL_URL);
  if (!res.ok) {
    throw new Error(`Failed to download hand_landmarker.task: HTTP ${res.status}`);
  }
  const buf = Buffer.from(await res.arrayBuffer());
  fs.writeFileSync(destModelPath, buf);
  console.log(`Saved hand_landmarker.task (${buf.length} bytes)`);
} else {
  console.log(`hand_landmarker.task already present (${fs.statSync(destModelPath).size} bytes)`);
}

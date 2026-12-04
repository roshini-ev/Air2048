import './styles.css';
import * as engine from './engineAdapter.js';
import { CAMERA_STATUS, WebHandTracker } from './handTracker.js';

const STORAGE_BEST_KEY = 'air2048.bestScore';
const STORAGE_SETTINGS_KEY = 'air2048.settings';

const HAND_CONNECTIONS = [
  [0, 1], [1, 2], [2, 3], [3, 4],
  [0, 5], [5, 6], [6, 7], [7, 8],
  [5, 9], [9, 10], [10, 11], [11, 12],
  [9, 13], [13, 14], [14, 15], [15, 16],
  [13, 17], [17, 18], [18, 19], [19, 20],
  [0, 17]
];

const DEFAULT_SETTINGS = {
  mode: 'SWIPE',
  pinchThreshold: 0.055,
  cursorSmoothing: 0.35,
  openHandSwipe: true,
  mirrorCamera: true,
  quality: 'balanced'
};

function loadBestScore() {
  try {
    const val = Number.parseInt(localStorage.getItem(STORAGE_BEST_KEY) || '0', 10);
    return Number.isFinite(val) && val > 0 ? val : 0;
  } catch {
    return 0;
  }
}

function saveBestScore(best) {
  try {
    localStorage.setItem(STORAGE_BEST_KEY, String(Math.max(0, best | 0)));
  } catch {
    // Ignore storage quota / privacy mode errors
  }
}

function loadSettings() {
  try {
    const raw = JSON.parse(localStorage.getItem(STORAGE_SETTINGS_KEY) || 'null');
    if (!raw) return { ...DEFAULT_SETTINGS };
    return {
      mode: raw.mode === 'PINCH_DRAG' ? 'PINCH_DRAG' : 'SWIPE',
      pinchThreshold: clamp(Number(raw.pinchThreshold) || 0.055, 0.025, 0.11),
      cursorSmoothing: clamp(Number(raw.cursorSmoothing) || 0.35, 0.1, 0.8),
      openHandSwipe: raw.openHandSwipe !== false,
      mirrorCamera: raw.mirrorCamera !== false,
      quality: ['eco', 'balanced', 'smooth'].includes(raw.quality) ? raw.quality : 'balanced'
    };
  } catch {
    return { ...DEFAULT_SETTINGS };
  }
}

function saveSettings(settings) {
  try {
    localStorage.setItem(STORAGE_SETTINGS_KEY, JSON.stringify(settings));
  } catch {
    // Ignore storage errors
  }
}

function clamp(v, min, max) {
  return Math.min(max, Math.max(min, v));
}

function mapComfortZone(normValue) {
  const margin = 0.09;
  const span = 1.0 - margin * 2.0;
  return clamp((normValue - margin) / span, 0.0, 1.0);
}

// DOM References
const el = {
  scoreValue: document.getElementById('score-value'),
  bestValue: document.getElementById('best-value'),
  scoreDelta: document.getElementById('score-delta'),
  undoBtn: document.getElementById('undo-btn'),
  restartBtn: document.getElementById('restart-btn'),
  boardContainer: document.getElementById('board-container'),
  boardGrid: document.getElementById('board-grid'),
  gridBg: document.getElementById('grid-bg'),
  tileLayer: document.getElementById('tile-layer'),
  winOverlay: document.getElementById('win-overlay'),
  gameoverOverlay: document.getElementById('gameover-overlay'),
  continueBtn: document.getElementById('continue-btn'),
  winRestartBtn: document.getElementById('win-restart-btn'),
  gameoverUndoBtn: document.getElementById('gameover-undo-btn'),
  gameoverRestartBtn: document.getElementById('gameover-restart-btn'),
  feedbackPill: document.getElementById('feedback-pill'),
  cameraBadge: document.getElementById('camera-badge'),
  webcamVideo: document.getElementById('webcam-video'),
  landmarkCanvas: document.getElementById('landmark-canvas'),
  cameraPlaceholder: document.getElementById('camera-placeholder'),
  cameraSpinner: document.getElementById('camera-spinner'),
  placeholderTitle: document.getElementById('placeholder-title'),
  placeholderHint: document.getElementById('placeholder-hint'),
  cameraToggleBtn: document.getElementById('camera-toggle-btn'),
  handStatusPill: document.getElementById('hand-status-pill'),
  pinchValue: document.getElementById('pinch-value'),
  pinchMeterFill: document.getElementById('pinch-meter-fill'),
  pinchThresholdMarker: document.getElementById('pinch-threshold-marker'),
  qualitySelect: document.getElementById('quality-select'),
  thresholdSlider: document.getElementById('threshold-slider'),
  thresholdVal: document.getElementById('threshold-val'),
  smoothingSlider: document.getElementById('smoothing-slider'),
  smoothingVal: document.getElementById('smoothing-val'),
  mirrorCheck: document.getElementById('mirror-check'),
  modeSwipeBtn: document.getElementById('mode-swipe-btn'),
  modePinchBtn: document.getElementById('mode-pinch-btn'),
  modeDescription: document.getElementById('mode-description'),
  openHandRow: document.getElementById('open-hand-row'),
  openHandCheck: document.getElementById('open-hand-check'),
  controlsHint: document.getElementById('controls-hint'),
  cursorOverlay: document.getElementById('cursor-overlay')
};

const bgCells = [];
const tileEls = new Map();

let settings = loadSettings();
let gameState = engine.initGame(loadBestScore());
let cameraStatus = CAMERA_STATUS.OFF;
let smoothedCursor = null;
let activeHandGrab = null;
let handDragPreview = null;
let pointerDragPreview = null;
let hoveredCell = null;
let lastHoverKey = '';
let toastTimer = null;

// Build 4x4 grid background cells
for (let r = 0; r < 4; r++) {
  bgCells[r] = [];
  for (let c = 0; c < 4; c++) {
    const cell = document.createElement('div');
    cell.className = 'grid-cell';
    cell.setAttribute('role', 'gridcell');
    el.gridBg.appendChild(cell);
    bgCells[r][c] = cell;
  }
}

function getBoardGeometry() {
  const rect = el.boardGrid.getBoundingClientRect();
  const gap = Number.parseFloat(getComputedStyle(el.gridBg).gap) || 10;
  const cellSize = (rect.width - gap * 3) / 4;
  return { rect, gap, cellSize, cellStep: cellSize + gap };
}

function getCellAtViewportPoint(clientX, clientY) {
  const { rect, cellStep } = getBoardGeometry();
  if (
    rect.width <= 0 ||
    clientX < rect.left ||
    clientX > rect.right ||
    clientY < rect.top ||
    clientY > rect.bottom
  ) {
    return null;
  }
  const col = clamp(Math.floor(((clientX - rect.left) / rect.width) * 4), 0, 3);
  const row = clamp(Math.floor(((clientY - rect.top) / rect.height) * 4), 0, 3);
  return { row, col, cellStepPx: cellStep };
}

function hasTileAt(row, col) {
  return gameState.tiles.some((t) => t.row === row && t.col === col);
}

function showToast(message, tone = 'neutral') {
  if (toastTimer) {
    window.clearTimeout(toastTimer);
    toastTimer = null;
  }
  el.feedbackPill.classList.remove('feedback-success', 'feedback-danger');
  if (tone === 'success') el.feedbackPill.classList.add('feedback-success');
  if (tone === 'danger') el.feedbackPill.classList.add('feedback-danger');
  el.feedbackPill.textContent = message;

  toastTimer = window.setTimeout(() => {
    toastTimer = null;
    resetDefaultFeedback();
  }, 1800);
}

function resetDefaultFeedback() {
  el.feedbackPill.classList.remove('feedback-success', 'feedback-danger');
  el.feedbackPill.textContent =
    settings.mode === 'PINCH_DRAG'
      ? 'Custom Mode: Pinch or drag a tile 1 cell to move or merge.'
      : 'Classic 2048: Swipe on the board, use your hand, or press Arrow keys / WASD.';
}

function syncSettingsUI() {
  el.qualitySelect.value = settings.quality;
  el.thresholdSlider.value = String(settings.pinchThreshold);
  el.thresholdVal.textContent = settings.pinchThreshold.toFixed(3);
  el.smoothingSlider.value = String(settings.cursorSmoothing);
  el.smoothingVal.textContent = `${Math.round(settings.cursorSmoothing * 100)}%`;
  el.mirrorCheck.checked = settings.mirrorCamera;
  el.webcamVideo.classList.toggle('mirrored', settings.mirrorCamera);
  el.openHandCheck.checked = settings.openHandSwipe;

  const thresholdRatio = clamp(1.0 - settings.pinchThreshold / 0.18, 0.0, 1.0);
  el.pinchThresholdMarker.style.left = `calc(${(thresholdRatio * 100).toFixed(1)}% - 1px)`;

  const isSwipe = settings.mode === 'SWIPE';
  el.modeSwipeBtn.classList.toggle('mode-tab-active', isSwipe);
  el.modePinchBtn.classList.toggle('mode-tab-active', !isSwipe);
  el.modeSwipeBtn.setAttribute('aria-selected', String(isSwipe));
  el.modePinchBtn.setAttribute('aria-selected', String(!isSwipe));
  el.boardContainer.classList.toggle('board-container-custom', !isSwipe);
  el.openHandRow.hidden = !isSwipe;

  el.modeDescription.textContent = isSwipe
    ? 'Classic 2048 rules: slide all tiles together with a directional swipe. Matching tiles merge once per move.'
    : 'Custom mode inspired by 2048: pinch or touch-drag any tile into an empty or matching neighbor cell, and release.';

  el.controlsHint.innerHTML = isSwipe
    ? '<strong>Camera:</strong> Pinch &amp; swipe' +
      (settings.openHandSwipe ? ' (or flick)' : '') +
      ' &middot; <strong>Touch/Mouse:</strong> Swipe &middot; <strong>Keys:</strong> Arrows / WASD, Z = Undo, R = Restart'
    : '<strong>Camera:</strong> Point, pinch, drag 1 cell, release &middot; <strong>Touch/Mouse:</strong> Drag tile &middot; <strong>Keys:</strong> Arrows / WASD';

  engine.configureGesture(settings.mode, settings.pinchThreshold, settings.openHandSwipe);
  if (!toastTimer) resetDefaultFeedback();
}

function renderGameState() {
  el.scoreValue.textContent = String(gameState.score);
  el.bestValue.textContent = String(gameState.bestScore);
  el.undoBtn.disabled = !gameState.canUndo;
  el.undoBtn.textContent = gameState.undoCount > 0 ? `Undo (${gameState.undoCount})` : 'Undo';

  if (gameState.lastScoreDelta > 0) {
    el.scoreDelta.textContent = `+${gameState.lastScoreDelta}`;
    el.scoreDelta.hidden = false;
    el.scoreDelta.style.animation = 'none';
    void el.scoreDelta.offsetWidth;
    el.scoreDelta.style.animation = '';
  }

  el.winOverlay.hidden = !(gameState.won && !gameState.keepPlaying);
  el.gameoverOverlay.hidden = !gameState.gameOver;
  el.gameoverUndoBtn.hidden = !gameState.canUndo;

  const { cellSize, cellStep } = getBoardGeometry();
  const liveIds = new Set();

  for (const tile of gameState.tiles) {
    liveIds.add(tile.id);
    let node = tileEls.get(tile.id);
    if (!node) {
      node = document.createElement('div');
      const inner = document.createElement('div');
      inner.className = 'tile-inner';
      node.appendChild(inner);
      tileEls.set(tile.id, node);
      el.tileLayer.appendChild(node);
    }

    const colorClass = tile.value > 2048 ? 'tile-super' : `tile-${tile.value}`;
    node.className = `tile ${colorClass}${tile.isNew ? ' tile-new' : ''}${tile.isMerged ? ' tile-merged' : ''}`;
    node.style.width = `${cellSize}px`;
    node.style.height = `${cellSize}px`;

    const fontRatio = tile.value >= 1024 ? 0.24 : tile.value >= 128 ? 0.30 : 0.38;
    node.style.fontSize = `${Math.max(16, Math.round(cellSize * fontRatio))}px`;

    const inner = node.firstElementChild;
    inner.textContent = String(tile.value);

    const x = tile.col * cellStep;
    const y = tile.row * cellStep;
    node.dataset.baseX = String(x);
    node.dataset.baseY = String(y);
    node.dataset.row = String(tile.row);
    node.dataset.col = String(tile.col);
    node.style.transform = `translate3d(${x}px, ${y}px, 0)`;
  }

  for (const [id, node] of tileEls.entries()) {
    if (!liveIds.has(id)) {
      node.remove();
      tileEls.delete(id);
    }
  }

  refreshInteractionHighlights();
}

function refreshInteractionHighlights() {
  for (let r = 0; r < 4; r++) {
    for (let c = 0; c < 4; c++) {
      bgCells[r][c].classList.remove(
        'grid-cell-candidate',
        'grid-cell-target-valid',
        'grid-cell-target-invalid'
      );
    }
  }

  const activeDrag = handDragPreview || pointerDragPreview;

  if (settings.mode === 'PINCH_DRAG' && activeDrag) {
    const candidates = engine.getValidAdjacentTargets(activeDrag.fromRow, activeDrag.fromCol);
    for (const cand of candidates) {
      if (cand.valid) {
        bgCells[cand.row][cand.col].classList.add('grid-cell-candidate');
      }
    }
    if (activeDrag.target && !activeDrag.target.outOfBounds) {
      const check = engine.checkPinchTarget(
        activeDrag.fromRow,
        activeDrag.fromCol,
        activeDrag.target.row,
        activeDrag.target.col
      );
      bgCells[activeDrag.target.row][activeDrag.target.col].classList.add(
        check.valid ? 'grid-cell-target-valid' : 'grid-cell-target-invalid'
      );
    }
  }

  for (const [, node] of tileEls.entries()) {
    const row = Number.parseInt(node.dataset.row, 10);
    const col = Number.parseInt(node.dataset.col, 10);
    const baseX = Number.parseFloat(node.dataset.baseX || '0');
    const baseY = Number.parseFloat(node.dataset.baseY || '0');

    const isSelected = Boolean(
      activeDrag && activeDrag.fromRow === row && activeDrag.fromCol === col
    );
    const isHovered = Boolean(
      !activeDrag &&
        settings.mode === 'PINCH_DRAG' &&
        hoveredCell &&
        hoveredCell.row === row &&
        hoveredCell.col === col
    );

    node.classList.toggle('tile-selected', isSelected);
    node.classList.toggle('tile-hovered', isHovered);

    if (isSelected) {
      node.style.transform = `translate3d(${baseX + activeDrag.dx}px, ${baseY + activeDrag.dy}px, 0)`;
    } else {
      node.style.transform = `translate3d(${baseX}px, ${baseY}px, 0)`;
    }
  }
}

function handleSwipeMove(direction, sourceLabel = null) {
  const outcome = engine.move(direction);
  if (!outcome.moved) return;
  gameState = outcome.state;
  saveBestScore(gameState.bestScore);
  renderGameState();
  if (sourceLabel) {
    showToast(`Swiped ${direction} (${sourceLabel})`, 'success');
  }
}

function handlePinchDragMove(fromRow, fromCol, toRow, toCol) {
  const outcome = engine.pinchMove(fromRow, fromCol, toRow, toCol);
  if (!outcome.moved) {
    showToast(outcome.reason || 'Invalid move', 'danger');
    return;
  }
  gameState = outcome.state;
  saveBestScore(gameState.bestScore);
  renderGameState();
  if (outcome.action === 'MERGE') {
    showToast(`Merged! +${outcome.scoreDelta}`, 'success');
  } else {
    showToast('Tile moved', 'neutral');
  }
}

function handleUndo() {
  if (!gameState.canUndo) return;
  gameState = engine.undo();
  activeHandGrab = null;
  handDragPreview = null;
  pointerDragPreview = null;
  renderGameState();
  showToast('Undid last move', 'neutral');
}

function handleRestart() {
  activeHandGrab = null;
  handDragPreview = null;
  pointerDragPreview = null;
  hoveredCell = null;
  lastHoverKey = '';
  gameState = engine.initGame(gameState.bestScore);
  renderGameState();
  showToast('New game started', 'neutral');
}

function handleContinuePlaying() {
  gameState = engine.continuePlaying();
  renderGameState();
}

// Pointer / Touch Controls (supports both swipe and drag-to-cell)
let pointerState = null;

el.boardGrid.addEventListener('pointerdown', (e) => {
  if (gameState.overlayBlocking) return;
  const hit = getCellAtViewportPoint(e.clientX, e.clientY);
  if (!hit) return;
  if (settings.mode === 'PINCH_DRAG' && !hasTileAt(hit.row, hit.col)) {
    return;
  }
  el.boardGrid.setPointerCapture(e.pointerId);
  pointerState = {
    pointerId: e.pointerId,
    startX: e.clientX,
    startY: e.clientY,
    fromRow: hit.row,
    fromCol: hit.col,
    cellStepPx: hit.cellStepPx
  };
  if (settings.mode === 'PINCH_DRAG') {
    pointerDragPreview = {
      fromRow: hit.row,
      fromCol: hit.col,
      dx: 0,
      dy: 0,
      target: null
    };
    refreshInteractionHighlights();
  }
});

el.boardGrid.addEventListener('pointermove', (e) => {
  if (!pointerState || pointerState.pointerId !== e.pointerId) return;
  if (settings.mode !== 'PINCH_DRAG') return;
  const dx = e.clientX - pointerState.startX;
  const dy = e.clientY - pointerState.startY;
  const limit = pointerState.cellStepPx * 1.05;
  const target = engine.resolveDragTarget(
    pointerState.fromRow,
    pointerState.fromCol,
    dx,
    dy,
    pointerState.cellStepPx,
    0.38
  );
  pointerDragPreview = {
    fromRow: pointerState.fromRow,
    fromCol: pointerState.fromCol,
    dx: clamp(dx, -limit, limit),
    dy: clamp(dy, -limit, limit),
    target
  };
  refreshInteractionHighlights();
});

function finishPointerInteraction(e) {
  if (!pointerState || pointerState.pointerId !== e.pointerId) return;
  const p = pointerState;
  pointerState = null;
  const dx = e.clientX - p.startX;
  const dy = e.clientY - p.startY;

  if (settings.mode === 'PINCH_DRAG') {
    const target = engine.resolveDragTarget(p.fromRow, p.fromCol, dx, dy, p.cellStepPx, 0.38);
    pointerDragPreview = null;
    refreshInteractionHighlights();
    if (target) {
      if (target.outOfBounds) {
        showToast('Out of bounds — drag toward an adjacent cell', 'danger');
      } else {
        handlePinchDragMove(p.fromRow, p.fromCol, target.row, target.col);
      }
    }
  } else if (Math.max(Math.abs(dx), Math.abs(dy)) >= 28) {
    const dir = Math.abs(dx) >= Math.abs(dy) ? (dx >= 0 ? 'RIGHT' : 'LEFT') : dy >= 0 ? 'DOWN' : 'UP';
    handleSwipeMove(dir);
  }
}

el.boardGrid.addEventListener('pointerup', finishPointerInteraction);
el.boardGrid.addEventListener('pointercancel', finishPointerInteraction);

// Keyboard Controls
window.addEventListener('keydown', (e) => {
  if (e.target && ['INPUT', 'SELECT', 'TEXTAREA'].includes(e.target.tagName)) {
    return;
  }
  if ((e.ctrlKey || e.metaKey) && e.key.toLowerCase() === 'z') {
    e.preventDefault();
    handleUndo();
    return;
  }
  if (e.altKey) return;

  switch (e.key) {
    case 'ArrowLeft':
    case 'a':
    case 'A':
      e.preventDefault();
      handleSwipeMove('LEFT');
      break;
    case 'ArrowRight':
    case 'd':
    case 'D':
      e.preventDefault();
      handleSwipeMove('RIGHT');
      break;
    case 'ArrowUp':
    case 'w':
    case 'W':
      e.preventDefault();
      handleSwipeMove('UP');
      break;
    case 'ArrowDown':
    case 's':
    case 'S':
      e.preventDefault();
      handleSwipeMove('DOWN');
      break;
    case 'z':
    case 'Z':
      e.preventDefault();
      handleUndo();
      break;
    case 'r':
    case 'R':
      e.preventDefault();
      handleRestart();
      break;
    default:
      break;
  }
});

// Hand Landmark & Cursor Rendering
function drawLandmarks(landmarks, hasHand, isPinching) {
  const canvas = el.landmarkCanvas;
  const rect = canvas.getBoundingClientRect();
  const w = Math.max(1, Math.round(rect.width));
  const h = Math.max(1, Math.round(rect.height));
  if (canvas.width !== w || canvas.height !== h) {
    canvas.width = w;
    canvas.height = h;
  }
  const ctx = canvas.getContext('2d');
  ctx.clearRect(0, 0, w, h);
  if (!hasHand || !landmarks || landmarks.length < 21) return;

  const mapX = (x) => (settings.mirrorCamera ? 1 - x : x) * w;
  const mapY = (y) => y * h;

  ctx.lineWidth = 1.6;
  ctx.strokeStyle = isPinching ? 'rgba(120, 210, 120, 0.85)' : 'rgba(255, 255, 255, 0.72)';
  for (const [a, b] of HAND_CONNECTIONS) {
    ctx.beginPath();
    ctx.moveTo(mapX(landmarks[a].x), mapY(landmarks[a].y));
    ctx.lineTo(mapX(landmarks[b].x), mapY(landmarks[b].y));
    ctx.stroke();
  }

  ctx.fillStyle = 'rgba(255, 255, 255, 0.85)';
  for (let i = 0; i < landmarks.length; i++) {
    if (i === 4 || i === 8) continue;
    ctx.beginPath();
    ctx.arc(mapX(landmarks[i].x), mapY(landmarks[i].y), 2.2, 0, Math.PI * 2);
    ctx.fill();
  }

  const tx = mapX(landmarks[4].x);
  const ty = mapY(landmarks[4].y);
  const ix = mapX(landmarks[8].x);
  const iy = mapY(landmarks[8].y);

  ctx.save();
  ctx.lineWidth = isPinching ? 2.5 : 1.5;
  if (!isPinching) ctx.setLineDash([3, 3]);
  ctx.strokeStyle = isPinching ? '#66bb6a' : '#f59563';
  ctx.beginPath();
  ctx.moveTo(tx, ty);
  ctx.lineTo(ix, iy);
  ctx.stroke();
  ctx.restore();

  for (const [cx, cy, color] of [[tx, ty, '#f59563'], [ix, iy, isPinching ? '#66bb6a' : '#f9f6f2']]) {
    ctx.fillStyle = color;
    ctx.beginPath();
    ctx.arc(cx, cy, 4.5, 0, Math.PI * 2);
    ctx.fill();
    ctx.strokeStyle = 'rgba(40, 35, 30, 0.8)';
    ctx.lineWidth = 1.5;
    ctx.stroke();
  }
}

function renderCursorOverlay(active, hasHand, cursorX, cursorY, anchorX, anchorY, pinchDist, state) {
  const canvas = el.cursorOverlay;
  const w = window.innerWidth;
  const h = window.innerHeight;
  if (canvas.width !== w || canvas.height !== h) {
    canvas.width = w;
    canvas.height = h;
  }
  const ctx = canvas.getContext('2d');
  ctx.clearRect(0, 0, w, h);
  if (!active || !hasHand) return;

  if (state === 'DRAGGING') {
    ctx.fillStyle = 'rgba(76, 140, 74, 0.16)';
    ctx.beginPath();
    ctx.arc(anchorX, anchorY, 5, 0, Math.PI * 2);
    ctx.fill();

    ctx.save();
    ctx.setLineDash([5, 4]);
    ctx.lineWidth = 2;
    ctx.strokeStyle = 'rgba(76, 140, 74, 0.72)';
    ctx.beginPath();
    ctx.moveTo(anchorX, anchorY);
    ctx.lineTo(cursorX, cursorY);
    ctx.stroke();
    ctx.restore();
  }

  const closeness = Number.isFinite(pinchDist)
    ? clamp(1.0 - (pinchDist - settings.pinchThreshold) / (settings.pinchThreshold * 2.0), 0.0, 1.0)
    : 0.0;

  const pinchActive = state === 'PINCHING' || state === 'DRAGGING';
  const released = state === 'RELEASED';
  const radius = pinchActive ? 11.0 : released ? 17.0 : 15.0 - closeness * 3.0;
  const stroke = pinchActive
    ? 'rgba(76, 140, 74, 0.92)'
    : released
      ? 'rgba(180, 120, 60, 0.78)'
      : 'rgba(119, 110, 101, 0.80)';
  const fill = pinchActive ? 'rgba(76, 140, 74, 0.18)' : 'rgba(119, 110, 101, 0.10)';

  ctx.fillStyle = fill;
  ctx.beginPath();
  ctx.arc(cursorX, cursorY, radius, 0, Math.PI * 2);
  ctx.fill();

  ctx.strokeStyle = stroke;
  ctx.lineWidth = pinchActive ? 2.4 : 1.8;
  ctx.stroke();

  ctx.fillStyle = stroke;
  ctx.beginPath();
  ctx.arc(cursorX, cursorY, pinchActive ? 3.5 : 2.8, 0, Math.PI * 2);
  ctx.fill();
}

function setGesturePillState(state, hasHand) {
  el.handStatusPill.classList.remove('state-idle', 'state-pinching', 'state-dragging', 'state-released');
  el.handStatusPill.classList.add(`state-${state.toLowerCase()}`);
  if (cameraStatus !== CAMERA_STATUS.READY) {
    el.handStatusPill.textContent = 'IDLE';
  } else if (!hasHand && state === 'IDLE') {
    el.handStatusPill.textContent = 'NO HAND';
  } else {
    el.handStatusPill.textContent = state;
  }
}

const tracker = new WebHandTracker({
  videoEl: el.webcamVideo,
  onStatus: (status, message) => {
    cameraStatus = status;
    el.cameraBadge.classList.remove('status-off', 'status-loading', 'status-ready', 'status-unavailable');

    const showPlaceholder = status !== CAMERA_STATUS.READY;
    el.cameraPlaceholder.hidden = !showPlaceholder;
    el.cameraSpinner.hidden = status !== CAMERA_STATUS.LOADING;

    el.cameraToggleBtn.classList.remove('btn-primary', 'btn-danger');

    if (status === CAMERA_STATUS.READY) {
      el.cameraBadge.textContent = 'Ready';
      el.cameraBadge.classList.add('status-ready');
      el.cameraToggleBtn.textContent = 'Disable Camera';
      el.cameraToggleBtn.classList.add('btn-danger');
      setGesturePillState('IDLE', false);
    } else if (status === CAMERA_STATUS.LOADING) {
      el.cameraBadge.textContent = 'Loading';
      el.cameraBadge.classList.add('status-loading');
      el.placeholderTitle.textContent = 'Starting camera...';
      el.placeholderHint.textContent = message || 'Loading hand tracking model.';
      el.cameraToggleBtn.textContent = 'Disable Camera';
      el.cameraToggleBtn.classList.add('btn-danger');
    } else if (status === CAMERA_STATUS.DENIED || status === CAMERA_STATUS.UNAVAILABLE) {
      el.cameraBadge.textContent = status === CAMERA_STATUS.DENIED ? 'Denied' : 'Unavailable';
      el.cameraBadge.classList.add('status-unavailable');
      el.placeholderTitle.textContent =
        status === CAMERA_STATUS.DENIED ? 'Camera permission denied' : 'Camera unavailable';
      el.placeholderHint.textContent =
        message || 'Touch and keyboard controls remain active.';
      el.cameraToggleBtn.textContent = 'Retry Camera';
      el.cameraToggleBtn.classList.add('btn-primary');
      el.pinchValue.textContent = 'Off';
      el.pinchMeterFill.style.width = '0%';
      drawLandmarks([], false, false);
      renderCursorOverlay(false, false, 0, 0, 0, 0, Number.POSITIVE_INFINITY, 'IDLE');
      setGesturePillState('IDLE', false);
    } else {
      el.cameraBadge.textContent = 'Off';
      el.cameraBadge.classList.add('status-off');
      el.placeholderTitle.textContent = 'Camera is off';
      el.placeholderHint.textContent =
        'Enable camera for MediaPipe hand gestures, or play anytime with touch & keyboard.';
      el.cameraToggleBtn.textContent = 'Enable Camera';
      el.cameraToggleBtn.classList.add('btn-primary');
      el.pinchValue.textContent = 'Off';
      el.pinchMeterFill.style.width = '0%';
      drawLandmarks([], false, false);
      renderCursorOverlay(false, false, 0, 0, 0, 0, Number.POSITIVE_INFINITY, 'IDLE');
      setGesturePillState('IDLE', false);
    }
  },
  onResult: ({ hasHand, landmarks, timestampMs }) => {
    if (cameraStatus !== CAMERA_STATUS.READY) return;

    let pinchDistance = Number.POSITIVE_INFINITY;
    if (hasHand && landmarks.length > 8) {
      pinchDistance = engine.computePinchDistance(landmarks[8], landmarks[4]);
    }

    const isPinchingNow = hasHand && pinchDistance <= settings.pinchThreshold;
    drawLandmarks(landmarks, hasHand, isPinchingNow);

    if (hasHand && Number.isFinite(pinchDistance)) {
      const ratio = clamp(1.0 - Math.min(pinchDistance, 0.18) / 0.18, 0.0, 1.0);
      el.pinchMeterFill.style.width = `${(ratio * 100).toFixed(1)}%`;
      el.pinchMeterFill.style.background = isPinchingNow ? '#4c8c4a' : '#8f7a66';
      el.pinchValue.textContent = pinchDistance.toFixed(3);
    } else {
      el.pinchMeterFill.style.width = '0%';
      el.pinchValue.textContent = 'No hand';
    }

    let cursorX = smoothedCursor ? smoothedCursor.x : 0;
    let cursorY = smoothedCursor ? smoothedCursor.y : 0;

    if (hasHand && landmarks.length > 8) {
      const tipX = settings.mirrorCamera ? 1 - landmarks[8].x : landmarks[8].x;
      const tipY = landmarks[8].y;
      const targetX = mapComfortZone(tipX) * window.innerWidth;
      const targetY = mapComfortZone(tipY) * window.innerHeight;
      smoothedCursor = engine.smoothCursor(smoothedCursor, targetX, targetY, settings.cursorSmoothing);
      cursorX = smoothedCursor.x;
      cursorY = smoothedCursor.y;
    }

    const step = engine.stepGesture(hasHand, cursorX, cursorY, pinchDistance, timestampMs);
    setGesturePillState(step.state, hasHand);
    renderCursorOverlay(
      true,
      hasHand,
      cursorX,
      cursorY,
      step.anchorX,
      step.anchorY,
      pinchDistance,
      step.state
    );

    const blocked = gameState.overlayBlocking;
    if (settings.mode === 'PINCH_DRAG' && step.state === 'IDLE' && hasHand && !blocked) {
      const hit = getCellAtViewportPoint(cursorX, cursorY);
      const validHover = Boolean(hit && hasTileAt(hit.row, hit.col));
      const key = validHover ? `${hit.row}-${hit.col}` : '';
      if (key !== lastHoverKey) {
        lastHoverKey = key;
        hoveredCell = validHover ? hit : null;
        refreshInteractionHighlights();
      }
    } else if (lastHoverKey) {
      lastHoverKey = '';
      hoveredCell = null;
      refreshInteractionHighlights();
    }

    for (const ev of step.events) {
      if (blocked) {
        activeHandGrab = null;
        handDragPreview = null;
        refreshInteractionHighlights();
        continue;
      }
      if (ev.type === 'Swipe') {
        handleSwipeMove(ev.direction, ev.source);
      } else if (ev.type === 'PinchStart' && settings.mode === 'PINCH_DRAG') {
        const hit = getCellAtViewportPoint(ev.x, ev.y);
        if (hit && hasTileAt(hit.row, hit.col)) {
          activeHandGrab = hit;
          handDragPreview = { fromRow: hit.row, fromCol: hit.col, dx: 0, dy: 0, target: null };
          refreshInteractionHighlights();
        } else {
          activeHandGrab = null;
        }
      } else if (ev.type === 'DragMove' && settings.mode === 'PINCH_DRAG' && activeHandGrab) {
        const limit = activeHandGrab.cellStepPx * 1.05;
        const target = engine.resolveDragTarget(
          activeHandGrab.row,
          activeHandGrab.col,
          ev.dx,
          ev.dy,
          activeHandGrab.cellStepPx,
          0.38
        );
        handDragPreview = {
          fromRow: activeHandGrab.row,
          fromCol: activeHandGrab.col,
          dx: clamp(ev.dx, -limit, limit),
          dy: clamp(ev.dy, -limit, limit),
          target
        };
        refreshInteractionHighlights();
      } else if (ev.type === 'Release' && settings.mode === 'PINCH_DRAG' && activeHandGrab) {
        const grab = activeHandGrab;
        activeHandGrab = null;
        handDragPreview = null;
        refreshInteractionHighlights();
        const target = engine.resolveDragTarget(
          grab.row,
          grab.col,
          ev.dx,
          ev.dy,
          grab.cellStepPx,
          0.38
        );
        if (target) {
          if (target.outOfBounds) {
            showToast('Out of bounds — drag toward an adjacent cell', 'danger');
          } else {
            handlePinchDragMove(grab.row, grab.col, target.row, target.col);
          }
        }
      }
    }
  }
});

// UI Control Listeners
el.undoBtn.addEventListener('click', handleUndo);
el.gameoverUndoBtn.addEventListener('click', handleUndo);
el.restartBtn.addEventListener('click', handleRestart);
el.winRestartBtn.addEventListener('click', handleRestart);
el.gameoverRestartBtn.addEventListener('click', handleRestart);
el.continueBtn.addEventListener('click', handleContinuePlaying);

el.cameraToggleBtn.addEventListener('click', () => {
  if (cameraStatus === CAMERA_STATUS.READY || cameraStatus === CAMERA_STATUS.LOADING) {
    smoothedCursor = null;
    activeHandGrab = null;
    handDragPreview = null;
    engine.resetGesture();
    tracker.stop({ emitStatus: true });
  } else {
    smoothedCursor = null;
    activeHandGrab = null;
    handDragPreview = null;
    engine.resetGesture();
    tracker.start(settings.quality);
  }
});

el.modeSwipeBtn.addEventListener('click', () => {
  if (settings.mode === 'SWIPE') return;
  settings = { ...settings, mode: 'SWIPE' };
  saveSettings(settings);
  activeHandGrab = null;
  handDragPreview = null;
  pointerDragPreview = null;
  hoveredCell = null;
  engine.resetGesture();
  syncSettingsUI();
  refreshInteractionHighlights();
});

el.modePinchBtn.addEventListener('click', () => {
  if (settings.mode === 'PINCH_DRAG') return;
  settings = { ...settings, mode: 'PINCH_DRAG' };
  saveSettings(settings);
  activeHandGrab = null;
  handDragPreview = null;
  pointerDragPreview = null;
  hoveredCell = null;
  engine.resetGesture();
  syncSettingsUI();
  refreshInteractionHighlights();
});

el.qualitySelect.addEventListener('change', () => {
  settings = { ...settings, quality: el.qualitySelect.value };
  saveSettings(settings);
  tracker.setQuality(settings.quality);
});

el.thresholdSlider.addEventListener('input', () => {
  settings = { ...settings, pinchThreshold: Number.parseFloat(el.thresholdSlider.value) };
  saveSettings(settings);
  syncSettingsUI();
});

el.smoothingSlider.addEventListener('input', () => {
  settings = { ...settings, cursorSmoothing: Number.parseFloat(el.smoothingSlider.value) };
  saveSettings(settings);
  syncSettingsUI();
});

el.mirrorCheck.addEventListener('change', () => {
  settings = { ...settings, mirrorCamera: el.mirrorCheck.checked };
  saveSettings(settings);
  syncSettingsUI();
});

el.openHandCheck.addEventListener('change', () => {
  settings = { ...settings, openHandSwipe: el.openHandCheck.checked };
  saveSettings(settings);
  syncSettingsUI();
});

window.addEventListener('resize', () => renderGameState());
window.addEventListener('beforeunload', () => tracker.stop({ emitStatus: false }));

// Initial render
syncSettingsUI();
renderGameState();
window.requestAnimationFrame(() => renderGameState());

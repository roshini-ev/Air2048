import * as javaEngine from './generated/air2048-engine.js';

/**
 * Typed JavaScript adapter around the TeaVM-compiled Java GameEngine and GestureController.
 * Preserves identical game rules, undo snapshots, win/game-over checks, and gesture state machine.
 */
export function initGame(bestScore = 0) {
  return JSON.parse(javaEngine.initGame(bestScore | 0));
}

export function getState() {
  return JSON.parse(javaEngine.getState());
}

export function move(direction) {
  return JSON.parse(javaEngine.move(String(direction)));
}

export function pinchMove(fromRow, fromCol, toRow, toCol) {
  return JSON.parse(javaEngine.pinchMove(fromRow | 0, fromCol | 0, toRow | 0, toCol | 0));
}

export function getValidAdjacentTargets(row, col) {
  return JSON.parse(javaEngine.validTargets(row | 0, col | 0));
}

export function checkPinchTarget(fromRow, fromCol, toRow, toCol) {
  return JSON.parse(javaEngine.checkPinchTarget(fromRow | 0, fromCol | 0, toRow | 0, toCol | 0));
}

export function undo() {
  return JSON.parse(javaEngine.undo());
}

export function continuePlaying() {
  return JSON.parse(javaEngine.continuePlaying());
}

export function configureGesture(mode, pinchThreshold, openHandSwipe) {
  javaEngine.configureGesture(String(mode), Number(pinchThreshold), Boolean(openHandSwipe));
}

export function setGestureThresholds(dragStartPx, pinchSwipeDistancePx, releaseCooldownMs) {
  javaEngine.setGestureThresholds(
    Number(dragStartPx),
    Number(pinchSwipeDistancePx),
    releaseCooldownMs | 0
  );
}

export function resetGesture() {
  javaEngine.resetGesture();
}

export function stepGesture(hasHand, x, y, pinchDistance, nowMs) {
  const safeDist = Number.isFinite(pinchDistance) ? pinchDistance : 1e9;
  return JSON.parse(
    javaEngine.stepGesture(Boolean(hasHand), Number(x), Number(y), safeDist, Number(nowMs))
  );
}

export function resolveDragTarget(fromRow, fromCol, dx, dy, cellStepPx, thresholdRatio) {
  const raw = javaEngine.resolveDragTarget(
    fromRow | 0,
    fromCol | 0,
    Number(dx),
    Number(dy),
    Number(cellStepPx),
    Number(thresholdRatio)
  );
  return raw === 'null' ? null : JSON.parse(raw);
}

export function smoothCursor(prev, targetX, targetY, smoothing) {
  return JSON.parse(
    javaEngine.smoothCursor(
      prev ? Number(prev.x) : 0,
      prev ? Number(prev.y) : 0,
      Boolean(prev),
      Number(targetX),
      Number(targetY),
      Number(smoothing)
    )
  );
}

export function computePinchDistance(p1, p2) {
  if (!p1 || !p2) return Number.POSITIVE_INFINITY;
  return javaEngine.computePinchDistance(Number(p1.x), Number(p1.y), Number(p2.x), Number(p2.y));
}

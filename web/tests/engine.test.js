import { describe, expect, it } from 'vitest';
import * as engine from '../src/engineAdapter.js';

describe('TeaVM Java GameEngine & GestureController browser module', () => {
  it('starts a new game with 2 tiles (value 2 or 4) and preserves bestScore', () => {
    const state = engine.initGame(128);
    expect(state.score).toBe(0);
    expect(state.bestScore).toBe(128);
    expect(state.tiles).toHaveLength(2);
    for (const tile of state.tiles) {
      expect([2, 4]).toContain(tile.value);
    }
  });

  it('executes classic moves, updates score/undo, and restarts cleanly', () => {
    engine.initGame(0);
    let movedAny = false;
    for (const dir of ['LEFT', 'DOWN', 'RIGHT', 'UP', 'LEFT', 'DOWN']) {
      const out = engine.move(dir);
      if (out.moved) {
        movedAny = true;
      }
    }
    expect(movedAny).toBe(true);
    const afterMoves = engine.getState();
    expect(afterMoves.canUndo).toBe(true);
    expect(afterMoves.undoCount).toBeGreaterThan(0);

    const undone = engine.undo();
    expect(undone.undoCount).toBe(afterMoves.undoCount - 1);

    const restarted = engine.initGame(afterMoves.bestScore);
    expect(restarted.score).toBe(0);
    expect(restarted.tiles).toHaveLength(2);
    expect(restarted.bestScore).toBe(afterMoves.bestScore);
  });

  it('validates pinch-drag targets and executes adjacent cell move', () => {
    const state = engine.initGame(0);
    const tile = state.tiles[0];
    const candidates = engine.getValidAdjacentTargets(tile.row, tile.col);
    expect(candidates.length).toBeGreaterThanOrEqual(2);

    const validCand = candidates.find((c) => c.valid);
    expect(validCand).toBeDefined();

    const out = engine.pinchMove(tile.row, tile.col, validCand.row, validCand.col);
    expect(out.moved).toBe(true);
    expect(['MOVE', 'MERGE']).toContain(out.action);
  });

  it('runs Java GestureController state transitions without accidental repeated swipes', () => {
    engine.configureGesture('SWIPE', 0.055, false);
    engine.setGestureThresholds(12.0, 60.0, 100);
    engine.resetGesture();

    let res = engine.stepGesture(true, 200, 200, 0.03, 10);
    expect(res.state).toBe('IDLE');

    res = engine.stepGesture(true, 200, 200, 0.03, 30);
    expect(res.state).toBe('PINCHING');

    res = engine.stepGesture(true, 220, 200, 0.03, 50);
    expect(res.state).toBe('DRAGGING');

    res = engine.stepGesture(true, 285, 202, 0.03, 70);
    const swipes = res.events.filter((e) => e.type === 'Swipe');
    expect(swipes).toHaveLength(1);
    expect(swipes[0].direction).toBe('RIGHT');

    // Holding drag after swipe triggers no duplicate swipe
    res = engine.stepGesture(true, 360, 200, 0.03, 90);
    expect(res.events.filter((e) => e.type === 'Swipe')).toHaveLength(0);

    // Release
    engine.stepGesture(true, 360, 200, 0.12, 110);
    res = engine.stepGesture(true, 360, 200, 0.12, 130);
    expect(res.state).toBe('RELEASED');
  });

  it('computes pinch distance and cursor smoothing via Java bridge', () => {
    const dist = engine.computePinchDistance({ x: 0.5, y: 0.5 }, { x: 0.53, y: 0.54 });
    expect(dist).toBeCloseTo(0.05, 5);

    const p1 = engine.smoothCursor(null, 100, 200, 0.35);
    expect(p1.x).toBeCloseTo(100, 5);
    const p2 = engine.smoothCursor(p1, 200, 200, 0.5);
    expect(p2.x).toBeGreaterThan(100);
    expect(p2.x).toBeLessThan(200);
  });
});

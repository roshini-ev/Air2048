package com.air2048;

import static org.junit.jupiter.api.Assertions.*;

import com.air2048.game.GameEngine;
import com.air2048.model.Direction;
import com.air2048.model.GameState;
import com.air2048.model.Tile;
import java.util.List;
import org.junit.jupiter.api.Test;

class GameEngineTest {

    private static GameState stateFromMatrix(GameEngine engine, int[][] values) {
        engine.resetIdCounter(100);
        Tile[][] board = GameEngine.createEmptyBoard();
        int id = 1;
        for (int r = 0; r < GameState.GRID_SIZE; r++) {
            for (int c = 0; c < GameState.GRID_SIZE; c++) {
                if (values[r][c] != 0) {
                    board[r][c] = new Tile(id++, values[r][c], false, false);
                }
            }
        }
        return new GameState(board, 0, 0, 0, false, false, false, List.of());
    }

    @Test
    void newGameStartsWithTwoTiles() {
        GameEngine engine = new GameEngine(() -> 0.1);
        GameState state = engine.createNewGame(50);
        List<GameState.PositionedTile> tiles = state.flattenedTiles();
        assertEquals(2, tiles.size());
        assertEquals(50, state.bestScore());
        for (var pt : tiles) {
            assertTrue(pt.tile().value() == 2 || pt.tile().value() == 4);
        }
    }

    @Test
    void classicMoveSlidesMergesOnceAndUpdatesScoreAndUndo() {
        GameEngine engine = new GameEngine(() -> 0.0);
        GameState state = stateFromMatrix(engine, new int[][]{
                {2, 2, 2, 2},
                {4, 0, 4, 0},
                {0, 0, 0, 0},
                {0, 0, 0, 0}
        });

        GameEngine.MoveOutcome out = engine.move(state, Direction.LEFT);
        assertTrue(out.moved());
        assertEquals(16, out.scoreDelta());
        assertEquals(16, out.state().score());
        assertEquals(16, out.state().bestScore());
        assertEquals(4, out.state().tileAt(0, 0).value());
        assertEquals(4, out.state().tileAt(0, 1).value());
        assertEquals(8, out.state().tileAt(1, 0).value());

        long newTileCount = out.state().flattenedTiles().stream().filter(t -> t.tile().isNew()).count();
        assertEquals(1, newTileCount);

        // Undo restores exact board & score while keeping bestScore
        GameState undone = engine.undo(out.state());
        assertEquals(0, undone.score());
        assertEquals(16, undone.bestScore());
        assertEquals(2, undone.tileAt(0, 0).value());
        assertEquals(2, undone.tileAt(0, 3).value());
    }

    @Test
    void singleMergePerTileEnforced() {
        GameEngine engine = new GameEngine(() -> 0.0);
        GameState state = stateFromMatrix(engine, new int[][]{
                {4, 2, 2, 0},
                {0, 0, 0, 0},
                {0, 0, 0, 0},
                {0, 0, 0, 0}
        });

        GameEngine.MoveOutcome out = engine.move(state, Direction.LEFT);
        assertTrue(out.moved());
        assertEquals(4, out.scoreDelta());
        assertEquals(4, out.state().tileAt(0, 0).value());
        assertEquals(4, out.state().tileAt(0, 1).value());
    }

    @Test
    void winAndGameOverDetectionWork() {
        GameEngine engine = new GameEngine(() -> 0.0);
        GameState almostWin = stateFromMatrix(engine, new int[][]{
                {1024, 1024, 0, 0},
                {0, 0, 0, 0},
                {0, 0, 0, 0},
                {0, 0, 0, 0}
        });

        GameEngine.MoveOutcome winOut = engine.move(almostWin, Direction.LEFT);
        assertTrue(winOut.state().won());
        assertTrue(winOut.state().isOverlayBlocking());

        GameState continued = engine.continuePlaying(winOut.state());
        assertFalse(continued.isOverlayBlocking());

        GameState stuck = stateFromMatrix(engine, new int[][]{
                {2, 4, 2, 4},
                {4, 8, 16, 32},
                {2, 16, 64, 8},
                {4, 32, 128, 256}
        });
        assertFalse(GameEngine.hasValidMoves(stuck.board()));
    }

    @Test
    void pinchDragModeMovesIntoEmptyAndMergesEqualAdjacentOnly() {
        GameEngine engine = new GameEngine(() -> 0.0);
        GameState state = stateFromMatrix(engine, new int[][]{
                {2, 0, 4, 0},
                {4, 0, 0, 0},
                {0, 0, 0, 0},
                {0, 0, 0, 0}
        });

        // Move to empty neighbor
        GameEngine.MoveOutcome moved = engine.applyPinchDragMove(state, 0, 0, 0, 1);
        assertTrue(moved.moved());
        assertEquals(GameEngine.MoveAction.MOVE, moved.action());
        assertEquals(2, moved.state().tileAt(0, 1).value());

        // Reject different-value neighbor
        GameEngine.MoveOutcome bad = engine.applyPinchDragMove(state, 0, 0, 1, 0);
        assertFalse(bad.moved());
        assertEquals(GameEngine.MoveAction.INVALID, bad.action());

        // Merge equal adjacent tiles
        GameState mergeState = stateFromMatrix(engine, new int[][]{
                {0, 4, 4, 0},
                {0, 0, 0, 0},
                {0, 0, 0, 0},
                {0, 0, 0, 0}
        });
        GameEngine.MoveOutcome merged = engine.applyPinchDragMove(mergeState, 0, 1, 0, 2);
        assertTrue(merged.moved());
        assertEquals(GameEngine.MoveAction.MERGE, merged.action());
        assertEquals(8, merged.scoreDelta());
        assertEquals(8, merged.state().tileAt(0, 2).value());
    }
}

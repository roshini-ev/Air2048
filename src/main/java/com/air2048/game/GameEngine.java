package com.air2048.game;

import com.air2048.model.Direction;
import com.air2048.model.GameState;
import com.air2048.model.Tile;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.DoubleSupplier;

public final class GameEngine {
    public static final int MAX_UNDO_HISTORY = 50;

    private final AtomicInteger tileIdSeq = new AtomicInteger(1);
    private final DoubleSupplier rng;

    public GameEngine() {
        this(Math::random);
    }

    public GameEngine(DoubleSupplier rng) {
        this.rng = rng;
    }

    public void resetIdCounter(int start) {
        tileIdSeq.set(start);
    }

    public int nextTileId() {
        return tileIdSeq.incrementAndGet();
    }

    public GameState createNewGame(int bestScore) {
        Tile[][] board = createEmptyBoard();
        board = spawnRandomTile(board);
        board = spawnRandomTile(board);
        return new GameState(board, 0, Math.max(0, bestScore), 0, false, false, false, List.of());
    }

    public static Tile[][] createEmptyBoard() {
        return new Tile[GameState.GRID_SIZE][GameState.GRID_SIZE];
    }

    public static Tile[][] cloneBoardCleared(Tile[][] source) {
        Tile[][] copy = createEmptyBoard();
        for (int r = 0; r < GameState.GRID_SIZE; r++) {
            for (int c = 0; c < GameState.GRID_SIZE; c++) {
                Tile t = source[r][c];
                if (t != null) {
                    copy[r][c] = t.clearedFlags();
                }
            }
        }
        return copy;
    }

    public Tile[][] spawnRandomTile(Tile[][] board) {
        List<int[]> empty = new ArrayList<>();
        for (int r = 0; r < GameState.GRID_SIZE; r++) {
            for (int c = 0; c < GameState.GRID_SIZE; c++) {
                if (board[r][c] == null) {
                    empty.add(new int[]{r, c});
                }
            }
        }
        if (empty.isEmpty()) {
            return board;
        }

        Tile[][] next = cloneBoardPreserveFlags(board);
        int idx = Math.min(empty.size() - 1, (int) Math.floor(rng.getAsDouble() * empty.size()));
        int[] cell = empty.get(idx);
        int value = rng.getAsDouble() < 0.9 ? 2 : 4;
        next[cell[0]][cell[1]] = new Tile(nextTileId(), value, true, false);
        return next;
    }

    public MoveOutcome move(GameState state, Direction direction) {
        if (state.isOverlayBlocking() || direction == null) {
            return new MoveOutcome(state, false, 0, MoveAction.INVALID, "Game paused");
        }

        Tile[][] current = state.board();
        Tile[][] next = createEmptyBoard();
        int totalScoreDelta = 0;
        boolean moved = false;

        for (int index = 0; index < GameState.GRID_SIZE; index++) {
            Tile[] line = new Tile[GameState.GRID_SIZE];
            for (int step = 0; step < GameState.GRID_SIZE; step++) {
                line[step] = switch (direction) {
                    case LEFT -> current[index][step];
                    case RIGHT -> current[index][GameState.GRID_SIZE - 1 - step];
                    case UP -> current[step][index];
                    case DOWN -> current[GameState.GRID_SIZE - 1 - step][index];
                };
            }

            LineResult lr = slideLine(line);
            if (lr.changed) {
                moved = true;
            }
            totalScoreDelta += lr.scoreDelta;

            for (int step = 0; step < GameState.GRID_SIZE; step++) {
                Tile tile = lr.line[step];
                switch (direction) {
                    case LEFT -> next[index][step] = tile;
                    case RIGHT -> next[index][GameState.GRID_SIZE - 1 - step] = tile;
                    case UP -> next[step][index] = tile;
                    case DOWN -> next[GameState.GRID_SIZE - 1 - step][index] = tile;
                }
            }
        }

        if (!moved) {
            return new MoveOutcome(state, false, 0, MoveAction.INVALID, "No tiles can move");
        }

        next = spawnRandomTile(next);
        GameState nextState = commitMove(state, next, totalScoreDelta);
        return new MoveOutcome(nextState, true, totalScoreDelta, MoveAction.MOVE, "Moved " + direction);
    }

    public TargetCheck checkPinchDragTarget(Tile[][] board, int fromRow, int fromCol, int toRow, int toCol) {
        if (fromRow < 0 || fromRow >= GameState.GRID_SIZE
                || fromCol < 0 || fromCol >= GameState.GRID_SIZE
                || toRow < 0 || toRow >= GameState.GRID_SIZE
                || toCol < 0 || toCol >= GameState.GRID_SIZE) {
            return new TargetCheck(false, MoveAction.INVALID, "Out of bounds");
        }
        int manhattan = Math.abs(fromRow - toRow) + Math.abs(fromCol - toCol);
        if (manhattan != 1) {
            return new TargetCheck(false, MoveAction.INVALID, "Destination must be an adjacent cell");
        }
        Tile source = board[fromRow][fromCol];
        if (source == null) {
            return new TargetCheck(false, MoveAction.INVALID, "No tile at source");
        }
        Tile target = board[toRow][toCol];
        if (target == null) {
            return new TargetCheck(true, MoveAction.MOVE, "Move into empty cell");
        }
        if (target.value() == source.value()) {
            return new TargetCheck(true, MoveAction.MERGE, "Merge matching adjacent tiles");
        }
        return new TargetCheck(false, MoveAction.INVALID, "Adjacent tile has a different value");
    }

    public List<AdjacentCandidate> getValidAdjacentTargets(Tile[][] board, int row, int col) {
        int[][] dirs = {{-1, 0}, {1, 0}, {0, -1}, {0, 1}};
        Direction[] dirEnums = {Direction.UP, Direction.DOWN, Direction.LEFT, Direction.RIGHT};
        List<AdjacentCandidate> list = new ArrayList<>(4);
        for (int i = 0; i < dirs.length; i++) {
            int tr = row + dirs[i][0];
            int tc = col + dirs[i][1];
            if (tr < 0 || tr >= GameState.GRID_SIZE || tc < 0 || tc >= GameState.GRID_SIZE) {
                continue;
            }
            TargetCheck check = checkPinchDragTarget(board, row, col, tr, tc);
            list.add(new AdjacentCandidate(tr, tc, dirEnums[i], check.valid(), check.action()));
        }
        return list;
    }

    public MoveOutcome applyPinchDragMove(GameState state, int fromRow, int fromCol, int toRow, int toCol) {
        if (state.isOverlayBlocking()) {
            return new MoveOutcome(state, false, 0, MoveAction.INVALID, "Game paused");
        }
        TargetCheck check = checkPinchDragTarget(state.board(), fromRow, fromCol, toRow, toCol);
        if (!check.valid()) {
            return new MoveOutcome(state, false, 0, MoveAction.INVALID, check.reason());
        }

        Tile[][] next = cloneBoardCleared(state.board());
        Tile source = next[fromRow][fromCol];
        next[fromRow][fromCol] = null;

        int scoreDelta = 0;
        if (check.action() == MoveAction.MOVE) {
            next[toRow][toCol] = source;
        } else {
            int mergedValue = source.value() * 2;
            next[toRow][toCol] = new Tile(nextTileId(), mergedValue, false, true);
            scoreDelta = mergedValue;
        }

        next = spawnRandomTile(next);
        GameState nextState = commitMove(state, next, scoreDelta);
        return new MoveOutcome(nextState, true, scoreDelta, check.action(), check.reason());
    }

    public GameState undo(GameState state) {
        if (!state.canUndo()) {
            return state;
        }
        List<GameState.HistorySnapshot> hist = state.history();
        GameState.HistorySnapshot last = hist.get(hist.size() - 1);
        List<GameState.HistorySnapshot> trimmed = hist.subList(0, hist.size() - 1);
        return new GameState(
                last.board(),
                last.score(),
                state.bestScore(),
                0,
                last.won(),
                last.keepPlaying(),
                false,
                trimmed
        );
    }

    public GameState continuePlaying(GameState state) {
        return new GameState(
                state.board(),
                state.score(),
                state.bestScore(),
                0,
                state.won(),
                true,
                state.gameOver(),
                state.history()
        );
    }

    public static boolean hasTileValue(Tile[][] board, int targetValue) {
        for (int r = 0; r < GameState.GRID_SIZE; r++) {
            for (int c = 0; c < GameState.GRID_SIZE; c++) {
                Tile t = board[r][c];
                if (t != null && t.value() >= targetValue) {
                    return true;
                }
            }
        }
        return false;
    }

    public static boolean hasValidMoves(Tile[][] board) {
        for (int r = 0; r < GameState.GRID_SIZE; r++) {
            for (int c = 0; c < GameState.GRID_SIZE; c++) {
                Tile cur = board[r][c];
                if (cur == null) {
                    return true;
                }
                if (r + 1 < GameState.GRID_SIZE && board[r + 1][c] != null
                        && board[r + 1][c].value() == cur.value()) {
                    return true;
                }
                if (c + 1 < GameState.GRID_SIZE && board[r][c + 1] != null
                        && board[r][c + 1].value() == cur.value()) {
                    return true;
                }
            }
        }
        return false;
    }

    private GameState commitMove(GameState prev, Tile[][] nextBoard, int scoreDelta) {
        int nextScore = prev.score() + scoreDelta;
        int nextBest = Math.max(prev.bestScore(), nextScore);
        boolean wonNow = prev.won() || hasTileValue(nextBoard, GameState.WIN_VALUE);
        boolean gameOver = !hasValidMoves(nextBoard);

        List<GameState.HistorySnapshot> prevHist = prev.history();
        int startIdx = Math.max(0, prevHist.size() - (MAX_UNDO_HISTORY - 1));
        List<GameState.HistorySnapshot> nextHist = new ArrayList<>(prevHist.subList(startIdx, prevHist.size()));
        nextHist.add(new GameState.HistorySnapshot(
                cloneBoardCleared(prev.board()),
                prev.score(),
                prev.won(),
                prev.keepPlaying()
        ));

        return new GameState(
                nextBoard,
                nextScore,
                nextBest,
                scoreDelta,
                wonNow,
                prev.keepPlaying(),
                gameOver,
                nextHist
        );
    }

    private LineResult slideLine(Tile[] line) {
        List<Tile> nonNull = new ArrayList<>(GameState.GRID_SIZE);
        for (Tile t : line) {
            if (t != null) {
                nonNull.add(t.clearedFlags());
            }
        }

        Tile[] mergedLine = new Tile[GameState.GRID_SIZE];
        int writeIdx = 0;
        int scoreDelta = 0;

        for (int i = 0; i < nonNull.size(); i++) {
            Tile current = nonNull.get(i);
            Tile next = (i + 1 < nonNull.size()) ? nonNull.get(i + 1) : null;
            if (next != null && current.value() == next.value()) {
                int mergedValue = current.value() * 2;
                mergedLine[writeIdx++] = new Tile(nextTileId(), mergedValue, false, true);
                scoreDelta += mergedValue;
                i++; // A tile can merge only once per move
            } else {
                mergedLine[writeIdx++] = current;
            }
        }

        boolean changed = false;
        for (int i = 0; i < GameState.GRID_SIZE; i++) {
            Tile a = line[i];
            Tile b = mergedLine[i];
            if ((a == null) != (b == null)) {
                changed = true;
                break;
            }
            if (a != null && (a.id() != b.id() || a.value() != b.value())) {
                changed = true;
                break;
            }
        }

        return new LineResult(mergedLine, scoreDelta, changed);
    }

    private static Tile[][] cloneBoardPreserveFlags(Tile[][] source) {
        Tile[][] copy = createEmptyBoard();
        for (int r = 0; r < GameState.GRID_SIZE; r++) {
            System.arraycopy(source[r], 0, copy[r], 0, GameState.GRID_SIZE);
        }
        return copy;
    }

    public enum MoveAction {
        MOVE,
        MERGE,
        INVALID
    }

    public record LineResult(Tile[] line, int scoreDelta, boolean changed) {}

    public record TargetCheck(boolean valid, MoveAction action, String reason) {}

    public record AdjacentCandidate(int row, int col, Direction direction, boolean valid, MoveAction action) {}

    public record MoveOutcome(GameState state, boolean moved, int scoreDelta, MoveAction action, String reason) {}
}

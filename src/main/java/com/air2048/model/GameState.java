package com.air2048.model;

import java.util.ArrayList;
import java.util.List;

public final class GameState {
    public static final int GRID_SIZE = 4;
    public static final int WIN_VALUE = 2048;

    private final Tile[][] board;
    private final int score;
    private final int bestScore;
    private final int lastScoreDelta;
    private final boolean won;
    private final boolean keepPlaying;
    private final boolean gameOver;
    private final List<HistorySnapshot> history;

    public record HistorySnapshot(Tile[][] board, int score, boolean won, boolean keepPlaying) {}

    public GameState(
            Tile[][] board,
            int score,
            int bestScore,
            int lastScoreDelta,
            boolean won,
            boolean keepPlaying,
            boolean gameOver,
            List<HistorySnapshot> history
    ) {
        this.board = board;
        this.score = score;
        this.bestScore = bestScore;
        this.lastScoreDelta = lastScoreDelta;
        this.won = won;
        this.keepPlaying = keepPlaying;
        this.gameOver = gameOver;
        this.history = List.copyOf(history);
    }

    public Tile[][] board() {
        return board;
    }

    public Tile tileAt(int row, int col) {
        return board[row][col];
    }

    public int score() {
        return score;
    }

    public int bestScore() {
        return bestScore;
    }

    public int lastScoreDelta() {
        return lastScoreDelta;
    }

    public boolean won() {
        return won;
    }

    public boolean keepPlaying() {
        return keepPlaying;
    }

    public boolean gameOver() {
        return gameOver;
    }

    public boolean isOverlayBlocking() {
        return (won && !keepPlaying) || gameOver;
    }

    public boolean canUndo() {
        return !history.isEmpty();
    }

    public int undoCount() {
        return history.size();
    }

    public List<HistorySnapshot> history() {
        return history;
    }

    public List<PositionedTile> flattenedTiles() {
        List<PositionedTile> list = new ArrayList<>();
        for (int r = 0; r < GRID_SIZE; r++) {
            for (int c = 0; c < GRID_SIZE; c++) {
                Tile t = board[r][c];
                if (t != null) {
                    list.add(new PositionedTile(t, r, c));
                }
            }
        }
        list.sort((a, b) -> Integer.compare(a.tile().id(), b.tile().id()));
        return list;
    }

    public record PositionedTile(Tile tile, int row, int col) {}
}

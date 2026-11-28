package com.air2048.model;

public record Tile(int id, int value, boolean isNew, boolean isMerged) {
    public Tile clearedFlags() {
        return new Tile(id, value, false, false);
    }
}

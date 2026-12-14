package com.moilele.addon.build;

import net.minecraft.block.BlockState;
import net.minecraft.util.math.BlockPos;

import java.util.List;

/** Non-air blocks of a schematic, positions relative to the schematic's minimum corner. */
public class Schematic {
    public record Entry(BlockPos rel, BlockState state) {}

    public final String name;
    public final List<Entry> entries;
    public final int sizeX, sizeY, sizeZ;

    public Schematic(String name, List<Entry> entries, int sizeX, int sizeY, int sizeZ) {
        this.name = name;
        this.entries = entries;
        this.sizeX = sizeX;
        this.sizeY = sizeY;
        this.sizeZ = sizeZ;
    }
}

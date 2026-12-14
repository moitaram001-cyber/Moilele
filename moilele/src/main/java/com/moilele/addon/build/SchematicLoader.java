package com.moilele.addon.build;

import net.minecraft.block.Block;
import net.minecraft.block.BlockState;
import net.minecraft.nbt.NbtCompound;
import net.minecraft.nbt.NbtIo;
import net.minecraft.nbt.NbtList;
import net.minecraft.nbt.NbtSizeTracker;
import net.minecraft.registry.Registries;
import net.minecraft.state.property.Property;
import net.minecraft.util.Identifier;
import net.minecraft.util.math.BlockPos;

import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Reads .litematic (Litematica) and vanilla structure .nbt files.
 * Safe to call from a worker thread (does not touch the world).
 * NOTE: the NBT getters below use the 1.21.5+ API (fallback values / Optional).
 */
public final class SchematicLoader {
    private SchematicLoader() {}

    private record Raw(int x, int y, int z, BlockState state) {}

    public static Schematic load(Path path) throws IOException {
        String file = path.getFileName().toString();
        String lower = file.toLowerCase(Locale.ROOT);
        NbtCompound root = NbtIo.readCompressed(path, NbtSizeTracker.ofUnlimitedBytes());

        List<Raw> raw = new ArrayList<>();
        if (lower.endsWith(".litematic")) readLitematic(root, raw);
        else if (lower.endsWith(".nbt")) readStructure(root, raw);
        else throw new IOException("Định dạng chưa hỗ trợ (chỉ .litematic và .nbt)");

        if (raw.isEmpty()) throw new IOException("Schematic không có block nào");

        int minX = Integer.MAX_VALUE, minY = Integer.MAX_VALUE, minZ = Integer.MAX_VALUE;
        int maxX = Integer.MIN_VALUE, maxY = Integer.MIN_VALUE, maxZ = Integer.MIN_VALUE;
        for (Raw r : raw) {
            minX = Math.min(minX, r.x); minY = Math.min(minY, r.y); minZ = Math.min(minZ, r.z);
            maxX = Math.max(maxX, r.x); maxY = Math.max(maxY, r.y); maxZ = Math.max(maxZ, r.z);
        }

        List<Schematic.Entry> entries = new ArrayList<>(raw.size());
        for (Raw r : raw) entries.add(new Schematic.Entry(new BlockPos(r.x - minX, r.y - minY, r.z - minZ), r.state));
        return new Schematic(file, entries, maxX - minX + 1, maxY - minY + 1, maxZ - minZ + 1);
    }

    // ---------------------------------------------------------------- litematic

    private static void readLitematic(NbtCompound root, List<Raw> out) throws IOException {
        NbtCompound regions = root.getCompoundOrEmpty("Regions");
        if (regions.getKeys().isEmpty()) throw new IOException("File .litematic không có Regions");

        for (String key : regions.getKeys()) {
            NbtCompound region = regions.getCompoundOrEmpty(key);
            NbtCompound pos = region.getCompoundOrEmpty("Position");
            NbtCompound size = region.getCompoundOrEmpty("Size");

            int px = pos.getInt("x", 0), py = pos.getInt("y", 0), pz = pos.getInt("z", 0);
            int sx = size.getInt("x", 0), sy = size.getInt("y", 0), sz = size.getInt("z", 0);
            int ax = Math.abs(sx), ay = Math.abs(sy), az = Math.abs(sz);
            if (ax == 0 || ay == 0 || az == 0) continue;

            // A negative size means the region extends in the negative direction from Position.
            int minX = px + (sx < 0 ? sx + 1 : 0);
            int minY = py + (sy < 0 ? sy + 1 : 0);
            int minZ = pz + (sz < 0 ? sz + 1 : 0);

            NbtList palette = region.getListOrEmpty("BlockStatePalette");
            BlockState[] states = new BlockState[palette.size()];
            for (int i = 0; i < states.length; i++) states[i] = parseState(palette.getCompoundOrEmpty(i));

            long[] data = region.getLongArray("BlockStates").orElse(new long[0]);
            int bits = Math.max(2, 32 - Integer.numberOfLeadingZeros(Math.max(1, states.length - 1)));
            long mask = (1L << bits) - 1L;
            long total = (long) ax * ay * az;

            for (long idx = 0; idx < total; idx++) {
                long bitIndex = idx * bits;
                int startLong = (int) (bitIndex >>> 6);
                int offset = (int) (bitIndex & 63L);
                if (startLong >= data.length) break;

                long value = data[startLong] >>> offset;
                if (offset + bits > 64 && startLong + 1 < data.length) {
                    value |= data[startLong + 1] << (64 - offset);
                }
                value &= mask;
                if (value >= states.length) continue;

                BlockState state = states[(int) value];
                if (state.isAir()) continue;

                int x = (int) (idx % ax);
                int z = (int) ((idx / ax) % az);
                int y = (int) (idx / ((long) ax * az));
                out.add(new Raw(minX + x, minY + y, minZ + z, state));
            }
        }
    }

    // ---------------------------------------------------------------- vanilla .nbt

    private static void readStructure(NbtCompound root, List<Raw> out) {
        NbtList palette = root.getListOrEmpty("palette");
        BlockState[] states = new BlockState[palette.size()];
        for (int i = 0; i < states.length; i++) states[i] = parseState(palette.getCompoundOrEmpty(i));

        NbtList blocks = root.getListOrEmpty("blocks");
        for (int i = 0; i < blocks.size(); i++) {
            NbtCompound b = blocks.getCompoundOrEmpty(i);
            NbtList pos = b.getListOrEmpty("pos");
            int idx = b.getInt("state", -1);
            if (idx < 0 || idx >= states.length || pos.size() < 3) continue;
            BlockState state = states[idx];
            if (state.isAir()) continue;
            out.add(new Raw(pos.getInt(0, 0), pos.getInt(1, 0), pos.getInt(2, 0), state));
        }
    }

    // ---------------------------------------------------------------- block state

    private static BlockState parseState(NbtCompound tag) {
        Identifier id = Identifier.tryParse(tag.getString("Name", "minecraft:air"));
        if (id == null) return net.minecraft.block.Blocks.AIR.getDefaultState();

        Block block = Registries.BLOCK.get(id); // unknown ids resolve to air
        BlockState state = block.getDefaultState();

        NbtCompound props = tag.getCompoundOrEmpty("Properties");
        for (String key : props.getKeys()) {
            Property<?> property = block.getStateManager().getProperty(key);
            if (property != null) state = withProperty(state, property, props.getString(key, ""));
        }
        return state;
    }

    private static <T extends Comparable<T>> BlockState withProperty(BlockState state, Property<T> property, String value) {
        return property.parse(value).map(v -> state.with(property, v)).orElse(state);
    }
}

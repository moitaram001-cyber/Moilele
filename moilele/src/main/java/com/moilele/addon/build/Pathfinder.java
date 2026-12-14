package com.moilele.addon.build;

import net.minecraft.block.Block;
import net.minecraft.block.BlockState;
import net.minecraft.block.Blocks;
import net.minecraft.client.world.ClientWorld;
import net.minecraft.registry.tag.FluidTags;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;

import java.util.*;

import static meteordevelopment.meteorclient.MeteorClient.mc;

/**
 * Time-sliced A* over "standing positions" (feet block). Call step(budget) once per tick;
 * it only reads the client world on the client thread, so no threading issues.
 * Moves: walk (4 directions), step up 1 block, drop up to maxDrop blocks.
 * Water/lava/fire/cactus/magma/cobweb are treated as not walkable.
 */
public class Pathfinder {
    private static final class Node {
        final BlockPos pos;
        Node parent;
        double g = Double.POSITIVE_INFINITY, f;
        boolean closed;
        Node(BlockPos pos) { this.pos = pos; }
    }

    private static final Set<Block> HAZARD = Set.of(
        Blocks.FIRE, Blocks.SOUL_FIRE, Blocks.COBWEB, Blocks.SWEET_BERRY_BUSH, Blocks.WITHER_ROSE,
        Blocks.POWDER_SNOW, Blocks.CACTUS, Blocks.MAGMA_BLOCK, Blocks.CAMPFIRE, Blocks.SOUL_CAMPFIRE
    );

    private final PriorityQueue<Node> open = new PriorityQueue<>(Comparator.comparingDouble(n -> n.f));
    private final Map<Long, Node> nodes = new HashMap<>();
    private final BlockPos target;
    private final double range;
    private final int maxDrop, maxNodes;

    private int expanded;
    private boolean done;
    private List<BlockPos> path;

    public Pathfinder(BlockPos start, BlockPos target, double range, int maxDrop, int maxNodes) {
        this.target = target;
        this.range = range;
        this.maxDrop = maxDrop;
        this.maxNodes = maxNodes;

        Node s = new Node(start);
        s.g = 0;
        s.f = heuristic(start);
        open.add(s);
        nodes.put(start.asLong(), s);
    }

    /** @return true when finished (check getPath(): null means no path). */
    public boolean step(int budget) {
        if (done) return true;
        while (budget-- > 0) {
            Node cur = open.poll();
            if (cur == null) { done = true; return true; }
            if (cur.closed) continue;
            cur.closed = true;

            if (isGoal(cur.pos)) { path = rebuild(cur); done = true; return true; }
            if (++expanded > maxNodes) { done = true; return true; }
            expand(cur);
        }
        return false;
    }

    public List<BlockPos> getPath() { return path; }

    // ------------------------------------------------------------------ search

    private boolean isGoal(BlockPos p) {
        if (p.equals(target) || p.up().equals(target)) return false;
        double dx = p.getX() + 0.5 - (target.getX() + 0.5);
        double dy = p.getY() + 1.62 - (target.getY() + 0.5);
        double dz = p.getZ() + 0.5 - (target.getZ() + 0.5);
        double r = Math.max(1.0, range - 0.4);
        return dx * dx + dy * dy + dz * dz <= r * r;
    }

    private double heuristic(BlockPos p) {
        return Math.max(0, Math.sqrt(p.getSquaredDistance(target)) - range);
    }

    private void expand(Node cur) {
        BlockPos p = cur.pos;
        for (Direction d : Direction.Type.HORIZONTAL) {
            BlockPos n = p.offset(d);

            if (canStand(n)) {
                relax(cur, n, 1.0);
            } else if (passable(p.up(2)) && canStand(n.up())) {
                relax(cur, n.up(), 1.8); // step up (jump)
            } else if (passable(n) && passable(n.up())) {
                for (int k = 1; k <= maxDrop; k++) { // drop down
                    BlockPos m = n.down(k);
                    if (canStand(m)) { relax(cur, m, 1.0 + 0.5 * k); break; }
                    if (!passable(m)) break;
                }
            }
        }
    }

    private void relax(Node cur, BlockPos p, double cost) {
        double g = cur.g + cost;
        Node n = nodes.computeIfAbsent(p.asLong(), k -> new Node(p));
        if (n.closed || g >= n.g) return;
        n.g = g;
        n.parent = cur;
        n.f = g + heuristic(p);
        open.add(n);
    }

    private static List<BlockPos> rebuild(Node goal) {
        ArrayList<BlockPos> list = new ArrayList<>();
        for (Node n = goal; n != null; n = n.parent) list.add(n.pos);
        Collections.reverse(list);
        if (list.size() > 1) list.remove(0); // drop the start node
        return list;
    }

    // ------------------------------------------------------------------ world checks

    private static boolean loaded(BlockPos p) {
        return mc.world.getChunkManager().isChunkLoaded(p.getX() >> 4, p.getZ() >> 4);
    }

    public static boolean passable(BlockPos p) {
        ClientWorld w = mc.world;
        if (!loaded(p)) return false;
        BlockState s = w.getBlockState(p);
        if (!s.getFluidState().isEmpty()) return false;
        if (!s.getCollisionShape(w, p).isEmpty()) return false;
        return !HAZARD.contains(s.getBlock());
    }

    private static boolean solidFloor(BlockPos p) {
        ClientWorld w = mc.world;
        if (!loaded(p)) return false;
        BlockState s = w.getBlockState(p);
        return s.isSideSolidFullSquare(w, p, Direction.UP) && !HAZARD.contains(s.getBlock());
    }

    private static boolean nearLava(BlockPos p) {
        ClientWorld w = mc.world;
        if (w.getFluidState(p).isIn(FluidTags.LAVA) || w.getFluidState(p.up()).isIn(FluidTags.LAVA)
            || w.getFluidState(p.down()).isIn(FluidTags.LAVA)) return true;
        for (Direction d : Direction.Type.HORIZONTAL) {
            BlockPos n = p.offset(d);
            if (w.getFluidState(n).isIn(FluidTags.LAVA) || w.getFluidState(n.down()).isIn(FluidTags.LAVA)) return true;
        }
        return false;
    }

    public static boolean canStand(BlockPos p) {
        if (p.getY() <= mc.world.getBottomY() + 1) return false;
        return passable(p) && passable(p.up()) && solidFloor(p.down()) && !nearLava(p);
    }
}

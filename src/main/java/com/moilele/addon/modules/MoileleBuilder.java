package com.moilele.addon.modules;

import com.moilele.addon.MoileleAddon;
import com.moilele.addon.build.Pathfinder;
import com.moilele.addon.build.Schematic;
import com.moilele.addon.build.SchematicFiles;
import com.moilele.addon.build.SchematicLoader;
import meteordevelopment.meteorclient.events.game.GameLeftEvent;
import meteordevelopment.meteorclient.events.world.TickEvent;
import meteordevelopment.meteorclient.settings.*;
import meteordevelopment.meteorclient.systems.modules.Module;
import meteordevelopment.meteorclient.utils.misc.Keybind;
import meteordevelopment.meteorclient.utils.player.FindItemResult;
import meteordevelopment.meteorclient.utils.player.InvUtils;
import meteordevelopment.meteorclient.utils.world.BlockUtils;
import meteordevelopment.orbit.EventHandler;
import net.minecraft.block.BlockState;
import net.minecraft.item.Item;
import net.minecraft.item.Items;
import net.minecraft.registry.RegistryKey;
import net.minecraft.registry.tag.FluidTags;
import net.minecraft.util.BlockRotation;
import net.minecraft.util.hit.BlockHitResult;
import net.minecraft.util.hit.HitResult;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;
import net.minecraft.util.math.MathHelper;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.World;

import java.io.File;
import java.util.*;
import java.util.concurrent.CompletableFuture;

import static meteordevelopment.meteorclient.MeteorClient.mc;

public class MoileleBuilder extends Module {
    public enum Mode { MANUAL, SEMI_AUTO, FULL_AUTO }
    public enum Priority { LOWEST_FIRST, NEAREST_FIRST }
    public enum State { IDLE, RUNNING, PAUSED }
    public enum Rot { DEG_0, DEG_90, DEG_180, DEG_270 }

    private record Target(BlockPos pos, BlockState state) {}

    // ------------------------------------------------------------------ settings

    private final SettingGroup sgBuild = settings.createGroup("Build");
    private final SettingGroup sgMove = settings.createGroup("Movement");
    private final SettingGroup sgInv = settings.createGroup("Inventory");
    private final SettingGroup sgSafety = settings.createGroup("Safety");

    private final Setting<Mode> mode = sgBuild.add(new EnumSetting.Builder<Mode>()
        .name("build-mode").description("MANUAL: auto-pick block. SEMI_AUTO: auto-place, you walk. FULL_AUTO: everything.")
        .defaultValue(Mode.FULL_AUTO).build());
    private final Setting<String> schematicFile = sgBuild.add(new StringSetting.Builder()
        .name("schematic-file").description("File name in .minecraft/schematics (e.g. Ngon). Loaded each time you turn the module ON, origin = where you stand.")
        .defaultValue("").build());
    private final Setting<Rot> schematicRotation = sgBuild.add(new EnumSetting.Builder<Rot>()
        .name("schematic-rotation").description("Rotate the schematic clockwise when loading.")
        .defaultValue(Rot.DEG_0).build());
    private final Setting<Boolean> autoStart = sgBuild.add(new BoolSetting.Builder()
        .name("auto-start").description("Start building right after the schematic is loaded (SEMI_AUTO / FULL_AUTO).")
        .defaultValue(true).build());
    private final Setting<Double> range = sgBuild.add(new DoubleSetting.Builder()
        .name("build-range").description("Max distance from your eyes to the block being placed.")
        .defaultValue(4.0).min(1).sliderMax(5.5).build());
    private final Setting<Integer> placeDelay = sgBuild.add(new IntSetting.Builder()
        .name("place-delay").description("Ticks to wait between placements.")
        .defaultValue(2).min(0).sliderMax(20).build());
    private final Setting<Priority> priority = sgBuild.add(new EnumSetting.Builder<Priority>()
        .name("block-priority").description("Order in which missing blocks are built.")
        .defaultValue(Priority.LOWEST_FIRST).build());
    private final Setting<Boolean> retryFailed = sgBuild.add(new BoolSetting.Builder()
        .name("retry-failed-placement").description("Retry a block that failed to place.")
        .defaultValue(true).build());
    private final Setting<Integer> retryCount = sgBuild.add(new IntSetting.Builder()
        .name("retry-count").description("How many times to retry before skipping a block.")
        .defaultValue(3).min(1).sliderMax(10).visible(retryFailed::get).build());
    private final Setting<Boolean> rotate = sgBuild.add(new BoolSetting.Builder()
        .name("rotation").description("Rotate towards the block when placing.")
        .defaultValue(true).build());
    private final Setting<Boolean> ignoreExisting = sgBuild.add(new BoolSetting.Builder()
        .name("ignore-existing-blocks").description("If off, wrong blocks already in the way are counted and shown in status (never broken).")
        .defaultValue(true).build());

    private final Setting<Boolean> autoWalk = sgMove.add(new BoolSetting.Builder()
        .name("auto-walk").description("FULL_AUTO: walk to the build position.").defaultValue(true).build());
    private final Setting<Boolean> autoSprint = sgMove.add(new BoolSetting.Builder()
        .name("auto-sprint").description("Sprint on long safe stretches.").defaultValue(true).build());
    private final Setting<Boolean> autoJump = sgMove.add(new BoolSetting.Builder()
        .name("auto-jump").description("Jump up 1-block steps.").defaultValue(true).build());
    private final Setting<Boolean> autoPathfinding = sgMove.add(new BoolSetting.Builder()
        .name("auto-pathfinding").description("A* pathfinding. If off, walks in a straight line (no obstacle avoidance).")
        .defaultValue(true).build());
    private final Setting<Integer> maxDrop = sgMove.add(new IntSetting.Builder()
        .name("safe-walk-max-drop").description("Max blocks the path may drop down.").defaultValue(2).min(0).sliderMax(3).build());
    private final Setting<Double> rotationSpeed = sgMove.add(new DoubleSetting.Builder()
        .name("rotation-speed").description("Max degrees per tick when turning to walk.")
        .defaultValue(45).min(5).sliderMax(180).build());

    private final Setting<Boolean> autoSelect = sgInv.add(new BoolSetting.Builder()
        .name("auto-select-block").description("Select the right block in hotbar.").defaultValue(true).build());
    private final Setting<Boolean> autoMoveToHotbar = sgInv.add(new BoolSetting.Builder()
        .name("auto-move-to-hotbar").description("Move the needed block from inventory to the hotbar slot below.")
        .defaultValue(true).build());
    private final Setting<Integer> hotbarSlot = sgInv.add(new IntSetting.Builder()
        .name("hotbar-slot").description("Hotbar slot (1-9) used as the build slot. Its item gets swapped out.")
        .defaultValue(9).range(1, 9).sliderRange(1, 9).build());
    private final Setting<Boolean> missingWarning = sgInv.add(new BoolSetting.Builder()
        .name("missing-block-warning").description("Warn in chat when blocks are missing.").defaultValue(true).build());

    private final Setting<Boolean> stopNearLava = sgSafety.add(new BoolSetting.Builder()
        .name("stop-near-lava").description("Pause when lava is next to you.").defaultValue(true).build());
    private final Setting<Boolean> stopNearVoid = sgSafety.add(new BoolSetting.Builder()
        .name("stop-near-void").description("Pause when falling or near the world bottom.").defaultValue(true).build());
    private final Setting<Boolean> stopWhenPathBlocked = sgSafety.add(new BoolSetting.Builder()
        .name("stop-when-path-is-blocked").description("Pause instead of skipping a block that cannot be reached.")
        .defaultValue(false).build());
    private final Setting<Boolean> stopWhenInventoryEmpty = sgSafety.add(new BoolSetting.Builder()
        .name("stop-when-inventory-is-empty").description("Pause when the blocks needed are not in your inventory.")
        .defaultValue(true).build());
    private final Setting<Keybind> emergencyKey = sgSafety.add(new KeybindSetting.Builder()
        .name("emergency-stop-key").description("Hold/press to pause immediately and release movement keys.")
        .defaultValue(Keybind.none()).build());

    // ------------------------------------------------------------------ state

    private Schematic schematic;
    private BlockPos origin;
    private int rotation; // quarter turns clockwise

    private final List<Target> targets = new ArrayList<>();
    private final Map<Long, Target> targetMap = new HashMap<>();

    private List<Target> remaining = new ArrayList<>();
    private List<Target> scanBuf = new ArrayList<>();
    private int scanCursor, scanWrong, wrongBlocks;
    private boolean scanned;

    private final Set<Long> failed = new HashSet<>();
    private final Set<Long> unreachable = new HashSet<>();
    private final Set<Item> missingItems = new LinkedHashSet<>();

    private State state = State.IDLE;
    private String lastError = "-";
    private String movementStatus = "Idle";
    private RegistryKey<World> dim;

    private Target current, pending;
    private int placeCooldown, pendingTicks, attempts, idleTicks, missingWarnTicks;

    private Pathfinder pathfinder;
    private List<BlockPos> path;
    private int pathIdx, stuck, pathAttempts;

    public MoileleBuilder() {
        super(MoileleAddon.CATEGORY, "MOILELE", "Auto build from Schematic: auto move, auto place, easy place.");
    }

    // ------------------------------------------------------------------ public API (used by the command)

    public void setSchematic(Schematic s, BlockPos newOrigin) {
        stop();
        schematic = s;
        origin = newOrigin;
        rotation = 0;
        rebuildTargets();
    }

    public void setOrigin(BlockPos pos) {
        origin = pos;
        if (schematic != null) rebuildTargets();
    }

    public void setRotation(int quarterTurns) {
        rotation = ((quarterTurns % 4) + 4) % 4;
        if (schematic != null) rebuildTargets();
    }

    public boolean hasSchematic() { return schematic != null; }

    public boolean start() {
        if (schematic == null || mc.world == null || mc.player == null) return false;
        failed.clear();
        unreachable.clear();
        resetNav();
        current = pending = null;
        dim = mc.world.getRegistryKey();
        lastError = "-";
        state = State.RUNNING;
        if (!isActive()) toggle();
        return true;
    }

    public void pause(String reason) {
        if (state == State.RUNNING) state = State.PAUSED;
        stopMoving();
        resetNav();
        current = null;
        lastError = reason;
        movementStatus = "Paused";
        warning("%s", reason);
    }

    public boolean resume() {
        if (state != State.PAUSED) return false;
        failed.clear();
        unreachable.clear();
        lastError = "-";
        state = State.RUNNING;
        return true;
    }

    public void stop() {
        state = State.IDLE;
        stopMoving();
        resetNav();
        current = pending = null;
        movementStatus = "Idle";
    }

    public void reset() {
        stop();
        failed.clear();
        unreachable.clear();
        missingItems.clear();
        lastError = "-";
        restartScan();
    }

    public List<String> statusLines() {
        List<String> l = new ArrayList<>();
        l.add("Mode: " + mode.get() + " | State: " + state);
        if (schematic == null) { l.add("Chưa load schematic (.moilele load <file>)"); return l; }
        l.add("Schematic: " + schematic.name + " (" + schematic.sizeX + "x" + schematic.sizeY + "x" + schematic.sizeZ + ")");
        l.add("Origin: " + origin.toShortString() + " | Rotation: " + (rotation * 90));
        l.add("Position: " + (mc.player == null ? "-" : mc.player.getBlockPos().toShortString()));
        l.add("Blocks Remaining: " + (scanned ? remaining.size() : "scanning...") + " | Blocks Placed: " + placedCount() + "/" + targets.size());
        l.add("Build Progress: " + progressPercent() + "%");
        l.add("Movement: " + movementStatus);
        if (!missingItems.isEmpty()) l.add("Missing Blocks: " + itemNames(missingItems));
        if (!ignoreExisting.get()) l.add("Wrong blocks in the way: " + wrongBlocks);
        if (!failed.isEmpty()) l.add("Failed positions: " + failed.size());
        l.add("Last Error: " + lastError);
        return l;
    }

    @Override
    public String getInfoString() {
        if (schematic == null) return null;
        return progressPercent() + "%";
    }

    // ------------------------------------------------------------------ lifecycle

    @Override
    public void onActivate() {
        if (mc.player == null || mc.world == null) return;

        String name = schematicFile.get().trim();
        if (name.isEmpty()) {
            if (schematic == null) error("Chưa nhập tên file. Mở settings MOILELE > schematic-file (ví dụ: Ngon).");
            else if (autoStart.get() && mode.get() != Mode.MANUAL) start();
            return;
        }

        File file = SchematicFiles.find(name);
        if (file == null) {
            error("Không thấy file '%s'. Đặt vào: %s", name, SchematicFiles.folders().get(1).getAbsolutePath());
            return;
        }

        BlockPos where = mc.player.getBlockPos();
        info("Đang đọc %s ...", file.getName());
        CompletableFuture.supplyAsync(() -> {
            try { return SchematicLoader.load(file.toPath()); }
            catch (Exception e) { throw new RuntimeException(e.getMessage() == null ? e.toString() : e.getMessage(), e); }
        }).whenComplete((loaded, err) -> mc.execute(() -> {
            if (err != null) {
                Throwable root = err.getCause() != null ? err.getCause() : err;
                error("Không đọc được schematic: %s", root.getMessage());
                return;
            }
            if (!isActive()) return; // turned off while loading
            setSchematic(loaded, where);
            setRotation(schematicRotation.get().ordinal());
            info("Đã load %s: %s block. Gốc xây = %s", loaded.name, loaded.entries.size(), where.toShortString());
            if (autoStart.get() && mode.get() != Mode.MANUAL) start();
        }));
    }

    @Override
    public void onDeactivate() {
        stop();
    }

    @EventHandler
    private void onGameLeft(GameLeftEvent event) {
        stop();
    }

    // ------------------------------------------------------------------ tick

    @EventHandler
    private void onTick(TickEvent.Pre event) {
        if (mc.player == null || mc.world == null || schematic == null || targets.isEmpty()) return;

        if (state == State.RUNNING && emergencyKey.get().isPressed()) {
            pause("Emergency stop");
            return;
        }

        scanStep();

        if (mode.get() == Mode.MANUAL) {
            manualTick();
            return;
        }
        if (state != State.RUNNING) return;
        runTick();
    }

    private void runTick() {
        if (dim != null && !dim.equals(mc.world.getRegistryKey())) {
            pause("Đã đổi thế giới");
            return;
        }
        if (safetyCheck()) return;
        if (!scanned) return;
        if (placeCooldown > 0) placeCooldown--;

        if (pending != null) {
            verifyPending();
            if (pending != null) return;
        }

        if (remaining.isEmpty()) {
            finish();
            return;
        }

        Target t = current;
        if (t != null && !stillNeeded(t)) t = null;
        if (t == null) {
            current = t = pickTarget();
            resetNav();
        }

        if (t == null) {
            idleTicks++;
            stopMoving();
            if (mode.get() == Mode.SEMI_AUTO) {
                movementStatus = "Waiting for player to move";
                if (missingWarning.get() && !missingItems.isEmpty() && missingWarnTicks++ % 100 == 0) {
                    warning("Thiếu block: %s", itemNames(missingItems));
                }
                return;
            }
            movementStatus = "No placeable block";
            if (idleTicks > 60 && !missingItems.isEmpty() && stopWhenInventoryEmpty.get()) {
                pause("Thiếu block: " + itemNames(missingItems));
            } else if (idleTicks > 200) {
                pause(missingItems.isEmpty()
                    ? "Các block còn lại không thể đặt (thiếu điểm tựa hoặc không tới được)"
                    : "Thiếu block: " + itemNames(missingItems));
            }
            return;
        }
        idleTicks = 0;

        double r = range.get();
        double d2 = mc.player.getEyePos().squaredDistanceTo(Vec3d.ofCenter(t.pos()));
        if (d2 <= r * r) {
            stopMoving();
            movementStatus = "Placing";
            placeStep(t);
        } else if (mode.get() == Mode.FULL_AUTO && autoWalk.get()) {
            navigate(t);
        } else {
            movementStatus = "Waiting for player to move";
            current = null;
        }
    }

    // ------------------------------------------------------------------ placing

    private void placeStep(Target t) {
        if (placeCooldown > 0) return;

        Item item = t.state().getBlock().asItem();
        FindItemResult hotbar = InvUtils.findInHotbar(item);

        if (!hotbar.found()) {
            FindItemResult inv = InvUtils.find(item);
            if (!inv.found() || !autoMoveToHotbar.get()) {
                missingItems.add(item);
                current = null;
                return;
            }
            InvUtils.move().from(inv.slot()).toHotbar(hotbarSlot.get() - 1);
            placeCooldown = 2;
            return;
        }

        if (BlockUtils.place(t.pos(), hotbar, rotate.get(), 50)) {
            pending = t;
            pendingTicks = 0;
            placeCooldown = placeDelay.get();
        } else {
            registerAttempt(t, "Không đặt được block tại " + t.pos().toShortString());
        }
    }

    private void verifyPending() {
        if (mc.world.getBlockState(pending.pos()).getBlock() == pending.state().getBlock()) {
            pending = null;
            current = null;
            attempts = 0;
            return;
        }
        if (++pendingTicks > 8) {
            Target t = pending;
            pending = null;
            registerAttempt(t, "Server không nhận block tại " + t.pos().toShortString());
        }
    }

    private void registerAttempt(Target t, String error) {
        attempts++;
        int limit = retryFailed.get() ? retryCount.get() : 1;
        if (attempts >= limit) {
            failed.add(t.pos().asLong());
            lastError = error;
            current = null;
            attempts = 0;
        }
    }

    private boolean stillNeeded(Target t) {
        if (failed.contains(t.pos().asLong()) || unreachable.contains(t.pos().asLong())) return false;
        BlockState ws = mc.world.getBlockState(t.pos());
        return ws.isReplaceable() && ws.getBlock() != t.state().getBlock();
    }

    // ------------------------------------------------------------------ choosing the next block

    private Target pickTarget() {
        missingItems.clear();
        Vec3d eye = mc.player.getEyePos();
        double r2 = range.get() * range.get();
        boolean semi = mode.get() == Mode.SEMI_AUTO;
        Map<Item, Boolean> has = new HashMap<>();

        Target best = null;
        double bestScore = Double.MAX_VALUE;

        for (Target t : remaining) {
            long key = t.pos().asLong();
            if (failed.contains(key) || unreachable.contains(key)) continue;
            if (!mc.world.getChunkManager().isChunkLoaded(t.pos().getX() >> 4, t.pos().getZ() >> 4)) continue;
            if (!stillNeeded(t)) continue;

            Item item = t.state().getBlock().asItem();
            if (item == Items.AIR) continue; // fluids etc. cannot be placed from an item

            double d2 = eye.squaredDistanceTo(Vec3d.ofCenter(t.pos()));
            if (semi && d2 > r2) continue;
            if (!supported(t.pos())) continue;

            if (!has.computeIfAbsent(item, i -> InvUtils.find(i).found())) {
                missingItems.add(item);
                continue;
            }

            double score = priority.get() == Priority.LOWEST_FIRST ? t.pos().getY() * 1.0e7 + d2 : d2;
            if (score < bestScore) { bestScore = score; best = t; }
        }
        return best;
    }

    /** A block can only be placed if at least one neighbour is a real block to click against. */
    private boolean supported(BlockPos pos) {
        for (Direction d : Direction.values()) {
            BlockState s = mc.world.getBlockState(pos.offset(d));
            if (!s.isReplaceable() && !s.isAir()) return true;
        }
        return false;
    }

    // ------------------------------------------------------------------ scanning the schematic (time-sliced)

    private void scanStep() {
        int budget = 3000;
        while (budget-- > 0 && scanCursor < targets.size()) {
            Target t = targets.get(scanCursor++);
            BlockPos p = t.pos();
            if (!mc.world.getChunkManager().isChunkLoaded(p.getX() >> 4, p.getZ() >> 4)) { scanBuf.add(t); continue; }
            BlockState ws = mc.world.getBlockState(p);
            if (ws.getBlock() == t.state().getBlock()) continue;
            if (!ws.isReplaceable()) { scanWrong++; continue; }
            scanBuf.add(t);
        }
        if (scanCursor >= targets.size()) {
            remaining = scanBuf;
            wrongBlocks = scanWrong;
            scanned = true;
            scanBuf = new ArrayList<>();
            scanWrong = 0;
            scanCursor = 0;
        }
    }

    private void restartScan() {
        scanCursor = 0;
        scanWrong = 0;
        scanBuf = new ArrayList<>();
        remaining = new ArrayList<>();
        scanned = false;
    }

    private void rebuildTargets() {
        targets.clear();
        targetMap.clear();
        BlockRotation rot = switch (rotation) {
            case 1 -> BlockRotation.CLOCKWISE_90;
            case 2 -> BlockRotation.CLOCKWISE_180;
            case 3 -> BlockRotation.COUNTERCLOCKWISE_90;
            default -> BlockRotation.NONE;
        };
        for (Schematic.Entry e : schematic.entries) {
            int x = e.rel().getX(), z = e.rel().getZ();
            for (int i = 0; i < rotation; i++) { int nx = -z; z = x; x = nx; } // 90 deg clockwise seen from above
            BlockPos pos = origin.add(x, e.rel().getY(), z);
            Target t = new Target(pos, e.state().rotate(rot));
            targets.add(t);
            targetMap.put(pos.asLong(), t);
        }
        failed.clear();
        unreachable.clear();
        restartScan();
    }

    private void finish() {
        state = State.IDLE;
        stopMoving();
        resetNav();
        current = null;
        movementStatus = "Idle";
        info("BUILD COMPLETE");
    }

    private int placedCount() {
        if (!scanned) return 0;
        return Math.max(0, targets.size() - remaining.size() - wrongBlocks);
    }

    private int progressPercent() {
        if (targets.isEmpty() || !scanned) return 0;
        return (int) (100L * placedCount() / targets.size());
    }

    // ------------------------------------------------------------------ MANUAL mode

    private void manualTick() {
        if (!autoSelect.get()) return;
        if (!(mc.crosshairTarget instanceof BlockHitResult hit) || hit.getType() != HitResult.Type.BLOCK) return;

        BlockPos pos = hit.getBlockPos();
        if (!mc.world.getBlockState(pos).isReplaceable()) pos = pos.offset(hit.getSide());

        Target t = targetMap.get(pos.asLong());
        if (t == null) return;

        Item item = t.state().getBlock().asItem();
        if (item == Items.AIR || mc.player.getMainHandStack().isOf(item)) return;

        FindItemResult hotbar = InvUtils.findInHotbar(item);
        if (hotbar.found()) {
            InvUtils.swap(hotbar.slot(), false);
        } else if (autoMoveToHotbar.get()) {
            FindItemResult inv = InvUtils.find(item);
            if (inv.found()) InvUtils.move().from(inv.slot()).toHotbar(hotbarSlot.get() - 1);
        }
    }

    // ------------------------------------------------------------------ movement

    private void navigate(Target t) {
        if (!autoPathfinding.get()) {
            movementStatus = "Walking (straight line)";
            Vec3d p = mc.player.getPos();
            walk(t.pos().getX() + 0.5 - p.x, t.pos().getZ() + 0.5 - p.z, false, true);
            if (++stuck > 400) { markUnreachable(t, "Đi thẳng nhưng không tới được"); }
            return;
        }

        if (pathfinder == null && path == null) {
            if (++pathAttempts > 3) { markUnreachable(t, "Không tìm được đường tới " + t.pos().toShortString()); return; }
            pathfinder = new Pathfinder(mc.player.getBlockPos(), t.pos(), range.get(), maxDrop.get(), 6000);
        }

        if (pathfinder != null) {
            stopMoving();
            movementStatus = "Pathfinding";
            if (pathfinder.step(500)) {
                path = pathfinder.getPath();
                pathfinder = null;
                pathIdx = 0;
                stuck = 0;
                if (path == null) markUnreachable(t, "Không tìm được đường tới " + t.pos().toShortString());
            }
            return;
        }

        followPath();
    }

    private void followPath() {
        if (path == null) return;
        if (pathIdx >= path.size()) { path = null; stopMoving(); return; } // arrived; re-evaluate range

        BlockPos node = path.get(pathIdx);
        Vec3d p = mc.player.getPos();
        double dx = node.getX() + 0.5 - p.x, dz = node.getZ() + 0.5 - p.z;

        if (Math.hypot(dx, dz) < 0.35 && Math.abs(p.y - node.getY()) < 1.1) {
            pathIdx++;
            stuck = 0;
            return;
        }

        movementStatus = "Walking " + (pathIdx + 1) + "/" + path.size();
        boolean needsJump = node.getY() > mc.player.getBlockY();
        boolean longStretch = pathIdx < path.size() - 2;
        walk(dx, dz, needsJump, longStretch);

        if (++stuck > 80) { // not making progress: repath
            path = null;
            stuck = 0;
            stopMoving();
        }
    }

    private void walk(double dx, double dz, boolean needsJump, boolean sprintOk) {
        float targetYaw = (float) Math.toDegrees(Math.atan2(-dx, dz));
        float cur = mc.player.getYaw();
        float diff = MathHelper.wrapDegrees(targetYaw - cur);
        float maxStep = rotationSpeed.get().floatValue();
        mc.player.setYaw(cur + MathHelper.clamp(diff, -maxStep, maxStep));

        boolean aligned = Math.abs(diff) < 50;
        mc.options.forwardKey.setPressed(aligned);
        mc.options.sprintKey.setPressed(aligned && autoSprint.get() && sprintOk);

        boolean jump = autoJump.get() && mc.player.isOnGround() && (needsJump || mc.player.horizontalCollision);
        mc.options.jumpKey.setPressed(jump);
    }

    private void stopMoving() {
        if (mc.options == null) return;
        mc.options.forwardKey.setPressed(false);
        mc.options.sprintKey.setPressed(false);
        mc.options.jumpKey.setPressed(false);
    }

    private void resetNav() {
        path = null;
        pathfinder = null;
        pathIdx = 0;
        stuck = 0;
        pathAttempts = 0;
        attempts = 0;
    }

    private void markUnreachable(Target t, String reason) {
        unreachable.add(t.pos().asLong());
        current = null;
        stopMoving();
        resetNav();
        lastError = reason;
        if (stopWhenPathBlocked.get()) pause(reason);
    }

    // ------------------------------------------------------------------ safety

    private boolean safetyCheck() {
        if (stopNearVoid.get() && (mc.player.getY() < mc.world.getBottomY() + 2 || mc.player.fallDistance > 4.0f)) {
            pause("Đang rơi hoặc gần Void");
            return true;
        }
        if (stopNearLava.get() && lavaNearby()) {
            pause("Có dung nham gần nhân vật");
            return true;
        }
        return false;
    }

    private boolean lavaNearby() {
        BlockPos base = mc.player.getBlockPos();
        for (int x = -1; x <= 1; x++)
            for (int y = -1; y <= 1; y++)
                for (int z = -1; z <= 1; z++)
                    if (mc.world.getFluidState(base.add(x, y, z)).isIn(FluidTags.LAVA)) return true;
        return false;
    }

    private static String itemNames(Collection<Item> items) {
        StringJoiner j = new StringJoiner(", ");
        for (Item i : items) j.add(i.getName().getString());
        return j.toString();
    }
}

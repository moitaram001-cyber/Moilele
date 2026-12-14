package com.moilele.addon.commands;

import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.builder.RequiredArgumentBuilder;
import com.moilele.addon.build.Schematic;
import com.moilele.addon.build.SchematicLoader;
import com.moilele.addon.modules.MoileleBuilder;
import meteordevelopment.meteorclient.MeteorClient;
import meteordevelopment.meteorclient.commands.Command;
import meteordevelopment.meteorclient.systems.modules.Modules;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.command.CommandSource;
import net.minecraft.util.math.BlockPos;

import java.io.File;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.CompletableFuture;

import static com.mojang.brigadier.Command.SINGLE_SUCCESS;
import static meteordevelopment.meteorclient.MeteorClient.mc;

/**
 * .moilele load <file> | list | origin | rotate <0|90|180|270> | start | pause | resume | stop | reset | status
 * Schematic folders: <meteor-client>/moilele/schematics and <minecraft>/schematics (Litematica's folder).
 */
public class MoileleCommand extends Command {
    public MoileleCommand() {
        super("moilele", "Điều khiển MOILELE auto build.", "ml");
    }

    private static LiteralArgumentBuilder<CommandSource> lit(String name) {
        return LiteralArgumentBuilder.literal(name);
    }

    private static MoileleBuilder module() {
        return Modules.get().get(MoileleBuilder.class);
    }

    @Override
    public void build(LiteralArgumentBuilder<CommandSource> builder) {
        builder.then(lit("load").then(
            RequiredArgumentBuilder.<CommandSource, String>argument("file", StringArgumentType.greedyString())
                .executes(ctx -> { load(StringArgumentType.getString(ctx, "file")); return SINGLE_SUCCESS; })));

        builder.then(lit("list").executes(ctx -> { list(); return SINGLE_SUCCESS; }));

        builder.then(lit("origin").executes(ctx -> {
            if (!ready()) return SINGLE_SUCCESS;
            module().setOrigin(mc.player.getBlockPos());
            info("Origin = %s", mc.player.getBlockPos().toShortString());
            return SINGLE_SUCCESS;
        }));

        builder.then(lit("rotate").then(
            RequiredArgumentBuilder.<CommandSource, Integer>argument("degrees", IntegerArgumentType.integer(0, 360))
                .executes(ctx -> {
                    int deg = IntegerArgumentType.getInteger(ctx, "degrees");
                    if (deg % 90 != 0) { error("Chỉ nhận 0, 90, 180, 270."); return SINGLE_SUCCESS; }
                    module().setRotation(deg / 90);
                    info("Rotation = %s", deg % 360);
                    return SINGLE_SUCCESS;
                })));

        builder.then(lit("start").executes(ctx -> {
            if (!module().hasSchematic()) error("Chưa load schematic. Dùng .moilele load <file>");
            else if (module().start()) info("START BUILD");
            return SINGLE_SUCCESS;
        }));

        builder.then(lit("pause").executes(ctx -> { module().pause("PAUSE BUILD"); return SINGLE_SUCCESS; }));

        builder.then(lit("resume").executes(ctx -> {
            if (module().resume()) info("RESUME BUILD"); else error("Không ở trạng thái PAUSED.");
            return SINGLE_SUCCESS;
        }));

        builder.then(lit("stop").executes(ctx -> { module().stop(); info("STOP BUILD"); return SINGLE_SUCCESS; }));
        builder.then(lit("reset").executes(ctx -> { module().reset(); info("RESET BUILD"); return SINGLE_SUCCESS; }));

        builder.then(lit("status").executes(ctx -> {
            for (String line : module().statusLines()) info("%s", line);
            return SINGLE_SUCCESS;
        }));

        builder.executes(ctx -> {
            info("Lệnh: load <file>, list, origin, rotate <độ>, start, pause, resume, stop, reset, status");
            return SINGLE_SUCCESS;
        });
    }

    private boolean ready() {
        if (mc.player == null || mc.world == null) { error("Chưa vào thế giới."); return false; }
        if (!module().hasSchematic()) { error("Chưa load schematic."); return false; }
        return true;
    }

    private static List<File> folders() {
        List<File> dirs = new ArrayList<>();
        dirs.add(new File(MeteorClient.FOLDER, "moilele/schematics"));
        dirs.add(FabricLoader.getInstance().getGameDir().resolve("schematics").toFile());
        for (File d : dirs) d.mkdirs();
        return dirs;
    }

    private void list() {
        boolean any = false;
        for (File dir : folders()) {
            File[] files = dir.listFiles((d, n) -> {
                String l = n.toLowerCase(Locale.ROOT);
                return l.endsWith(".litematic") || l.endsWith(".nbt");
            });
            if (files == null) continue;
            for (File f : files) { info("%s", f.getName()); any = true; }
        }
        if (!any) info("Không có file. Đặt .litematic/.nbt vào: %s", folders().get(0).getAbsolutePath());
    }

    private File find(String name) {
        String[] suffixes = {"", ".litematic", ".nbt"};
        for (File dir : folders())
            for (String s : suffixes) {
                File f = new File(dir, name + s);
                if (f.isFile()) return f;
            }
        return null;
    }

    private void load(String name) {
        if (mc.player == null || mc.world == null) { error("Chưa vào thế giới."); return; }
        File file = find(name.trim());
        if (file == null) { error("Không thấy file '%s'. Dùng .moilele list", name); return; }

        BlockPos origin = mc.player.getBlockPos();
        Path path = file.toPath();
        info("Đang đọc %s ...", file.getName());

        CompletableFuture.supplyAsync(() -> {
            try { return SchematicLoader.load(path); }
            catch (Exception e) { throw new RuntimeException(e.getMessage() == null ? e.toString() : e.getMessage(), e); }
        }).whenComplete((schematic, err) -> mc.execute(() -> {
            if (err != null) {
                Throwable root = err.getCause() != null ? err.getCause() : err;
                error("Không đọc được schematic: %s", root.getMessage());
                return;
            }
            Schematic s = schematic;
            module().setSchematic(s, origin);
            info("Đã load %s: %s block. Origin = %s", s.name, s.entries.size(), origin.toShortString());
            info("Bật module MOILELE, chọn mode rồi gõ .moilele start (hoặc .moilele origin để đổi vị trí).");
        }));
    }
}

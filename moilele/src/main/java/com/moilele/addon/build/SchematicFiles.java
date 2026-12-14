package com.moilele.addon.build;

import meteordevelopment.meteorclient.MeteorClient;
import net.fabricmc.loader.api.FabricLoader;

import java.io.File;
import java.util.ArrayList;
import java.util.List;

/** Where schematics are searched: meteor-client/moilele/schematics and the .minecraft/schematics (Litematica) folder. */
public final class SchematicFiles {
    private SchematicFiles() {}

    public static List<File> folders() {
        List<File> dirs = new ArrayList<>();
        dirs.add(new File(MeteorClient.FOLDER, "moilele/schematics"));
        dirs.add(FabricLoader.getInstance().getGameDir().resolve("schematics").toFile());
        for (File d : dirs) d.mkdirs();
        return dirs;
    }

    /** Accepts "Ngon", "Ngon.litematic" or "Ngon.nbt". */
    public static File find(String name) {
        String[] suffixes = {"", ".litematic", ".nbt"};
        for (File dir : folders())
            for (String s : suffixes) {
                File f = new File(dir, name + s);
                if (f.isFile()) return f;
            }
        return null;
    }
}

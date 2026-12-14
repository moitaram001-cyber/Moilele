package com.moilele.addon;

import com.moilele.addon.commands.MoileleCommand;
import com.moilele.addon.modules.MoileleBuilder;
import meteordevelopment.meteorclient.addons.MeteorAddon;
import meteordevelopment.meteorclient.commands.Commands;
import meteordevelopment.meteorclient.systems.modules.Category;
import meteordevelopment.meteorclient.systems.modules.Modules;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

public class MoileleAddon extends MeteorAddon {
    public static final Logger LOG = LoggerFactory.getLogger("MOILELE");
    public static final Category CATEGORY = new Category("MOILELE");

    @Override
    public void onInitialize() {
        LOG.info("Initializing MOILELE");
        Modules.get().add(new MoileleBuilder());
        Commands.add(new MoileleCommand());
    }

    @Override
    public void onRegisterCategories() {
        Modules.registerCategory(CATEGORY);
    }

    @Override
    public String getPackage() {
        return "com.moilele.addon";
    }
}

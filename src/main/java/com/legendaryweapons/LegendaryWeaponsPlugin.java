package com.legendaryweapons;

import com.legendaryweapons.ability.BrainManager;
import com.legendaryweapons.ability.BubbleManager;
import com.legendaryweapons.ability.CalamityManager;
import com.legendaryweapons.command.LegendaryCommand;
import com.legendaryweapons.item.LegendaryItems;
import org.bukkit.command.PluginCommand;
import org.bukkit.plugin.java.JavaPlugin;

public final class LegendaryWeaponsPlugin extends JavaPlugin {

    private BubbleManager bubbleManager;
    private CalamityManager calamityManager;
    private BrainManager brainManager;

    @Override
    public void onEnable() {
        LegendaryItems items = new LegendaryItems(this);

        bubbleManager = new BubbleManager(this, items);
        calamityManager = new CalamityManager(this, items);
        brainManager = new BrainManager(this, items);

        getServer().getPluginManager().registerEvents(bubbleManager, this);
        getServer().getPluginManager().registerEvents(brainManager, this);

        bubbleManager.start();
        calamityManager.start();
        brainManager.start();

        PluginCommand command = getCommand("ll");
        if (command != null) {
            LegendaryCommand executor = new LegendaryCommand(items);
            command.setExecutor(executor);
            command.setTabCompleter(executor);
        }

        getLogger().info("LegendaryWeapons успешно загружен для Paper 1.21.11!");
    }

    @Override
    public void onDisable() {
        if (bubbleManager != null) {
            bubbleManager.shutdown();
        }
        if (calamityManager != null) {
            calamityManager.shutdown();
        }
        if (brainManager != null) {
            brainManager.shutdown();
        }
        getLogger().info("LegendaryWeapons выгружен.");
    }
}

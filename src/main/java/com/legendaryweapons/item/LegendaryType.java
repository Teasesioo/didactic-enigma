package com.legendaryweapons.item;

import org.bukkit.Material;

public enum LegendaryType {
    BUBBLE("bubble", "Тянучий пузырь", Material.HEART_OF_THE_SEA),
    CALAMITY("calamity", "Бедствие", Material.ECHO_SHARD),
    BRAIN("brain", "Мозг", Material.BRAIN_CORAL_BLOCK);

    private final String id;
    private final String displayName;
    private final Material material;

    LegendaryType(String id, String displayName, Material material) {
        this.id = id;
        this.displayName = displayName;
        this.material = material;
    }

    public String getId() {
        return id;
    }

    public String getDisplayName() {
        return displayName;
    }

    public Material getMaterial() {
        return material;
    }

    public static LegendaryType fromId(String raw) {
        if (raw == null) {
            return null;
        }
        String lower = raw.toLowerCase();
        for (LegendaryType type : values()) {
            if (type.id.equals(lower)) {
                return type;
            }
        }
        return null;
    }
}

package com.legendaryweapons.item;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextDecoration;
import org.bukkit.NamespacedKey;
import org.bukkit.inventory.ItemFlag;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.plugin.java.JavaPlugin;

import java.util.List;

public final class LegendaryItems {

    private final NamespacedKey legendaryKey;

    public LegendaryItems(JavaPlugin plugin) {
        this.legendaryKey = new NamespacedKey(plugin, "legendary_id");
    }

    public ItemStack create(LegendaryType type) {
        ItemStack item = new ItemStack(type.getMaterial());
        ItemMeta meta = item.getItemMeta();
        if (meta == null) {
            return item;
        }

        meta.getPersistentDataContainer().set(legendaryKey, PersistentDataType.STRING, type.getId());
        meta.setEnchantmentGlintOverride(true);
        meta.setMaxStackSize(1);
        meta.setUnbreakable(true);
        meta.addItemFlags(ItemFlag.HIDE_ATTRIBUTES, ItemFlag.HIDE_UNBREAKABLE);

        switch (type) {
            case BUBBLE -> {
                meta.displayName(text("Тянучий пузырь", NamedTextColor.AQUA, true));
                meta.lore(List.of(
                        text("Легендарное оружие", NamedTextColor.GOLD, false),
                        Component.empty(),
                        text("ПКМ: ", NamedTextColor.YELLOW, false)
                                .append(text("запускает медленный пузырь за игроком.", NamedTextColor.GRAY, false)),
                        text("Лопнуть можно только стрелами или трезубцом.", NamedTextColor.DARK_AQUA, false),
                        text("Касание вызывает взрыв как вагонетка с ТНТ.", NamedTextColor.RED, false),
                        text("КД: 25 сек.", NamedTextColor.DARK_GRAY, false),
                        Component.empty(),
                        text("Shift + ПКМ: ", NamedTextColor.YELLOW, false)
                                .append(text("ускоряет ваш пузырь в 2 раза.", NamedTextColor.GRAY, false)),
                        text("КД: 50 сек.", NamedTextColor.DARK_GRAY, false)
                ));
            }
            case CALAMITY -> {
                meta.displayName(text("Бедствие", NamedTextColor.DARK_RED, true));
                meta.lore(List.of(
                        text("Легендарное оружие", NamedTextColor.GOLD, false),
                        Component.empty(),
                        text("Пассивно в инвентаре:", NamedTextColor.YELLOW, false),
                        text("В радиусе 45 блоков на всех игроков,", NamedTextColor.GRAY, false),
                        text("идущих в вашу сторону, обрушиваются", NamedTextColor.GRAY, false),
                        text("случайные несчастные ситуации.", NamedTextColor.GRAY, false),
                        text("Чем ближе враг — тем выше урон (до 9 сердец).", NamedTextColor.RED, false)
                ));
            }
            case BRAIN -> {
                meta.displayName(text("Мозг", NamedTextColor.LIGHT_PURPLE, true));
                meta.lore(List.of(
                        text("Легендарное оружие", NamedTextColor.GOLD, false),
                        Component.empty(),
                        text("ПКМ: ", NamedTextColor.YELLOW, false)
                                .append(text("вы теряете весь инвентарь и", NamedTextColor.GRAY, false)),
                        text("превращаетесь в неподвижный мозг на земле.", NamedTextColor.GRAY, false),
                        text("Если кто-то нажмёт ЛКМ по мозгу —", NamedTextColor.GRAY, false),
                        text("вы вселитесь в его тело и инвентарь.", NamedTextColor.LIGHT_PURPLE, false),
                        text("Убийство в чужом теле переселяет вас в жертву", NamedTextColor.RED, false),
                        text("с полным сохранением её инвентаря.", NamedTextColor.RED, false)
                ));
            }
        }

        item.setItemMeta(meta);
        return item;
    }

    public LegendaryType getType(ItemStack item) {
        if (item == null || item.getType().isAir()) {
            return null;
        }
        ItemMeta meta = item.getItemMeta();
        if (meta == null) {
            return null;
        }
        String id = meta.getPersistentDataContainer().get(legendaryKey, PersistentDataType.STRING);
        return LegendaryType.fromId(id);
    }

    public boolean isType(ItemStack item, LegendaryType expected) {
        return getType(item) == expected;
    }

    private Component text(String content, NamedTextColor color, boolean bold) {
        Component component = Component.text(content, color).decoration(TextDecoration.ITALIC, false);
        return bold ? component.decorate(TextDecoration.BOLD) : component;
    }
}

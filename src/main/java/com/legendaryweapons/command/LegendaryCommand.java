package com.legendaryweapons.command;

import com.legendaryweapons.item.LegendaryItems;
import com.legendaryweapons.item.LegendaryType;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Bukkit;
import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabCompleter;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

public final class LegendaryCommand implements CommandExecutor, TabCompleter {

    private final LegendaryItems items;

    public LegendaryCommand(LegendaryItems items) {
        this.items = items;
    }

    @Override
    public boolean onCommand(@NotNull CommandSender sender,
                             @NotNull Command command,
                             @NotNull String label,
                             @NotNull String[] args) {
        if (!sender.hasPermission("legendaryweapons.admin")) {
            sender.sendMessage(Component.text("У вас нет прав для использования этой команды.", NamedTextColor.RED));
            return true;
        }

        if (args.length == 0 || args[0].equalsIgnoreCase("list")) {
            sender.sendMessage(Component.text("Доступные легендарные оружия (/ll <id> [игрок]):", NamedTextColor.GOLD));
            for (LegendaryType type : LegendaryType.values()) {
                sender.sendMessage(Component.text(" • ", NamedTextColor.GRAY)
                        .append(Component.text(type.getId(), NamedTextColor.YELLOW))
                        .append(Component.text(" — " + type.getDisplayName(), NamedTextColor.WHITE)));
            }
            return true;
        }

        LegendaryType type = LegendaryType.fromId(args[0]);
        if (type == null) {
            sender.sendMessage(Component.text("Неизвестная легендарка: " + args[0] + ". Используйте /ll list", NamedTextColor.RED));
            return true;
        }

        Player target;
        if (args.length >= 2) {
            target = Bukkit.getPlayerExact(args[1]);
            if (target == null) {
                sender.sendMessage(Component.text("Игрок " + args[1] + " не найден в сети.", NamedTextColor.RED));
                return true;
            }
        } else if (sender instanceof Player player) {
            target = player;
        } else {
            sender.sendMessage(Component.text("Укажите ник игрока: /ll " + type.getId() + " <игрок>", NamedTextColor.RED));
            return true;
        }

        ItemStack stack = items.create(type);
        Map<Integer, ItemStack> overflow = target.getInventory().addItem(stack);
        if (!overflow.isEmpty()) {
            overflow.values().forEach(leftover -> target.getWorld().dropItemNaturally(target.getLocation(), leftover));
        }

        target.sendMessage(Component.text("Вы получили легендарку: ", NamedTextColor.GREEN)
                .append(Component.text(type.getDisplayName(), NamedTextColor.GOLD)));
        if (!target.equals(sender)) {
            sender.sendMessage(Component.text("Выдано ", NamedTextColor.GREEN)
                    .append(Component.text(type.getDisplayName(), NamedTextColor.GOLD))
                    .append(Component.text(" игроку " + target.getName() + ".", NamedTextColor.GREEN)));
        }
        return true;
    }

    @Override
    public @Nullable List<String> onTabComplete(@NotNull CommandSender sender,
                                                @NotNull Command command,
                                                @NotNull String alias,
                                                @NotNull String[] args) {
        if (!sender.hasPermission("legendaryweapons.admin")) {
            return List.of();
        }
        List<String> suggestions = new ArrayList<>();
        if (args.length == 1) {
            String prefix = args[0].toLowerCase();
            if ("list".startsWith(prefix)) {
                suggestions.add("list");
            }
            for (LegendaryType type : LegendaryType.values()) {
                if (type.getId().startsWith(prefix)) {
                    suggestions.add(type.getId());
                }
            }
            return suggestions;
        }
        if (args.length == 2 && !args[0].equalsIgnoreCase("list")) {
            String prefix = args[1].toLowerCase();
            for (Player player : Bukkit.getOnlinePlayers()) {
                if (player.getName().toLowerCase().startsWith(prefix)) {
                    suggestions.add(player.getName());
                }
            }
            return suggestions;
        }
        return List.of();
    }
}

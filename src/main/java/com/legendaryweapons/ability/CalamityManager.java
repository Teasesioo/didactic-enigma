package com.legendaryweapons.ability;

import com.legendaryweapons.item.LegendaryItems;
import com.legendaryweapons.item.LegendaryType;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Bukkit;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.Particle;
import org.bukkit.Sound;
import org.bukkit.World;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;
import org.bukkit.scheduler.BukkitTask;
import org.bukkit.util.Vector;

import java.util.HashMap;
import java.util.Map;
import java.util.Random;
import java.util.UUID;

public final class CalamityManager {

    private static final double RADIUS = 45.0;
    private static final double RADIUS_SQ = RADIUS * RADIUS;
    private static final double MIN_DAMAGE = 2.0;  // 1 сердце
    private static final double MAX_DAMAGE = 18.0; // 9 сердец

    private final JavaPlugin plugin;
    private final LegendaryItems items;
    private final Random random = new Random();

    private final Map<UUID, Location> lastLocations = new HashMap<>();
    private final Map<UUID, Long> nextCalamityTime = new HashMap<>();
    private BukkitTask task;

    public CalamityManager(JavaPlugin plugin, LegendaryItems items) {
        this.plugin = plugin;
        this.items = items;
    }

    public void start() {
        task = Bukkit.getScheduler().runTaskTimer(plugin, this::tick, 10L, 10L);
    }

    public void shutdown() {
        if (task != null) {
            task.cancel();
            task = null;
        }
        lastLocations.clear();
        nextCalamityTime.clear();
    }

    private void tick() {
        long now = System.currentTimeMillis();

        for (Player owner : Bukkit.getOnlinePlayers()) {
            if (!hasCalamity(owner)) {
                continue;
            }
            World world = owner.getWorld();
            Location ownerLoc = owner.getLocation();

            for (Player victim : world.getPlayers()) {
                if (victim.getUniqueId().equals(owner.getUniqueId())) {
                    continue;
                }
                if (victim.isDead() || victim.getGameMode() == GameMode.CREATIVE || victim.getGameMode() == GameMode.SPECTATOR) {
                    continue;
                }

                Location victimLoc = victim.getLocation();
                double distSq = victimLoc.distanceSquared(ownerLoc);
                if (distSq > RADIUS_SQ) {
                    continue;
                }

                if (!isMovingToward(victim, ownerLoc)) {
                    continue;
                }

                long allowedAt = nextCalamityTime.getOrDefault(victim.getUniqueId(), 0L);
                if (now < allowedAt) {
                    continue;
                }

                double distance = Math.sqrt(distSq);
                double proximity = clamp(1.0 - (distance / RADIUS), 0.0, 1.0);
                double damage = MIN_DAMAGE + (MAX_DAMAGE - MIN_DAMAGE) * proximity;
                // Чем ближе к владельцу, тем чаще происходят бедствия (от ~5 сек до ~1.8 сек)
                long cooldownMs = (long) (5000L - (3200L * proximity));
                nextCalamityTime.put(victim.getUniqueId(), now + cooldownMs);

                triggerRandomAccident(victim, owner, damage, proximity);
            }
        }

        // Обновляем предыдущие позиции всех игроков для определения направления движения
        for (Player player : Bukkit.getOnlinePlayers()) {
            lastLocations.put(player.getUniqueId(), player.getLocation().clone());
        }
    }

    private boolean hasCalamity(Player player) {
        for (ItemStack item : player.getInventory().getContents()) {
            if (items.isType(item, LegendaryType.CALAMITY)) {
                return true;
            }
        }
        return items.isType(player.getInventory().getItemInOffHand(), LegendaryType.CALAMITY);
    }

    private boolean isMovingToward(Player victim, Location ownerLoc) {
        Location prev = lastLocations.get(victim.getUniqueId());
        Location current = victim.getLocation();
        if (prev == null || !prev.getWorld().equals(current.getWorld())) {
            return false;
        }

        Vector delta = current.toVector().subtract(prev.toVector());
        delta.setY(0);
        if (delta.lengthSquared() < 0.0025) { // игрок почти стоит на месте
            return false;
        }

        Vector toOwner = ownerLoc.toVector().subtract(current.toVector());
        toOwner.setY(0);
        if (toOwner.lengthSquared() < 0.0001) {
            return false;
        }

        delta.normalize();
        toOwner.normalize();
        return delta.dot(toOwner) > 0.25;
    }

    private void triggerRandomAccident(Player victim, Player owner, double damage, double proximity) {
        Location loc = victim.getLocation();
        World world = loc.getWorld();
        if (world == null) {
            return;
        }

        int roll = random.nextInt(6);
        String message;
        switch (roll) {
            case 0 -> {
                // Удар молнии
                world.strikeLightningEffect(loc);
                world.spawnParticle(Particle.SMOKE, loc.clone().add(0, 1, 0), 20, 0.4, 0.6, 0.4, 0.04);
                message = "Бедствие: удар молнии!";
            }
            case 1 -> {
                // Обрушение / удар сверху
                world.playSound(loc, Sound.BLOCK_ANVIL_LAND, 1.3f, 0.7f);
                world.spawnParticle(Particle.CAMPFIRE_COSY_SMOKE, loc.clone().add(0, 1.8, 0), 25, 0.5, 0.3, 0.5, 0.05);
                victim.addPotionEffect(new PotionEffect(PotionEffectType.SLOWNESS, 40 + (int) (proximity * 40), 1, false, true));
                message = "Бедствие: на вас обрушились обломки!";
            }
            case 2 -> {
                // Внезапный взрыв без разрушения блоков
                world.playSound(loc, Sound.ENTITY_GENERIC_EXPLODE, 1.2f, 1.0f);
                world.spawnParticle(Particle.EXPLOSION_EMITTER, loc.clone().add(0, 1, 0), 1, 0, 0, 0, 0);
                Vector knock = loc.toVector().subtract(owner.getLocation().toVector());
                knock.setY(0);
                if (knock.lengthSquared() > 0.001) {
                    knock.normalize().multiply(0.65 + proximity * 0.6).setY(0.35);
                    victim.setVelocity(knock);
                }
                message = "Бедствие: внезапный взрыв!";
            }
            case 3 -> {
                // Тяжёлое падение / потеря равновесия
                world.playSound(loc, Sound.ENTITY_PLAYER_BIG_FALL, 1.4f, 0.8f);
                world.spawnParticle(Particle.CRIT, loc.clone().add(0, 0.5, 0), 20, 0.4, 0.3, 0.4, 0.1);
                victim.setVelocity(new Vector((random.nextDouble() - 0.5) * 0.5, -0.6, (random.nextDouble() - 0.5) * 0.5));
                victim.addPotionEffect(new PotionEffect(PotionEffectType.WEAKNESS, 60, 0, false, true));
                message = "Бедствие: вы резко споткнулись!";
            }
            case 4 -> {
                // Кровотечение / разрез бедствия
                world.playSound(loc, Sound.ENTITY_WITHER_HURT, 1.1f, 0.9f);
                world.spawnParticle(Particle.DAMAGE_INDICATOR, loc.clone().add(0, 1.1, 0), 14, 0.4, 0.4, 0.4, 0.05);
                if (proximity > 0.45) {
                    victim.addPotionEffect(new PotionEffect(PotionEffectType.DARKNESS, 60, 0, false, true));
                }
                message = "Бедствие: вас полоснуло проклятие!";
            }
            default -> {
                // Спонтанное возгорание
                world.playSound(loc, Sound.ITEM_FIRECHARGE_USE, 1.3f, 0.9f);
                world.spawnParticle(Particle.FLAME, loc.clone().add(0, 1.0, 0), 24, 0.4, 0.5, 0.4, 0.06);
                victim.setFireTicks(40 + (int) (proximity * 80));
                message = "Бедствие: вспышка пламени!";
            }
        }

        victim.damage(damage, owner);
        victim.sendActionBar(Component.text(message, NamedTextColor.DARK_RED));
    }

    private double clamp(double value, double min, double max) {
        return Math.max(min, Math.min(max, value));
    }
}

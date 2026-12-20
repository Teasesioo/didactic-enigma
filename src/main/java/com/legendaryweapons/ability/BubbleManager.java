package com.legendaryweapons.ability;

import com.legendaryweapons.item.LegendaryItems;
import com.legendaryweapons.item.LegendaryType;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Bukkit;
import org.bukkit.Color;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.Particle;
import org.bukkit.Sound;
import org.bukkit.World;
import org.bukkit.entity.AbstractArrow;
import org.bukkit.entity.Display;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Interaction;
import org.bukkit.entity.ItemDisplay;
import org.bukkit.entity.Player;
import org.bukkit.entity.Projectile;
import org.bukkit.entity.Trident;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.entity.ProjectileHitEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.ItemStack;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.scheduler.BukkitTask;
import org.bukkit.util.BoundingBox;
import org.bukkit.util.Transformation;
import org.bukkit.util.Vector;
import org.joml.AxisAngle4f;
import org.joml.Vector3f;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.UUID;

public final class BubbleManager implements Listener {

    private static final long LAUNCH_COOLDOWN_MS = 25_000L;
    private static final long BOOST_COOLDOWN_MS = 50_000L;
    private static final double BASE_SPEED = 0.12;
    private static final double BOOST_MULTIPLIER = 2.0;
    private static final int MAX_LIFETIME_TICKS = 600; // 30 секунд
    private static final double TARGET_RANGE = 64.0;
    private static final float TNT_MINECART_EXPLOSION_POWER = 5.0f;

    private final JavaPlugin plugin;
    private final LegendaryItems items;

    private final Map<UUID, Long> launchCooldowns = new HashMap<>();
    private final Map<UUID, Long> boostCooldowns = new HashMap<>();
    private final List<ActiveBubble> activeBubbles = new ArrayList<>();
    private BukkitTask tickTask;

    public BubbleManager(JavaPlugin plugin, LegendaryItems items) {
        this.plugin = plugin;
        this.items = items;
    }

    public void start() {
        tickTask = Bukkit.getScheduler().runTaskTimer(plugin, this::tick, 1L, 1L);
    }

    public void shutdown() {
        if (tickTask != null) {
            tickTask.cancel();
            tickTask = null;
        }
        for (ActiveBubble bubble : activeBubbles) {
            bubble.remove();
        }
        activeBubbles.clear();
    }

    @EventHandler
    public void onInteract(PlayerInteractEvent event) {
        if (event.getHand() != EquipmentSlot.HAND) {
            return;
        }
        Action action = event.getAction();
        if (action != Action.RIGHT_CLICK_AIR && action != Action.RIGHT_CLICK_BLOCK) {
            return;
        }
        Player player = event.getPlayer();
        if (!items.isType(event.getItem(), LegendaryType.BUBBLE)) {
            return;
        }

        event.setCancelled(true);
        if (player.isSneaking()) {
            handleBoost(player);
        } else {
            handleLaunch(player);
        }
    }

    private void handleLaunch(Player player) {
        long remaining = getRemainingMs(launchCooldowns, player.getUniqueId());
        if (remaining > 0) {
            player.sendActionBar(Component.text("Пузырь перезаряжается: " + formatSeconds(remaining) + " сек.", NamedTextColor.AQUA));
            return;
        }

        Location spawnLoc = player.getEyeLocation().add(player.getLocation().getDirection().normalize().multiply(1.4));
        World world = spawnLoc.getWorld();
        if (world == null) {
            return;
        }

        Vector initialDir = player.getLocation().getDirection().normalize();
        Player target = findNearestTarget(player, spawnLoc, TARGET_RANGE);

        ItemDisplay display = world.spawn(spawnLoc, ItemDisplay.class, entity -> {
            entity.setItemStack(new ItemStack(Material.LIGHT_BLUE_STAINED_GLASS));
            entity.setBillboard(Display.Billboard.CENTER);
            entity.setTransformation(new Transformation(
                    new Vector3f(0f, 0f, 0f),
                    new AxisAngle4f(),
                    new Vector3f(1.25f, 1.25f, 1.25f),
                    new AxisAngle4f()
            ));
            entity.setGlowing(true);
            entity.setGlowColorOverride(Color.fromRGB(90, 220, 255));
            entity.setBrightness(new Display.Brightness(15, 15));
            entity.setTeleportDuration(2);
            entity.setPersistent(false);
        });

        Interaction hitbox = world.spawn(spawnLoc.clone().subtract(0, 0.7, 0), Interaction.class, entity -> {
            entity.setInteractionWidth(1.4f);
            entity.setInteractionHeight(1.4f);
            entity.setResponsive(true);
            entity.setPersistent(false);
        });

        ActiveBubble bubble = new ActiveBubble(
                player.getUniqueId(),
                target != null ? target.getUniqueId() : null,
                spawnLoc,
                initialDir,
                display,
                hitbox
        );
        activeBubbles.add(bubble);
        launchCooldowns.put(player.getUniqueId(), System.currentTimeMillis() + LAUNCH_COOLDOWN_MS);

        world.playSound(spawnLoc, Sound.BLOCK_BUBBLE_COLUMN_UPWARDS_AMBIENT, 1.2f, 1.4f);
        world.spawnParticle(Particle.BUBBLE_POP, spawnLoc, 18, 0.4, 0.4, 0.4, 0.05);
        player.sendActionBar(Component.text(
                target != null ? "Пузырь запущен за " + target.getName() + "!" : "Пузырь запущен!",
                NamedTextColor.AQUA
        ));
    }

    private void handleBoost(Player player) {
        long remaining = getRemainingMs(boostCooldowns, player.getUniqueId());
        if (remaining > 0) {
            player.sendActionBar(Component.text("Ускорение перезаряжается: " + formatSeconds(remaining) + " сек.", NamedTextColor.YELLOW));
            return;
        }

        int boosted = 0;
        for (ActiveBubble bubble : activeBubbles) {
            if (bubble.ownerId.equals(player.getUniqueId()) && !bubble.accelerated) {
                bubble.accelerated = true;
                boosted++;
                World world = bubble.position.getWorld();
                if (world != null) {
                   world.playSound(bubble.position, Sound.ENTITY_WIND_CHARGE_WIND_BURST, 1.3f, 1.5f);
                    world.spawnParticle(Particle.END_ROD, bubble.position, 22, 0.5, 0.5, 0.5, 0.08);
                }
            }
        }

        if (boosted == 0) {
            player.sendActionBar(Component.text("У вас нет активного пузыря для ускорения.", NamedTextColor.GRAY));
            return;
        }

        boostCooldowns.put(player.getUniqueId(), System.currentTimeMillis() + BOOST_COOLDOWN_MS);
        player.sendActionBar(Component.text("Пузырь ускорен в 2 раза!", NamedTextColor.GOLD));
    }

    @EventHandler
    public void onProjectileHit(ProjectileHitEvent event) {
        Entity hitEntity = event.getHitEntity();
        if (hitEntity == null) {
            return;
        }
        Projectile projectile = event.getEntity();
        if (!isPoppingProjectile(projectile)) {
            return;
        }

        Iterator<ActiveBubble> it = activeBubbles.iterator();
        while (it.hasNext()) {
            ActiveBubble bubble = it.next();
            if (bubble.hitbox.getUniqueId().equals(hitEntity.getUniqueId())) {
                popWithoutExplosion(bubble);
                if (!(projectile instanceof Trident)) {
                    projectile.remove();
                }
                it.remove();
                event.setCancelled(true);
                return;
            }
        }
    }

    @EventHandler
    public void onMeleeHit(EntityDamageByEntityEvent event) {
        Entity damaged = event.getEntity();
        ActiveBubble bubble = findByHitbox(damaged.getUniqueId());
        if (bubble == null) {
            return;
        }
        event.setCancelled(true);
        if (isPoppingProjectile(event.getDamager())) {
            popWithoutExplosion(bubble);
            if (!(event.getDamager() instanceof Trident)) {
                event.getDamager().remove();
            }
            activeBubbles.remove(bubble);
        } else {
            World world = bubble.position.getWorld();
            if (world != null) {
                world.playSound(bubble.position, Sound.BLOCK_SLIME_BLOCK_HIT, 0.8f, 1.4f);
            }
        }
    }

    private void tick() {
        Iterator<ActiveBubble> it = activeBubbles.iterator();
        while (it.hasNext()) {
            ActiveBubble bubble = it.next();
            bubble.age++;
            World world = bubble.position.getWorld();
            if (world == null || bubble.age > MAX_LIFETIME_TICKS || !bubble.display.isValid() || !bubble.hitbox.isValid()) {
                bubble.remove();
                it.remove();
                continue;
            }

            // Проверка попадания стрелой или трезубцом по радиусу хитбокса
            BoundingBox box = BoundingBox.of(bubble.position, 0.95, 0.95, 0.95);
            boolean popped = false;
            for (Entity nearby : world.getNearbyEntities(box)) {
                if (isPoppingProjectile(nearby)) {
                    popWithoutExplosion(bubble);
                    if (!(nearby instanceof Trident)) {
                        nearby.remove();
                    }
                    it.remove();
                    popped = true;
                    break;
                }
            }
            if (popped) {
                continue;
            }

            // Поиск цели
            Player owner = Bukkit.getPlayer(bubble.ownerId);
            Player target = bubble.targetId != null ? Bukkit.getPlayer(bubble.targetId) : null;
            if (!isValidTarget(target, owner, world)) {
                target = findNearestTarget(owner, bubble.position, TARGET_RANGE);
                bubble.targetId = target != null ? target.getUniqueId() : null;
            }

            if (target != null) {
                Vector desired = target.getLocation().add(0, 1.0, 0).toVector().subtract(bubble.position.toVector());
                if (desired.lengthSquared() > 0.001) {
                    desired.normalize();
                    bubble.direction.multiply(0.82).add(desired.multiply(0.18)).normalize();
                }
            }

            double speed = bubble.accelerated ? BASE_SPEED * BOOST_MULTIPLIER : BASE_SPEED;
            bubble.position.add(bubble.direction.clone().multiply(speed));

            bubble.display.teleport(bubble.position);
            bubble.hitbox.teleport(bubble.position.clone().subtract(0, 0.7, 0));

            if (bubble.age % 2 == 0) {
                world.spawnParticle(
                        bubble.accelerated ? Particle.GLOW : Particle.BUBBLE,
                        bubble.position,
                        bubble.accelerated ? 4 : 3,
                        0.45, 0.45, 0.45,
                        0.01
                );
            }

            // Проверка касания игрока (любой игрок, кроме владельца)
            Player touched = null;
            for (Entity nearby : world.getNearbyEntities(bubble.position, 1.05, 1.05, 1.05)) {
                if (nearby instanceof Player p && !p.getUniqueId().equals(bubble.ownerId)
                        && p.getGameMode() != GameMode.SPECTATOR && p.getGameMode() != GameMode.CREATIVE) {
                    touched = p;
                    break;
                }
            }
            if (touched != null) {
                explodeBubble(bubble, owner);
                it.remove();
            }
        }
    }

    private void popWithoutExplosion(ActiveBubble bubble) {
        World world = bubble.position.getWorld();
        if (world != null) {
            world.playSound(bubble.position, Sound.BLOCK_BUBBLE_COLUMN_BUBBLE_POP, 1.8f, 1.1f);
            world.playSound(bubble.position, Sound.ENTITY_PUFFER_FISH_BLOW_OUT, 1.0f, 1.4f);
            world.spawnParticle(Particle.BUBBLE_POP, bubble.position, 35, 0.6, 0.6, 0.6, 0.1);
        }
        bubble.remove();
    }

    private void explodeBubble(ActiveBubble bubble, Player owner) {
        World world = bubble.position.getWorld();
        Location loc = bubble.position.clone();
        bubble.remove();
        if (world == null) {
            return;
        }
        world.playSound(loc, Sound.BLOCK_BUBBLE_COLUMN_BUBBLE_POP, 2.0f, 0.9f);
        world.playSound(loc, Sound.ENTITY_PUFFER_FISH_BLOW_OUT, 1.5f, 1.1f);
        world.spawnParticle(Particle.BUBBLE_POP, loc, 45, 0.8, 0.8, 0.8, 0.12);
        world.createExplosion(loc, TNT_MINECART_EXPLOSION_POWER, false, true, owner);
    }

    private boolean isPoppingProjectile(Entity entity) {
        return entity instanceof AbstractArrow || entity instanceof Trident;
    }

    private ActiveBubble findByHitbox(UUID hitboxId) {
        for (ActiveBubble bubble : activeBubbles) {
            if (bubble.hitbox.getUniqueId().equals(hitboxId)) {
                return bubble;
            }
        }
        return null;
    }

    private boolean isValidTarget(Player target, Player owner, World world) {
        if (target == null || !target.isOnline() || target.isDead()) {
            return false;
        }
        if (owner != null && target.getUniqueId().equals(owner.getUniqueId())) {
            return false;
        }
        if (!target.getWorld().equals(world)) {
            return false;
        }
        return target.getGameMode() == GameMode.SURVIVAL || target.getGameMode() == GameMode.ADVENTURE;
    }

    private Player findNearestTarget(Player owner, Location origin, double range) {
        World world = origin.getWorld();
        if (world == null) {
            return null;
        }
        Player nearest = null;
        double bestDistSq = range * range;
        for (Player candidate : world.getPlayers()) {
            if (!isValidTarget(candidate, owner, world)) {
                continue;
            }
            double distSq = candidate.getLocation().distanceSquared(origin);
            if (distSq < bestDistSq) {
                bestDistSq = distSq;
                nearest = candidate;
            }
        }
        return nearest;
    }

    private long getRemainingMs(Map<UUID, Long> map, UUID playerId) {
        Long end = map.get(playerId);
        if (end == null) {
            return 0L;
        }
        long diff = end - System.currentTimeMillis();
        if (diff <= 0) {
            map.remove(playerId);
            return 0L;
        }
        return diff;
    }

    private String formatSeconds(long ms) {
        return String.format("%.1f", ms / 1000.0);
    }

    private static final class ActiveBubble {
        final UUID ownerId;
        UUID targetId;
        final Location position;
        final Vector direction;
        final ItemDisplay display;
        final Interaction hitbox;
        boolean accelerated = false;
        int age = 0;

        ActiveBubble(UUID ownerId, UUID targetId, Location position, Vector direction, ItemDisplay display, Interaction hitbox) {
            this.ownerId = ownerId;
            this.targetId = targetId;
            this.position = position.clone();
            this.direction = direction.clone();
            this.display = display;
            this.hitbox = hitbox;
        }

        void remove() {
            if (display.isValid()) {
                display.remove();
            }
            if (hitbox.isValid()) {
                hitbox.remove();
            }
        }
    }
}

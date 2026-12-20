package com.legendaryweapons.ability;

import com.destroystokyo.paper.event.player.PlayerStopSpectatingEntityEvent;
import com.legendaryweapons.item.LegendaryItems;
import com.legendaryweapons.item.LegendaryType;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Bukkit;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.Particle;
import org.bukkit.Sound;
import org.bukkit.World;
import org.bukkit.attribute.Attribute;
import org.bukkit.attribute.AttributeInstance;
import org.bukkit.entity.Display;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Interaction;
import org.bukkit.entity.ItemDisplay;
import org.bukkit.entity.Player;
import org.bukkit.entity.TextDisplay;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.event.block.BlockPlaceEvent;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.entity.PlayerDeathEvent;
import org.bukkit.event.player.PlayerDropItemEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.player.PlayerMoveEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.event.player.PlayerRespawnEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.ItemStack;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.potion.PotionEffect;
import org.bukkit.scheduler.BukkitTask;
import org.bukkit.util.Transformation;
import org.joml.AxisAngle4f;
import org.joml.Vector3f;

import java.util.Collection;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

public final class BrainManager implements Listener {

    private final JavaPlugin plugin;
    private final LegendaryItems items;

    // Владельцы, которые сейчас лежат на земле в форме мозга
    private final Map<UUID, BrainForm> brainForms = new HashMap<>();
    // Активные вселения: ownerId -> PossessionState
    private final Map<UUID, PossessionState> possessionsByOwner = new HashMap<>();
    // Быстрый поиск по жертве: victimId -> ownerId
    private final Map<UUID, UUID> ownerByVictim = new HashMap<>();
    // Ожидающие перехода в spectator после смерти (при переселении)
    private final Map<UUID, UUID> pendingSpectateVictimToOwner = new HashMap<>();

    private BukkitTask task;

    public BrainManager(JavaPlugin plugin, LegendaryItems items) {
        this.plugin = plugin;
        this.items = items;
    }

    public void start() {
        task = Bukkit.getScheduler().runTaskTimer(plugin, this::tick, 5L, 5L);
    }

    public void shutdown() {
        if (task != null) {
            task.cancel();
            task = null;
        }
        for (BrainForm form : brainForms.values()) {
            form.cleanup();
            Player owner = Bukkit.getPlayer(form.ownerId);
            if (owner != null && owner.isOnline()) {
                revealPlayer(owner);
                owner.setInvulnerable(false);
            }
        }
        brainForms.clear();

        for (PossessionState state : new HashMap<>(possessionsByOwner).values()) {
            releaseVictim(state, true);
        }
        possessionsByOwner.clear();
        ownerByVictim.clear();
        pendingSpectateVictimToOwner.clear();
    }

    @EventHandler
    public void onInteract(PlayerInteractEvent event) {
        if (event.getHand() != EquipmentSlot.HAND) {
            return;
        }
        Player player = event.getPlayer();

        // В форме мозга нельзя ничего использовать
        if (brainForms.containsKey(player.getUniqueId()) || ownerByVictim.containsKey(player.getUniqueId())) {
            event.setCancelled(true);
            return;
        }

        Action action = event.getAction();
        if (action != Action.RIGHT_CLICK_AIR && action != Action.RIGHT_CLICK_BLOCK) {
            return;
        }
        if (!items.isType(event.getItem(), LegendaryType.BRAIN)) {
            return;
        }

        event.setCancelled(true);
        enterBrainForm(player);
    }

    private void enterBrainForm(Player owner) {
        UUID ownerId = owner.getUniqueId();
        if (brainForms.containsKey(ownerId) || possessionsByOwner.containsKey(ownerId)) {
            return;
        }

        // Владелец полностью теряет весь свой инвентарь при использовании
        owner.getInventory().clear();
        owner.getInventory().setArmorContents(new ItemStack[4]);
        owner.getInventory().setItemInOffHand(null);
        owner.updateInventory();

        Location groundLoc = owner.getLocation().clone();
        World world = groundLoc.getWorld();
        if (world == null) {
            return;
        }

        ItemDisplay display = world.spawn(groundLoc.clone().add(0, 0.25, 0), ItemDisplay.class, entity -> {
            entity.setItemStack(new ItemStack(Material.BRAIN_CORAL_BLOCK));
            entity.setBillboard(Display.Billboard.FIXED);
            entity.setTransformation(new Transformation(
                    new Vector3f(0f, 0f, 0f),
                    new AxisAngle4f(),
                    new Vector3f(0.6f, 0.45f, 0.6f),
                    new AxisAngle4f()
            ));
            entity.setPersistent(false);
        });

        TextDisplay label = world.spawn(groundLoc.clone().add(0, 0.85, 0), TextDisplay.class, entity -> {
            entity.text(Component.text("Мозг", NamedTextColor.LIGHT_PURPLE));
            entity.setBillboard(Display.Billboard.CENTER);
            entity.setPersistent(false);
        });

        Interaction hitbox = world.spawn(groundLoc, Interaction.class, entity -> {
            entity.setInteractionWidth(0.95f);
            entity.setInteractionHeight(0.75f);
            entity.setResponsive(true);
            entity.setPersistent(false);
        });

        hidePlayer(owner);
        owner.setInvulnerable(true);
        owner.setFoodLevel(20);
        owner.setSaturation(20f);
        owner.setVelocity(new org.bukkit.util.Vector(0, 0, 0));

        brainForms.put(ownerId, new BrainForm(ownerId, groundLoc, display, label, hitbox));

        world.playSound(groundLoc, Sound.ENTITY_ENDER_EYE_DEATH, 1.2f, 0.6f);
        world.spawnParticle(Particle.WITCH, groundLoc.clone().add(0, 0.35, 0), 25, 0.35, 0.25, 0.35, 0.05);
        owner.sendActionBar(Component.text("Вы стали мозгом! Ждите, пока вас подберут на ЛКМ...", NamedTextColor.LIGHT_PURPLE));
    }

    @EventHandler(priority = EventPriority.HIGH)
    public void onLeftClickBrain(EntityDamageByEntityEvent event) {
        if (!(event.getDamager() instanceof Player clicker)) {
            return;
        }
        Entity entity = event.getEntity();
        BrainForm form = findBrainByHitbox(entity.getUniqueId());
        if (form == null) {
            return;
        }
        event.setCancelled(true);

        Player owner = Bukkit.getPlayer(form.ownerId);
        if (owner == null || !owner.isOnline()) {
            form.cleanup();
            brainForms.remove(form.ownerId);
            return;
        }
        if (clicker.getUniqueId().equals(form.ownerId)) {
            return;
        }
        if (ownerByVictim.containsKey(clicker.getUniqueId()) || possessionsByOwner.containsKey(clicker.getUniqueId())) {
            return;
        }

        // Забираем мозг и мгновенно передаём контроль владельцу
        form.cleanup();
        brainForms.remove(form.ownerId);
        possessPlayer(owner, clicker, false);
    }

    private void possessPlayer(Player owner, Player victim, boolean victimJustDied) {
        // Сохраняем состояние жертвы
        PlayerSnapshot snapshot = captureSnapshot(victim);
        Location targetLoc = victim.getLocation().clone();

        // Сбрасываем старые эффекты владельца и переносим тело жертвы
        owner.setInvulnerable(false);
        revealPlayer(owner);
        clearEffects(owner);

        owner.setGameMode(snapshot.gameMode == GameMode.SPECTATOR ? GameMode.SURVIVAL : snapshot.gameMode);
        owner.teleport(targetLoc);
        applySnapshotToOwner(owner, snapshot);

        // Очищаем инвентарь жертвы (им теперь пользуется владелец) и переводим в режим наблюдателя за собой
        victim.getInventory().clear();
        victim.getInventory().setArmorContents(new ItemStack[4]);
        victim.getInventory().setItemInOffHand(null);
        victim.updateInventory();
        clearEffects(victim);

        PossessionState state = new PossessionState(owner.getUniqueId(), victim.getUniqueId(), snapshot.gameMode);
        possessionsByOwner.put(owner.getUniqueId(), state);
        ownerByVictim.put(victim.getUniqueId(), owner.getUniqueId());

        if (victimJustDied) {
            pendingSpectateVictimToOwner.put(victim.getUniqueId(), owner.getUniqueId());
            Bukkit.getScheduler().runTaskLater(plugin, () -> {
                if (victim.isOnline() && victim.isDead()) {
                    victim.spigot().respawn();
                }
            }, 1L);
        } else {
            lockVictimCamera(victim, owner);
        }

        owner.getWorld().playSound(targetLoc, Sound.ENTITY_WARDEN_HEARTBEAT, 1.4f, 0.9f);
        owner.getWorld().spawnParticle(Particle.WITCH, targetLoc.clone().add(0, 1.0, 0), 30, 0.5, 0.8, 0.5, 0.08);
        owner.sendActionBar(Component.text("Вы вселились в тело " + victim.getName() + "!", NamedTextColor.LIGHT_PURPLE));
        victim.sendActionBar(Component.text("Ваш разум захвачен! Вы можете лишь наблюдать...", NamedTextColor.DARK_PURPLE));
    }

    @EventHandler(priority = EventPriority.HIGHEST)
    public void onPlayerDeath(PlayerDeathEvent event) {
        Player dead = event.getEntity();
        UUID deadId = dead.getUniqueId();

        // Случай 1: Владелец в чужом теле убивает другого игрока -> моментальное переселение
        Player killer = dead.getKiller();
        if (killer != null && possessionsByOwner.containsKey(killer.getUniqueId())
                && !killer.getUniqueId().equals(deadId)
                && !ownerByVictim.containsKey(deadId)) {

            PossessionState oldState = possessionsByOwner.get(killer.getUniqueId());
            PlayerSnapshot deadSnapshot = captureSnapshot(dead);
            Location deathLoc = dead.getLocation().clone();

            // Полностью сохраняем инвентарь убитого игрока (ничего не выпадает)
            event.setKeepInventory(true);
            event.getDrops().clear();
            event.setKeepLevel(true);
            event.setDroppedExp(0);

            // Освобождаем предыдущую жертву и отдаём ей текущее состояние старого тела (без дюпа)
            releaseVictim(oldState, true);

            // Переселяем владельца в тело убитого на следующем тике
            Bukkit.getScheduler().runTask(plugin, () -> {
                if (!killer.isOnline()) {
                    return;
                }
                killer.setInvulnerable(false);
                revealPlayer(killer);
                clearEffects(killer);
                killer.setGameMode(deadSnapshot.gameMode == GameMode.SPECTATOR ? GameMode.SURVIVAL : deadSnapshot.gameMode);
                killer.teleport(deathLoc);
                applySnapshotToOwner(killer, deadSnapshot);

                if (dead.isOnline()) {
                    dead.getInventory().clear();
                    dead.getInventory().setArmorContents(new ItemStack[4]);
                    dead.getInventory().setItemInOffHand(null);
                    dead.updateInventory();
                }

                PossessionState newState = new PossessionState(killer.getUniqueId(), deadId, deadSnapshot.gameMode);
                possessionsByOwner.put(killer.getUniqueId(), newState);
                ownerByVictim.put(deadId, killer.getUniqueId());
                pendingSpectateVictimToOwner.put(deadId, killer.getUniqueId());

                if (dead.isOnline() && dead.isDead()) {
                    dead.spigot().respawn();
                } else if (dead.isOnline()) {
                    lockVictimCamera(dead, killer);
                }

                killer.getWorld().playSound(deathLoc, Sound.ENTITY_WARDEN_HEARTBEAT, 1.5f, 1.1f);
                killer.sendActionBar(Component.text("Вы переселились в тело " + dead.getName() + "!", NamedTextColor.LIGHT_PURPLE));
                dead.sendActionBar(Component.text("Ваш разум захвачен после смерти! Вы лишь наблюдаете...", NamedTextColor.DARK_PURPLE));
            });
            return;
        }

        // Случай 2: Сам владелец умер, пока управлял чужим телом -> освобождаем жертву
        PossessionState owned = possessionsByOwner.get(deadId);
        if (owned != null) {
            releaseVictim(owned, false);
        }
    }

    @EventHandler
    public void onRespawn(PlayerRespawnEvent event) {
        Player player = event.getPlayer();
        UUID ownerId = pendingSpectateVictimToOwner.remove(player.getUniqueId());
        if (ownerId == null) {
            return;
        }
        Player owner = Bukkit.getPlayer(ownerId);
        if (owner == null || !owner.isOnline()) {
            ownerByVictim.remove(player.getUniqueId());
            return;
        }
        event.setRespawnLocation(owner.getLocation());
        Bukkit.getScheduler().runTaskLater(plugin, () -> {
            if (player.isOnline() && owner.isOnline() && ownerByVictim.containsKey(player.getUniqueId())) {
                lockVictimCamera(player, owner);
            }
        }, 2L);
    }

    @EventHandler
    public void onMove(PlayerMoveEvent event) {
        Player player = event.getPlayer();
        BrainForm form = brainForms.get(player.getUniqueId());
        if (form != null) {
            Location from = form.location;
            Location to = event.getTo();
            if (to != null && (from.getX() != to.getX() || from.getY() != to.getY() || from.getZ() != to.getZ())) {
                Location locked = from.clone();
                locked.setYaw(to.getYaw());
                locked.setPitch(to.getPitch());
                event.setTo(locked);
            }
        }
    }

    @EventHandler
    public void onStopSpectating(PlayerStopSpectatingEntityEvent event) {
        UUID victimId = event.getPlayer().getUniqueId();
        UUID ownerId = ownerByVictim.get(victimId);
        if (ownerId == null) {
            return;
        }
        Player owner = Bukkit.getPlayer(ownerId);
        if (owner != null && owner.isOnline()) {
            event.setCancelled(true);
            Bukkit.getScheduler().runTask(plugin, () -> lockVictimCamera(event.getPlayer(), owner));
        }
    }

    @EventHandler
    public void onBlockBreak(BlockBreakEvent event) {
        if (brainForms.containsKey(event.getPlayer().getUniqueId()) || ownerByVictim.containsKey(event.getPlayer().getUniqueId())) {
            event.setCancelled(true);
        }
    }

    @EventHandler
    public void onBlockPlace(BlockPlaceEvent event) {
        if (brainForms.containsKey(event.getPlayer().getUniqueId()) || ownerByVictim.containsKey(event.getPlayer().getUniqueId())) {
            event.setCancelled(true);
        }
    }

    @EventHandler
    public void onDropItem(PlayerDropItemEvent event) {
        if (brainForms.containsKey(event.getPlayer().getUniqueId()) || ownerByVictim.containsKey(event.getPlayer().getUniqueId())) {
            event.setCancelled(true);
        }
    }

    @EventHandler
    public void onBrainDamage(EntityDamageEvent event) {
        if (event.getEntity() instanceof Player player && brainForms.containsKey(player.getUniqueId())) {
            event.setCancelled(true);
        }
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent event) {
        UUID playerId = event.getPlayer().getUniqueId();

        BrainForm form = brainForms.remove(playerId);
        if (form != null) {
            form.cleanup();
            revealPlayer(event.getPlayer());
            event.getPlayer().setInvulnerable(false);
        }

        PossessionState owned = possessionsByOwner.get(playerId);
        if (owned != null) {
            releaseVictim(owned, true);
        }

        UUID ownerId = ownerByVictim.remove(playerId);
        if (ownerId != null) {
            possessionsByOwner.remove(ownerId);
            pendingSpectateVictimToOwner.remove(playerId);
            Player owner = Bukkit.getPlayer(ownerId);
            if (owner != null && owner.isOnline()) {
                owner.sendActionBar(Component.text("Игрок, чьим телом вы управляли, вышел с сервера.", NamedTextColor.GRAY));
            }
        }
    }

    private void tick() {
        // Частицы вокруг лежащего мозга
        for (BrainForm form : brainForms.values()) {
            World world = form.location.getWorld();
            if (world != null) {
                world.spawnParticle(Particle.WITCH, form.location.clone().add(0, 0.35, 0), 2, 0.2, 0.15, 0.2, 0.01);
            }
        }

        // Держим камеру жертвы на владельце
        for (PossessionState state : possessionsByOwner.values()) {
            Player owner = Bukkit.getPlayer(state.ownerId);
            Player victim = Bukkit.getPlayer(state.victimId);
            if (owner == null || !owner.isOnline() || victim == null || !victim.isOnline()) {
                continue;
            }
            if (victim.isDead() || pendingSpectateVictimToOwner.containsKey(state.victimId)) {
                continue;
            }
            if (victim.getGameMode() != GameMode.SPECTATOR) {
                victim.setGameMode(GameMode.SPECTATOR);
            }
            if (victim.getSpectatorTarget() == null || !victim.getSpectatorTarget().getUniqueId().equals(owner.getUniqueId())) {
                victim.setSpectatorTarget(owner);
            }
        }
    }

    private void lockVictimCamera(Player victim, Player owner) {
        if (!victim.isOnline() || !owner.isOnline()) {
            return;
        }
        victim.setGameMode(GameMode.SPECTATOR);
        victim.teleport(owner.getLocation());
        victim.setSpectatorTarget(owner);
    }

    private void releaseVictim(PossessionState state, boolean transferBodyInventoryBack) {
        possessionsByOwner.remove(state.ownerId);
        ownerByVictim.remove(state.victimId);
        pendingSpectateVictimToOwner.remove(state.victimId);

        Player owner = Bukkit.getPlayer(state.ownerId);
        Player victim = Bukkit.getPlayer(state.victimId);
        if (victim == null || !victim.isOnline()) {
            return;
        }

        victim.setSpectatorTarget(null);
        victim.setGameMode(state.victimOriginalGameMode == GameMode.SPECTATOR ? GameMode.SURVIVAL : state.victimOriginalGameMode);
        if (owner != null && owner.isOnline()) {
            victim.teleport(owner.getLocation());
            if (transferBodyInventoryBack) {
                PlayerSnapshot body = captureSnapshot(owner);
                applySnapshotToOwner(victim, body);
                owner.getInventory().clear();
                owner.getInventory().setArmorContents(new ItemStack[4]);
                owner.getInventory().setItemInOffHand(null);
                owner.updateInventory();
            }
        }
        victim.sendActionBar(Component.text("Вы вновь обрели контроль над своим телом!", NamedTextColor.GREEN));
    }

    private PlayerSnapshot captureSnapshot(Player player) {
        ItemStack[] contents = cloneArray(player.getInventory().getStorageContents());
        ItemStack[] armor = cloneArray(player.getInventory().getArmorContents());
        ItemStack offhand = player.getInventory().getItemInOffHand().clone();
        AttributeInstance maxHpAttr = player.getAttribute(Attribute.MAX_HEALTH);
        double maxHp = maxHpAttr != null ? maxHpAttr.getValue() : 20.0;
        double health = Math.max(1.0, Math.min(player.getHealth(), maxHp));
        return new PlayerSnapshot(
                player.getGameMode(),
                contents,
                armor,
                offhand,
                health,
                maxHp,
                player.getFoodLevel(),
                player.getSaturation(),
                player.getLevel(),
                player.getExp(),
                player.getActivePotionEffects()
        );
    }

    private void applySnapshotToOwner(Player target, PlayerSnapshot snapshot) {
        AttributeInstance maxHpAttr = target.getAttribute(Attribute.MAX_HEALTH);
        double targetMaxHp = maxHpAttr != null ? maxHpAttr.getValue() : 20.0;
        target.getInventory().setStorageContents(cloneArray(snapshot.contents));
        target.getInventory().setArmorContents(cloneArray(snapshot.armor));
        target.getInventory().setItemInOffHand(snapshot.offhand.clone());
        target.updateInventory();
        target.setHealth(Math.max(1.0, Math.min(snapshot.health, targetMaxHp)));
        target.setFoodLevel(snapshot.foodLevel);
        target.setSaturation(snapshot.saturation);
        target.setLevel(snapshot.level);
        target.setExp(snapshot.exp);
        for (PotionEffect effect : snapshot.effects) {
            target.addPotionEffect(effect);
        }
    }

    private ItemStack[] cloneArray(ItemStack[] source) {
        ItemStack[] copy = new ItemStack[source.length];
        for (int i = 0; i < source.length; i++) {
            copy[i] = source[i] == null ? null : source[i].clone();
        }
        return copy;
    }

    private void clearEffects(Player player) {
        for (PotionEffect effect : player.getActivePotionEffects()) {
            player.removePotionEffect(effect.getType());
        }
    }

    private void hidePlayer(Player target) {
        for (Player other : Bukkit.getOnlinePlayers()) {
            if (!other.getUniqueId().equals(target.getUniqueId())) {
                other.hidePlayer(plugin, target);
            }
        }
    }

    private void revealPlayer(Player target) {
        for (Player other : Bukkit.getOnlinePlayers()) {
            if (!other.getUniqueId().equals(target.getUniqueId())) {
                other.showPlayer(plugin, target);
            }
        }
    }

    private BrainForm findBrainByHitbox(UUID entityId) {
        for (BrainForm form : brainForms.values()) {
            if (form.hitbox.getUniqueId().equals(entityId)) {
                return form;
            }
        }
        return null;
    }

    private static final class BrainForm {
        final UUID ownerId;
        final Location location;
        final ItemDisplay display;
        final TextDisplay label;
        final Interaction hitbox;

        BrainForm(UUID ownerId, Location location, ItemDisplay display, TextDisplay label, Interaction hitbox) {
            this.ownerId = ownerId;
            this.location = location;
            this.display = display;
            this.label = label;
            this.hitbox = hitbox;
        }

        void cleanup() {
            if (display.isValid()) {
                display.remove();
            }
            if (label.isValid()) {
                label.remove();
            }
            if (hitbox.isValid()) {
                hitbox.remove();
            }
        }
    }

    private static final class PossessionState {
        final UUID ownerId;
        final UUID victimId;
        final GameMode victimOriginalGameMode;

        PossessionState(UUID ownerId, UUID victimId, GameMode victimOriginalGameMode) {
            this.ownerId = ownerId;
            this.victimId = victimId;
            this.victimOriginalGameMode = victimOriginalGameMode;
        }
    }

    private record PlayerSnapshot(
            GameMode gameMode,
            ItemStack[] contents,
            ItemStack[] armor,
            ItemStack offhand,
            double health,
            double maxHealth,
            int foodLevel,
            float saturation,
            int level,
            float exp,
            Collection<PotionEffect> effects
    ) {}
}

package gemsmp;

import io.papermc.paper.entity.TeleportFlag;
import net.kyori.adventure.bossbar.BossBar;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.title.Title;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.*;
import org.bukkit.attribute.Attribute;
import org.bukkit.block.Block;
import org.bukkit.block.data.BlockData;
import org.bukkit.entity.*;
import org.bukkit.event.*;
import org.bukkit.event.block.*;
import org.bukkit.event.entity.*;
import org.bukkit.event.player.*;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;
import org.bukkit.util.Vector;

import java.util.*;
import java.util.function.IntPredicate;

public class Abilities implements Listener {
    private final GemSMP plugin;
    final Set<UUID> noCharge = new HashSet<>();
    private final Map<String, Long> cooldowns = new HashMap<>();
    private final Map<UUID, Long> noFall = new HashMap<>();
    private final Set<UUID> flying = new HashSet<>();
    private final Set<UUID> busy = new HashSet<>();
    private final Map<Entity, UUID> summons = new HashMap<>();
    private final Map<Block, BlockData> temp = new HashMap<>();

    Abilities(GemSMP plugin) { this.plugin = plugin; }

    // ---- helpers ----
    private boolean ready(Player p, String key, int seconds) {
        long now = System.currentTimeMillis();
        long until = cooldowns.getOrDefault(p.getUniqueId() + key, 0L);
        if (now < until) {
            p.playSound(p, Sound.BLOCK_NOTE_BLOCK_BASS, 1, 0.6f);
            return false;
        }
        cooldowns.put(p.getUniqueId() + key, now + seconds * 1000L);
        return true;
    }
    private String timer(Player p, String key) {
        long left = cooldowns.getOrDefault(p.getUniqueId() + key, 0L) - System.currentTimeMillis();
        return key + (left > 0 ? " " + (left / 1000 + 1) + "s" : " ✔");
    }
    String status(Player p, Gem g) {
        String[] k = switch (g) {
            case EARTH -> new String[]{"Earthquake", "Rock wall"};
            case WATER -> new String[]{"Water flight", "Sea blast"};
            case AIR -> new String[]{"Air bind", "Flight"};
            case FIRE -> new String[]{"Fireball", "Flame ring"};
        };
        return timer(p, k[0]) + " | " + timer(p, k[1]);
    }
    /** Runs step every tick; stops when it returns false or time is up, then runs end. */
    private void repeat(int ticks, IntPredicate step, Runnable end) {
        int[] t = {0};
        Bukkit.getScheduler().runTaskTimer(plugin, task -> {
            if (t[0] >= ticks || !step.test(t[0]++)) {
                task.cancel();
                end.run();
            }
        }, 0, 1);
    }
    private List<LivingEntity> enemies(Player p, Location at, double r) {
        List<LivingEntity> out = new ArrayList<>();
        for (LivingEntity e : at.getNearbyLivingEntities(r)) {
            if (e == p || e instanceof ArmorStand || p.getUniqueId().equals(summons.get(e))) continue;
            if (e instanceof Player o && (o.getGameMode() == GameMode.CREATIVE || o.getGameMode() == GameMode.SPECTATOR)) continue;
            out.add(e);
        }
        return out;
    }
    private void hurt(Player src, LivingEntity v, double amount, boolean ult) {
        if (ult) noCharge.add(src.getUniqueId());
        v.damage(amount, src);
        noCharge.remove(src.getUniqueId());
    }
    private void temp(Block b, Material m, int ticks) {
        if (!b.getType().isAir()) return;
        temp.put(b, b.getBlockData());
        b.setType(m, false);
        Bukkit.getScheduler().runTaskLater(plugin, () -> restore(b), ticks);
    }
    private void restore(Block b) {
        BlockData old = temp.remove(b);
        if (old != null) b.setBlockData(old, false);
    }
    private ItemDisplay display(Location at, String model, float scale) {
        return at.getWorld().spawn(at, ItemDisplay.class, d -> {
            d.setItemStack(GemSMP.model(model));
            d.setPersistent(false);
            d.setTeleportDuration(2);
            var t = d.getTransformation();
            t.getScale().set(scale);
            d.setTransformation(t);
        });
    }
    private void safeFall(Player p, int seconds) {
        noFall.put(p.getUniqueId(), System.currentTimeMillis() + seconds * 1000L);
    }
    private void stopFlight(Player p) {
        if (!flying.remove(p.getUniqueId())) return;
        if (p.getGameMode() == GameMode.SURVIVAL || p.getGameMode() == GameMode.ADVENTURE) {
            p.setFlying(false);
            p.setAllowFlight(false);
        }
        safeFall(p, 10);
    }

    // ---- normal abilities ----
    void use(Player p, Gem g) {
        boolean sneak = p.isSneaking();
        World w = p.getWorld();
        Location at = p.getLocation();
        switch (g) {
            case EARTH -> {
                if (!sneak && ready(p, "Earthquake", 15)) {
                    w.playSound(at, Sound.ENTITY_WARDEN_SONIC_BOOM, 1, 0.5f);
                    repeat(30, t -> {
                        double r = 1 + t / 4.0;
                        for (int i = 0; i < 24; i++) {
                            double a = i * Math.PI / 12;
                            w.spawnParticle(Particle.BLOCK, at.clone().add(Math.cos(a) * r, 0.2, Math.sin(a) * r), 4, Material.DIRT.createBlockData());
                        }
                        if (t % 10 == 0) enemies(p, at, 8).forEach(v -> {
                            hurt(p, v, 3, false);
                            v.setVelocity(new Vector(0, 0.5, 0));
                        });
                        return true;
                    }, () -> {});
                } else if (sneak && ready(p, "Rock wall", 12)) {
                    Vector f = at.getDirection().setY(0).normalize();
                    Vector side = new Vector(-f.getZ(), 0, f.getX());
                    for (int x = -2; x <= 2; x++)
                        for (int y = 0; y < 3; y++)
                            temp(at.clone().add(f.clone().multiply(3)).add(side.clone().multiply(x)).add(0, y, 0).getBlock(), Material.MOSSY_COBBLESTONE, 120);
                }
            }
            case WATER -> {
                if (!sneak && ready(p, "Water flight", 20)) {
                    w.playSound(at, Sound.ITEM_TRIDENT_RIPTIDE_3, 1, 1);
                    safeFall(p, 14);
                    repeat(80, t -> {
                        if (!p.isOnline() || p.isDead()) return false;
                        p.setVelocity(p.getLocation().getDirection().multiply(0.8));
                        p.getWorld().spawnParticle(Particle.SPLASH, p.getLocation(), 30, 0.3, 0.1, 0.3);
                        return true;
                    }, () -> {});
                } else if (sneak && ready(p, "Sea blast", 10)) {
                    Vector f = p.getEyeLocation().getDirection();
                    for (int i = 1; i <= 10; i++)
                        w.spawnParticle(Particle.SPLASH, p.getEyeLocation().add(f.clone().multiply(i)), 40, 0.5, 0.5, 0.5);
                    for (LivingEntity v : enemies(p, at, 10))
                        if (v.getLocation().toVector().subtract(at.toVector()).normalize().dot(f) > 0.7) {
                            hurt(p, v, 6, false);
                            v.setVelocity(f.clone().multiply(1.5).setY(0.5));
                        }
                }
            }
            case AIR -> {
                if (!sneak) {
                    var hit = w.rayTrace(p.getEyeLocation(), p.getEyeLocation().getDirection(), 20,
                        FluidCollisionMode.NEVER, true, 0.5, e -> e != p && e instanceof LivingEntity && !summons.containsKey(e));
                    if (hit == null || !(hit.getHitEntity() instanceof LivingEntity v)) {
                        p.sendActionBar(Component.text("No target", NamedTextColor.RED));
                        return;
                    }
                    if (!ready(p, "Air bind", 18)) return;
                    v.addPotionEffect(new PotionEffect(PotionEffectType.SLOWNESS, 60, 6));
                    hurt(p, v, 4, false);
                    repeat(60, t -> {
                        if (!v.isValid()) return false;
                        v.setVelocity(new Vector(0, 0, 0));
                        w.spawnParticle(Particle.CLOUD, v.getLocation().add(Math.cos(t / 2.0), 1, Math.sin(t / 2.0)), 2, 0, 0, 0, 0);
                        return true;
                    }, () -> {});
                } else if (!p.getAllowFlight() && ready(p, "Flight", 30)) {
                    flying.add(p.getUniqueId());
                    p.setAllowFlight(true);
                    p.setFlying(true);
                    repeat(160, t -> flying.contains(p.getUniqueId()) && p.isOnline(), () -> stopFlight(p));
                }
            }
            case FIRE -> {
                if (!sneak && ready(p, "Fireball", 5)) {
                    SmallFireball ball = p.launchProjectile(SmallFireball.class, at.getDirection().multiply(1.5));
                    ball.setDisplayItem(GemSMP.model("fireorb"));
                    ball.setIsIncendiary(false);
                    w.playSound(at, Sound.ENTITY_BLAZE_SHOOT, 1, 1);
                } else if (sneak && ready(p, "Flame ring", 15)) {
                    for (int i = 0; i < 60; i++) {
                        double a = i * Math.PI / 30;
                        w.spawnParticle(Particle.FLAME, at.clone().add(0, 0.5, 0), 0, Math.cos(a), 0, Math.sin(a), 0.4);
                    }
                    enemies(p, at, 5).forEach(v -> {
                        hurt(p, v, 5, false);
                        v.setFireTicks(80);
                    });
                }
            }
        }
    }

    // ---- ultimates ----
    boolean ultimate(Player p, Gem g) {
        if (busy.contains(p.getUniqueId()) || p.isInsideVehicle()) return false;
        busy.add(p.getUniqueId());
        String name = switch (g) {
            case WATER -> "Tsunami";
            case EARTH -> "Earth Golem";
            case FIRE -> "Dragon";
            case AIR -> "Tornado";
        };
        int ticks = switch (g) { case WATER -> 48; case EARTH -> 600; case FIRE -> 400; case AIR -> 200; };
        BossBar bar = BossBar.bossBar(Component.text(name, g.color), 1f, BossBar.Color.PURPLE, BossBar.Overlay.PROGRESS);
        p.showBossBar(bar);
        for (Player o : p.getWorld().getPlayers())
            if (o.getLocation().distanceSquared(p.getLocation()) < 48 * 48) {
                o.showTitle(Title.title(Component.text(name.toUpperCase(), g.color),
                    Component.text(p.getName() + " unleashed their ultimate", NamedTextColor.GRAY)));
                o.playSound(o, Sound.ENTITY_WITHER_SPAWN, 0.5f, 1.4f);
            }
        repeat(ticks, t -> {
            bar.progress(1f - (float) t / ticks);
            return busy.contains(p.getUniqueId()) && p.isOnline();
        }, () -> p.hideBossBar(bar));
        Runnable done = () -> busy.remove(p.getUniqueId());
        switch (g) {
            case WATER -> tsunami(p, done);
            case EARTH -> golem(p, done);
            case FIRE -> dragon(p, done);
            case AIR -> tornado(p, done);
        }
        return true;
    }

    private void tsunami(Player p, Runnable done) {
        Location start = p.getLocation();
        Vector f = start.getDirection().setY(0).normalize();
        Vector side = new Vector(-f.getZ(), 0, f.getX());
        List<ItemDisplay> wave = new ArrayList<>();
        for (int x = -5; x <= 5; x++)
            for (int y = 0; y < 3; y++)
                wave.add(display(start.clone().add(side.clone().multiply(x)).add(0, y + 0.5, 0), "wave", 1.1f));
        Set<LivingEntity> hit = new HashSet<>();
        start.getWorld().playSound(start, Sound.ENTITY_ELDER_GUARDIAN_CURSE, 1, 0.6f);
        repeat(48, t -> {
            if (!p.isOnline()) return false;
            if (t % 2 != 0) return true;
            for (ItemDisplay d : wave) d.teleport(d.getLocation().add(f));
            Location front = start.clone().add(f.clone().multiply(t / 2 + 1));
            for (int x = -5; x <= 5; x++) {
                Block b = front.clone().add(side.clone().multiply(x)).getBlock();
                if (b.getRelative(0, -1, 0).getType().isSolid()) temp(b, Material.WATER, 160);
            }
            for (LivingEntity v : enemies(p, front, 6))
                if (hit.add(v)) {
                    hurt(p, v, 10, true);
                    v.setVelocity(f.clone().multiply(1.6).setY(0.7));
                }
            front.getWorld().spawnParticle(Particle.SPLASH, front.clone().add(0, 3, 0), 80, 3, 0.3, 3);
            return true;
        }, () -> { wave.forEach(Entity::remove); done.run(); });
    }

    private void golem(Player p, Runnable done) {
        Location at = p.getLocation().add(p.getLocation().getDirection().setY(0).normalize().multiply(2));
        IronGolem golem = at.getWorld().spawn(at, IronGolem.class, m -> {
            m.setPersistent(false);
            m.customName(Component.text(p.getName() + "'s Earth Golem", NamedTextColor.GREEN));
            m.getAttribute(Attribute.SCALE).setBaseValue(1.5);
            m.getAttribute(Attribute.MAX_HEALTH).setBaseValue(150);
            m.setHealth(150);
        });
        summons.put(golem, p.getUniqueId());
        at.getWorld().spawnParticle(Particle.BLOCK, at, 200, 1, 1, 1, Material.DIRT.createBlockData());
        at.getWorld().playSound(at, Sound.BLOCK_ROOTED_DIRT_BREAK, 2, 0.5f);
        repeat(600, t -> {
            if (!golem.isValid() || !p.isOnline() || p.isDead() || golem.getWorld() != p.getWorld()) return false;
            if (t % 10 != 0) return true;
            LivingEntity current = golem.getTarget();
            if (current == null || current.isDead()) {
                enemies(p, p.getLocation(), 12).stream()
                    .filter(v -> v instanceof Player || v instanceof org.bukkit.entity.Monster)
                    .findFirst().ifPresentOrElse(golem::setTarget,
                        () -> golem.getPathfinder().moveTo(p.getLocation()));
            }
            return true;
        }, () -> { summons.remove(golem); golem.remove(); done.run(); });
    }

    private void dragon(Player p, Runnable done) {
        EnderDragon d = p.getWorld().spawn(p.getLocation().add(0, 3, 0), EnderDragon.class, m -> {
            m.setPersistent(false);
            m.setAI(false);
            m.getAttribute(Attribute.SCALE).setBaseValue(0.5);
        });
        summons.put(d, p.getUniqueId());
        d.addPassenger(p);
        p.getWorld().playSound(p.getLocation(), Sound.ENTITY_ENDER_DRAGON_GROWL, 2, 1);
        p.sendMessage(Component.text("Look to steer. Sneak to dismount.", NamedTextColor.GOLD));
        repeat(400, t -> {
            if (!d.isValid() || !p.isOnline() || !d.getPassengers().contains(p)) return false;
            Vector dir = p.getLocation().getDirection();
            Location next = d.getLocation().add(dir.clone().multiply(0.6));
            if (next.getBlock().getType().isSolid()) next = d.getLocation();
            next.setYaw(p.getLocation().getYaw() + 180); // dragon model faces backwards
            d.teleport(next, TeleportFlag.EntityState.RETAIN_PASSENGERS);
            if (t % 5 == 0) {
                for (int i = 4; i <= 14; i++)
                    p.getWorld().spawnParticle(Particle.FLAME, p.getEyeLocation().add(dir.clone().multiply(i)), 8, i / 12.0, i / 12.0, i / 12.0, 0.02);
                for (LivingEntity v : enemies(p, p.getLocation(), 14)) {
                    Vector to = v.getLocation().toVector().subtract(p.getLocation().toVector()).normalize();
                    if (to.dot(dir) > 0.85) {
                        hurt(p, v, 3, true);
                        v.setFireTicks(60);
                    }
                }
            }
            return true;
        }, () -> {
            safeFall(p, 20);
            summons.remove(d);
            d.remove();
            p.addPotionEffect(new PotionEffect(PotionEffectType.SLOW_FALLING, 200, 0));
            done.run();
        });
    }

    private void tornado(Player p, Runnable done) {
        Vector f = p.getLocation().getDirection().setY(0).normalize();
        Location c = p.getLocation().add(f.clone().multiply(4));
        List<ItemDisplay> parts = new ArrayList<>();
        for (int i = 0; i < 16; i++) parts.add(display(c, "wind", 0.8f + i * 0.2f));
        repeat(200, t -> {
            if (!p.isOnline()) return false;
            c.add(f.clone().multiply(0.1));
            for (int i = 0; i < parts.size(); i++) {
                double a = t * 0.4 + i, r = 0.3 + i * 0.2;
                Location l = c.clone().add(Math.cos(a) * r, i * 0.5, Math.sin(a) * r);
                if (t % 2 == 0) parts.get(i).teleport(l);
                c.getWorld().spawnParticle(Particle.CLOUD, l, 2, 0.1, 0.1, 0.1, 0);
            }
            for (LivingEntity v : enemies(p, c, 7)) {
                Vector pull = c.toVector().subtract(v.getLocation().toVector()).setY(0);
                Vector spin = new Vector(-pull.getZ(), 0, pull.getX());
                v.setVelocity(pull.multiply(0.1).add(spin.multiply(0.12)).setY(0.25));
                if (t % 20 == 0) hurt(p, v, 3, true);
            }
            if (t % 20 == 0) c.getWorld().playSound(c, Sound.ENTITY_BREEZE_IDLE_AIR, 2, 0.6f);
            return true;
        }, () -> { parts.forEach(Entity::remove); done.run(); });
    }

    // ---- protection and cleanup ----
    void cleanup() {
        summons.keySet().forEach(Entity::remove);
        new ArrayList<>(temp.keySet()).forEach(this::restore);
        for (Player p : Bukkit.getOnlinePlayers()) stopFlight(p);
    }

    @EventHandler public void quit(PlayerQuitEvent e) { stopFlight(e.getPlayer()); }
    @EventHandler(ignoreCancelled = true)
    public void fall(EntityDamageEvent e) {
        if (summons.containsKey(e.getEntity()) && e.getEntity() instanceof EnderDragon) e.setCancelled(true);
        if (e.getCause() == EntityDamageEvent.DamageCause.FALL
            && noFall.getOrDefault(e.getEntity().getUniqueId(), 0L) > System.currentTimeMillis()) e.setCancelled(true);
    }
    @EventHandler public void target(EntityTargetEvent e) {
        UUID owner = summons.get(e.getEntity());
        if (owner != null && e.getTarget() != null && owner.equals(e.getTarget().getUniqueId())) e.setCancelled(true);
    }
    @EventHandler(ignoreCancelled = true)
    public void protect(EntityDamageByEntityEvent e) {
        for (var s : summons.entrySet())
            if (s.getKey() instanceof IronGolem g && s.getValue().equals(e.getEntity().getUniqueId())
                    && e.getDamager() instanceof LivingEntity attacker && attacker != g) g.setTarget(attacker);
    }
    @EventHandler public void loot(EntityDeathEvent e) {
        if (summons.containsKey(e.getEntity())) { e.getDrops().clear(); e.setDroppedExp(0); }
    }
    @EventHandler public void grief(EntityChangeBlockEvent e) {
        if (summons.containsKey(e.getEntity())) e.setCancelled(true);
    }
    @EventHandler public void flow(BlockFromToEvent e) {
        if (temp.containsKey(e.getBlock())) e.setCancelled(true);
    }
    @EventHandler public void mine(BlockBreakEvent e) {
        if (temp.containsKey(e.getBlock())) e.setCancelled(true);
    }
    @EventHandler public void bucket(PlayerBucketFillEvent e) {
        if (temp.containsKey(e.getBlock())) e.setCancelled(true);
    }
    @EventHandler public void boom(EntityExplodeEvent e) { e.blockList().removeIf(temp::containsKey); }
}

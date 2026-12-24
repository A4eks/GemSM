package gemsmp;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextDecoration;
import net.kyori.adventure.title.Title;
import org.bukkit.*;
import org.bukkit.command.*;
import org.bukkit.entity.*;
import org.bukkit.event.*;
import org.bukkit.event.block.Action;
import org.bukkit.event.entity.*;
import org.bukkit.event.inventory.*;
import org.bukkit.event.player.*;
import org.bukkit.inventory.*;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.plugin.java.JavaPlugin;

import java.util.*;

public class GemSMP extends JavaPlugin implements Listener {
    private NamespacedKey gemKey, dustKey, chargeKey;
    Abilities abilities;
    private final Map<UUID, Gem> pending = new HashMap<>();

    private static class Menu implements InventoryHolder {
        Inventory inv;
        public Inventory getInventory() { return inv; }
    }

    @Override
    public void onEnable() {
        saveDefaultConfig();
        gemKey = new NamespacedKey("gemsmp", "gem");
        dustKey = new NamespacedKey("gemsmp", "dust");
        chargeKey = new NamespacedKey("gemsmp", "charge");
        abilities = new Abilities(this);
        getServer().getPluginManager().registerEvents(this, this);
        getServer().getPluginManager().registerEvents(abilities, this);
        Bukkit.getScheduler().runTaskTimer(this, this::hud, 20, 10);
    }

    @Override
    public void onDisable() {
        abilities.cleanup();
    }

    // ---- player data ----
    Gem gem(Player p) {
        String s = p.getPersistentDataContainer().get(gemKey, PersistentDataType.STRING);
        return s == null ? null : Gem.valueOf(s);
    }
    int dust(Player p) {
        return p.getPersistentDataContainer().getOrDefault(dustKey, PersistentDataType.INTEGER, getConfig().getInt("start-dust"));
    }
    void setDust(Player p, int n) {
        p.getPersistentDataContainer().set(dustKey, PersistentDataType.INTEGER, Math.max(0, n));
    }
    double charge(Player p) {
        return p.getPersistentDataContainer().getOrDefault(chargeKey, PersistentDataType.DOUBLE, 0.0);
    }
    void setCharge(Player p, double v) {
        p.getPersistentDataContainer().set(chargeKey, PersistentDataType.DOUBLE, Math.min(v, getConfig().getDouble("ultimate-charge")));
    }

    private NamespacedKey readyKey(Gem g) {
        return new NamespacedKey("gemsmp", "ult_" + g.name().toLowerCase());
    }
    private long cooldownLeft(Player p, Gem g) {
        if (p.isOp()) return 0;
        long at = p.getPersistentDataContainer().getOrDefault(readyKey(g), PersistentDataType.LONG, 0L);
        return Math.max(0, (at - System.currentTimeMillis() + 999) / 1000);
    }
    private static String time(long s) {
        return s >= 3600 ? s / 3600 + "h " + s % 3600 / 60 + "m" : s / 60 + "m " + s % 60 + "s";
    }

    // ---- items ----
    static ItemStack model(String name) {
        ItemStack item = new ItemStack(Material.PRISMARINE_SHARD);
        ItemMeta m = item.getItemMeta();
        m.setItemModel(new NamespacedKey("gemsmp", name));
        item.setItemMeta(m);
        return item;
    }
    private static Component text(String s, NamedTextColor c) {
        return Component.text(s, c).decoration(TextDecoration.ITALIC, false);
    }
    private ItemStack gemItem(Gem g) {
        ItemStack item = model(g.name().toLowerCase());
        ItemMeta m = item.getItemMeta();
        m.displayName(text(g.title, g.color));
        List<Component> lore = new ArrayList<>();
        for (String line : g.lore) lore.add(text(line, NamedTextColor.GRAY));
        lore.add(text("Hold + swap-hands key: Ultimate", NamedTextColor.LIGHT_PURPLE));
        m.lore(lore);
        m.setMaxStackSize(1);
        m.getPersistentDataContainer().set(gemKey, PersistentDataType.STRING, g.name());
        item.setItemMeta(m);
        return item;
    }
    private Gem gemOf(ItemStack i) {
        if (i == null || !i.hasItemMeta()) return null;
        String s = i.getItemMeta().getPersistentDataContainer().get(gemKey, PersistentDataType.STRING);
        return s == null ? null : Gem.valueOf(s);
    }
    private void giveGem(Player p) {
        Gem g = gem(p);
        for (ItemStack i : p.getInventory().getContents())
            if (gemOf(i) != null) i.setAmount(0);
        if (g == null) return;
        p.getInventory().addItem(gemItem(g)).values()
            .forEach(left -> p.getInventory().setItemInOffHand(left));
    }

    private final Set<UUID> watching = new HashSet<>();

    /** Floats each gem in front of a new player, then opens the menu. */
    private void intro(Player p) {
        if (!watching.add(p.getUniqueId())) return;
        Location spot = p.getEyeLocation().add(p.getLocation().getDirection().setY(0).normalize().multiply(2.5));
        p.teleport(p.getLocation().setDirection(spot.toVector().subtract(p.getEyeLocation().toVector())));
        ItemDisplay show = p.getWorld().spawn(spot, ItemDisplay.class, d -> {
            d.setPersistent(false);
            d.setVisibleByDefault(false);
            d.setBillboard(Display.Billboard.CENTER);
        });
        p.showEntity(this, show);
        Gem[] gems = Gem.values();
        int[] t = {0};
        Bukkit.getScheduler().runTaskTimer(this, task -> {
            int i = t[0] / 80; // 4 seconds per gem
            if (!p.isOnline() || gem(p) != null || i >= gems.length) {
                task.cancel();
                show.remove();
                watching.remove(p.getUniqueId());
                if (p.isOnline() && gem(p) == null) openMenu(p);
                return;
            }
            Gem g = gems[i];
            if (t[0] % 80 == 0) {
                show.setItemStack(model(g.name().toLowerCase()));
                p.showTitle(Title.title(Component.text(g.title, g.color),
                    Component.text(g.lore[2], NamedTextColor.LIGHT_PURPLE)));
                p.sendMessage(Component.text(g.title, g.color));
                for (String line : g.lore) p.sendMessage(Component.text("  " + line, NamedTextColor.GRAY));
                p.playSound(p, Sound.BLOCK_AMETHYST_BLOCK_CHIME, 2, 0.8f + i * 0.2f);
            }
            Particle particle = switch (g) {
                case EARTH -> Particle.HAPPY_VILLAGER;
                case WATER -> Particle.SPLASH;
                case AIR -> Particle.CLOUD;
                case FIRE -> Particle.FLAME;
                case LIGHTNING -> Particle.ELECTRIC_SPARK;
                case ICE -> Particle.SNOWFLAKE;
            };
            double a = t[0] * 0.25;
            p.spawnParticle(particle, spot.clone().add(Math.cos(a) * 0.8, Math.sin(a * 0.5) * 0.3, Math.sin(a) * 0.8), 2, 0, 0, 0, 0);
            t[0]++;
        }, 0, 1);
    }

    @EventHandler
    public void stay(PlayerMoveEvent e) {
        if (watching.contains(e.getPlayer().getUniqueId()) && e.hasChangedPosition()) e.setCancelled(true);
    }

    @EventHandler
    public void safe(EntityDamageEvent e) {
        if (watching.contains(e.getEntity().getUniqueId())) e.setCancelled(true);
    }

    private void openMenu(Player p) {
        Menu menu = new Menu();
        menu.inv = Bukkit.createInventory(menu, 27, Component.text("Elements Of Gems", NamedTextColor.DARK_PURPLE));
        ItemStack filler = new ItemStack(Material.BLACK_STAINED_GLASS_PANE);
        ItemMeta fm = filler.getItemMeta();
        fm.setHideTooltip(true);
        filler.setItemMeta(fm);
        for (int i = 0; i < 27; i++) menu.inv.setItem(i, filler);
        int[] slots = {10, 11, 12, 14, 15, 16};
        for (Gem g : Gem.values()) menu.inv.setItem(slots[g.ordinal()], gemItem(g));
        ItemStack info = model("dust");
        ItemMeta m = info.getItemMeta();
        m.displayName(text("How it works", NamedTextColor.LIGHT_PURPLE));
        m.lore(List.of(text("Click a gem twice to choose it.", NamedTextColor.GRAY),
            text("Your choice is permanent.", NamedTextColor.RED),
            text("Kill players to earn Gem Dust.", NamedTextColor.GRAY),
            text("Lose all your dust and you are banned.", NamedTextColor.GRAY)));
        info.setItemMeta(m);
        menu.inv.setItem(22, info);
        p.openInventory(menu.inv);
    }

    private void hud() {
        for (Player p : Bukkit.getOnlinePlayers()) {
            Gem g = gem(p);
            if (g == null) continue;
            int need = getConfig().getInt("ultimate-dust");
            double max = getConfig().getDouble("ultimate-charge");
            Component ult;
            if (dust(p) < need) ult = text("Ultimate locked " + dust(p) + "/" + need, NamedTextColor.DARK_GRAY);
            else if (charge(p) >= max && cooldownLeft(p, g) > 0) ult = text("Ultimate " + time(cooldownLeft(p, g)), NamedTextColor.GRAY);
            else if (charge(p) >= max) ult = text("ULTIMATE READY", NamedTextColor.LIGHT_PURPLE);
            else {
                int full = (int) (charge(p) / max * 10);
                ult = text("■".repeat(full), NamedTextColor.LIGHT_PURPLE).append(text("■".repeat(10 - full), NamedTextColor.DARK_GRAY));
            }
            p.sendActionBar(text("◆ " + dust(p) + "  ", NamedTextColor.LIGHT_PURPLE)
                .append(text(abilities.status(p, g) + "  ", g.color)).append(ult));
        }
    }

    // ---- join, menu, death ----
    @EventHandler
    public void join(PlayerJoinEvent e) {
        Player p = e.getPlayer();
        e.joinMessage(Component.text("✦ " + p.getName() + " joined Elements Of Gems", NamedTextColor.LIGHT_PURPLE));
        if (dust(p) < 1) setDust(p, getConfig().getInt("start-dust")); // pardoned player
        else setDust(p, dust(p));
        Bukkit.getScheduler().runTaskLater(this, () -> {
            if (p.isOnline() && gem(p) == null) intro(p);
        }, 100); // gives the resource pack time to load
    }

    @EventHandler
    public void click(InventoryClickEvent e) {
        if (!(e.getWhoClicked() instanceof Player p)) return;
        if (e.getInventory().getHolder() instanceof Menu) {
            e.setCancelled(true);
            Gem g = gemOf(e.getCurrentItem());
            if (g == null || gem(p) != null || e.getClickedInventory() != e.getInventory()) return;
            if (pending.put(p.getUniqueId(), g) != g) {
                p.playSound(p, Sound.UI_BUTTON_CLICK, 1, 1);
                p.sendMessage(Component.text("Click the " + g.title + " again to confirm.", g.color));
                return;
            }
            pending.remove(p.getUniqueId());
            p.getPersistentDataContainer().set(gemKey, PersistentDataType.STRING, g.name());
            Bukkit.getScheduler().runTask(this, () -> {
                p.closeInventory();
                giveGem(p);
                p.playSound(p, Sound.UI_TOAST_CHALLENGE_COMPLETE, 1, 1);
                p.showTitle(Title.title(Component.text(g.title, g.color), Component.text("Welcome to Elements Of Gems", NamedTextColor.GRAY)));
                p.getWorld().spawnParticle(Particle.TOTEM_OF_UNDYING, p.getLocation().add(0, 1, 0), 80, 0.5, 1, 0.5, 0.3);
            });
            return;
        }
        // keep gems inside the player's own inventory
        ItemStack hotbar = e.getHotbarButton() >= 0 ? p.getInventory().getItem(e.getHotbarButton()) : null;
        ItemStack off = e.getClick() == ClickType.SWAP_OFFHAND ? p.getInventory().getItemInOffHand() : null;
        boolean involved = gemOf(e.getCurrentItem()) != null || gemOf(e.getCursor()) != null
            || gemOf(hotbar) != null || gemOf(off) != null;
        boolean bundle = isBundle(e.getCurrentItem()) || isBundle(e.getCursor());
        if (involved && (bundle || e.getView().getTopInventory().getType() != InventoryType.CRAFTING
                || e.getClick().name().contains("DROP"))) e.setCancelled(true);
    }
    private boolean isBundle(ItemStack i) {
        return i != null && i.getType().name().endsWith("BUNDLE");
    }

    @EventHandler
    public void drag(InventoryDragEvent e) {
        if (e.getInventory().getHolder() instanceof Menu
            || (gemOf(e.getOldCursor()) != null && e.getView().getTopInventory().getType() != InventoryType.CRAFTING))
            e.setCancelled(true);
    }

    @EventHandler
    public void close(InventoryCloseEvent e) {
        if (e.getInventory().getHolder() instanceof Menu && e.getPlayer() instanceof Player p
                && e.getReason() != InventoryCloseEvent.Reason.DISCONNECT)
            Bukkit.getScheduler().runTask(this, () -> { if (p.isOnline() && gem(p) == null) openMenu(p); });
    }

    @EventHandler
    public void drop(PlayerDropItemEvent e) {
        if (gemOf(e.getItemDrop().getItemStack()) != null) e.setCancelled(true);
    }

    @EventHandler
    public void frames(PlayerInteractEntityEvent e) {
        if (gemOf(e.getPlayer().getInventory().getItem(e.getHand())) != null) e.setCancelled(true);
    }

    @EventHandler(priority = EventPriority.HIGHEST)
    public void death(PlayerDeathEvent e) {
        e.getDrops().removeIf(i -> gemOf(i) != null);
        Player victim = e.getPlayer(), killer = victim.getKiller();
        setCharge(victim, 0); // the ultimate is lost on any death
        if (killer == null || killer == victim) return;
        setDust(killer, dust(killer) + 1);
        killer.sendMessage(Component.text("+1 Gem Dust", NamedTextColor.LIGHT_PURPLE));
        killer.playSound(killer, Sound.ENTITY_PLAYER_LEVELUP, 1, 1.4f);
        victim.getWorld().spawnParticle(Particle.WITCH, victim.getLocation().add(0, 1, 0), 60, 0.4, 0.6, 0.4);
        setDust(victim, dust(victim) - 1);
        if (dust(victim) < 1) {
            Bukkit.broadcast(Component.text(victim.getName() + "'s gem has shattered. They are banned.", NamedTextColor.RED));
            Bukkit.getScheduler().runTask(this, () ->
                victim.ban("You ran out of Gem Dust.", (Date) null, "GemSMP"));
        }
    }

    @EventHandler
    public void respawn(PlayerRespawnEvent e) {
        Bukkit.getScheduler().runTask(this, () -> giveGem(e.getPlayer()));
    }

    // shows the LuckPerms prefix (e.g. [Admin]) in chat
    @EventHandler
    public void chat(io.papermc.paper.event.player.AsyncChatEvent e) {
        if (!Bukkit.getPluginManager().isPluginEnabled("LuckPerms")) return;
        String prefix = net.luckperms.api.LuckPermsProvider.get().getPlayerAdapter(Player.class)
            .getUser(e.getPlayer()).getCachedData().getMetaData().getPrefix();
        Component tag = net.kyori.adventure.text.serializer.legacy.LegacyComponentSerializer
            .legacyAmpersand().deserialize(prefix == null ? "" : prefix);
        e.renderer(io.papermc.paper.chat.ChatRenderer.viewerUnaware((source, name, message) ->
            Component.empty().append(tag).append(name).append(Component.text(": ", NamedTextColor.GRAY)).append(message)));
    }

    // gems are prismarine shards underneath, so block crafting with them
    @EventHandler
    public void craft(org.bukkit.event.inventory.PrepareItemCraftEvent e) {
        for (ItemStack i : e.getInventory().getMatrix())
            if (gemOf(i) != null) e.getInventory().setResult(null);
    }

    @Override
    public List<String> onTabComplete(CommandSender s, Command c, String alias, String[] a) {
        if (!s.hasPermission("gemsmp.admin")) return List.of();
        List<String> options = switch (a.length) {
            case 1 -> List.of("set", "dust", "charge");
            case 2 -> Bukkit.getOnlinePlayers().stream().map(Player::getName).toList();
            case 3 -> a[0].equalsIgnoreCase("set") ? List.of("earth", "water", "air", "fire", "lightning", "ice") : List.of();
            default -> List.of();
        };
        return options.stream().filter(o -> o.toLowerCase().startsWith(a[a.length - 1].toLowerCase())).toList();
    }

    // ---- abilities ----
    @EventHandler
    public void use(PlayerInteractEvent e) {
        if (e.getHand() != EquipmentSlot.HAND) return;
        if (e.getAction() != Action.RIGHT_CLICK_AIR && e.getAction() != Action.RIGHT_CLICK_BLOCK) return;
        Gem g = gemOf(e.getItem());
        if (g == null || g != gem(e.getPlayer())) return;
        e.setCancelled(true);
        abilities.use(e.getPlayer(), g);
    }

    @EventHandler
    public void swap(PlayerSwapHandItemsEvent e) {
        Player p = e.getPlayer();
        // the event's items are what the hands WOULD hold after swapping
        Gem g = gemOf(e.getOffHandItem()) != null ? gemOf(e.getOffHandItem()) : gemOf(e.getMainHandItem());
        if (g == null || g != gem(p)) return;
        e.setCancelled(true);
        int need = getConfig().getInt("ultimate-dust");
        if (dust(p) < need) p.sendMessage(Component.text("You need " + need + " Gem Dust.", NamedTextColor.RED));
        else if (charge(p) < getConfig().getDouble("ultimate-charge"))
            p.sendMessage(Component.text("Deal more damage to charge your ultimate.", NamedTextColor.RED));
        else if (cooldownLeft(p, g) > 0)
            p.sendMessage(Component.text("Ultimate ready again in " + time(cooldownLeft(p, g)), NamedTextColor.RED));
        else if (abilities.ultimate(p, g))
            p.getPersistentDataContainer().set(readyKey(g), PersistentDataType.LONG,
                System.currentTimeMillis() + getConfig().getLong("cooldown." + g.name().toLowerCase()) * 1000);
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void damage(EntityDamageByEntityEvent e) {
        Entity src = e.getDamager();
        if (src instanceof Projectile pr && pr.getShooter() instanceof Player s) src = s;
        if (!(src instanceof Player p) || p == e.getEntity() || abilities.noCharge.contains(p.getUniqueId())) return;
        if (!(e.getEntity() instanceof LivingEntity v) || v instanceof ArmorStand) return;
        if (!(v instanceof Player) && !getConfig().getBoolean("charge-from-mobs")) return;
        if (gem(p) != null && dust(p) >= getConfig().getInt("ultimate-dust"))
            setCharge(p, charge(p) + Math.min(e.getFinalDamage(), v.getHealth()));
    }

    // ---- admin ----
    @Override
    public boolean onCommand(CommandSender s, Command c, String label, String[] a) {
        if (a.length == 0 && s instanceof Player p) {
            s.sendMessage("Gem: " + (gem(p) == null ? "none" : gem(p).title) + ", Dust: " + dust(p));
            return true;
        }
        if (!s.hasPermission("gemsmp.admin") || a.length < 2) {
            s.sendMessage("/gem set <player> <gem> | dust <player> <amount> | charge <player>");
            return true;
        }
        Player t = Bukkit.getPlayerExact(a[1]);
        if (t == null) { s.sendMessage("Player not online."); return true; }
        try {
            switch (a[0].toLowerCase()) {
                case "set" -> {
                    t.getPersistentDataContainer().set(gemKey, PersistentDataType.STRING, Gem.valueOf(a[2].toUpperCase()).name());
                    giveGem(t);
                }
                case "dust" -> setDust(t, Math.max(1, Integer.parseInt(a[2])));
                case "charge" -> {
                    setCharge(t, getConfig().getDouble("ultimate-charge"));
                    for (Gem g : Gem.values()) t.getPersistentDataContainer().remove(readyKey(g));
                }
                default -> { s.sendMessage("Unknown option."); return true; }
            }
            s.sendMessage("Done.");
        } catch (RuntimeException ex) {
            s.sendMessage("Check the gem name or number.");
        }
        return true;
    }
}

package gemsmp;

import net.kyori.adventure.text.format.NamedTextColor;

public enum Gem {
    EARTH("Earth Gem", NamedTextColor.GREEN, "Right-click: Earthquake", "Sneak + right-click: Rock wall", "Ultimate: Earth Golem"),
    WATER("Water Gem", NamedTextColor.AQUA, "Right-click: Water flight", "Sneak + right-click: Sea blast", "Ultimate: Tsunami"),
    AIR("Air Gem", NamedTextColor.WHITE, "Right-click: Air bind", "Sneak + right-click: Fly", "Ultimate: Tornado"),
    FIRE("Fire Gem", NamedTextColor.GOLD, "Right-click: Fireball", "Sneak + right-click: Flame ring", "Ultimate: Dragon"),
    LIGHTNING("Lightning Gem", NamedTextColor.YELLOW, "Right-click: Lightning strike", "Sneak + right-click: Bolt dash", "Ultimate: Thunderstorm"),
    ICE("Ice Gem", NamedTextColor.BLUE, "Right-click: Frost burst", "Sneak + right-click: Ice wall", "Ultimate: Blizzard");

    final String title;
    final NamedTextColor color;
    final String[] lore;

    Gem(String title, NamedTextColor color, String... lore) {
        this.title = title;
        this.color = color;
        this.lore = lore;
    }
}

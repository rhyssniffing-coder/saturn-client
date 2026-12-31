package dev.saturnclient.systems.modules;

import dev.saturnclient.SaturnClient;

import net.minecraft.resources.Identifier;

public enum Category {
    RENDER("Visuals", "render"),
    COMBAT("Combat", "combat"),
    PLAYER("Player", "player"),
    CLIENT("Client", "client"),
    MOVEMENT("Movement", "movement"),
    HUD("HUD", "hud"),
    CONFIG("Config", "config"),
    BOTS("Bots", "bots"),
    KEYBINDS("Keybinds", "keybinds"),
    STATS("Stats", "stats"),
    THEMES("Themes", "themes");

    private final String title;
    private final Identifier icon;

    Category(String title, String icon) {
        this.title = title;
        this.icon = icon == null ? null : SaturnClient.id("icons/clickgui/" + icon + ".png");
    }

    public String title() {
        return title;
    }

    public Identifier icon() {
        return icon;
    }
}

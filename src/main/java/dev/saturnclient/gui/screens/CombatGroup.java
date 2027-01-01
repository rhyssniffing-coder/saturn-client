package dev.saturnclient.gui.screens;

import dev.saturnclient.systems.modules.Module;

import net.minecraft.resources.Identifier;

import java.util.Locale;
import java.util.Set;

/** Weapon groups inside the Combat category; each button shows the item's own Minecraft texture. */
enum CombatGroup {
    SWORD("Sword", "diamond_sword", Set.of("aimbot", "silentaim", "triggerbot", "killaura", "clicker", "burstclicker",
            "blockhit", "criticals", "sprintreset", "autojumpreset", "velocity", "backtrack", "fakelag",
            "knockbackdelay", "knockbackdisplacement", "shieldbreaker", "stuncobweb", "autoweb", "stickytarget", "antibot",
            "autogapple", "breachswap")),
    MACE("Mace", "mace", Set.of("breachswap", "stunslam", "keywind", "pearlcatch"), "mace"),
    SPEAR("Spear", "netherite_spear", Set.of(), "spear"),
    CRYSTAL("Crystal", "end_crystal", Set.of("autotrap", "autototem", "hovertotem", "instanttotem", "keypearl"), "crystal", "anchor");

    final String title;
    final Identifier picture;
    private final Set<String> members;
    private final String[] keywords;

    CombatGroup(String title, String item, Set<String> members, String... keywords) {
        this.title = title;
        this.picture = Identifier.withDefaultNamespace("textures/item/" + item + ".png");
        this.members = members;
        this.keywords = keywords;
    }

    /** Matches by name, so a module can sit in two groups (Spear Mace Double Tap) or in none. */
    boolean contains(Module module) {
        String name = module.name().toLowerCase(Locale.ROOT).replace(" ", "");
        if (members.contains(name)) return true;
        for (String keyword : keywords) if (name.contains(keyword)) return true;
        return false;
    }
}

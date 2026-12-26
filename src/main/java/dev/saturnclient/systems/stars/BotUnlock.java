package dev.saturnclient.systems.stars;

import dev.saturnclient.systems.bots.AutoBotModule;
import dev.saturnclient.systems.bots.BotStatusModule;
import dev.saturnclient.systems.bots.CartBotModule;
import dev.saturnclient.systems.bots.CrystalBotModule;
import dev.saturnclient.systems.bots.DiamondSmpBotModule;
import dev.saturnclient.systems.bots.ElytraMaceBotModule;
import dev.saturnclient.systems.bots.RocketMaceBotModule;
import dev.saturnclient.systems.bots.SmpBotModule;
import dev.saturnclient.systems.bots.SpearMaceBotModule;
import dev.saturnclient.systems.bots.SwordBotModule;
import dev.saturnclient.systems.modules.Module;

import java.util.List;
import java.util.Locale;

/** The bots in the order they unlock, with the points each one takes. Losing points in a game never locks a bot again. */
public enum BotUnlock {
    SWORD("Sword Bot", 250, SwordBotModule.class, AutoBotModule.class, BotStatusModule.class),
    CRYSTAL("Crystal Bot", 1_000, CrystalBotModule.class),
    MACE("Mace Bots", 2_500, ElytraMaceBotModule.class, RocketMaceBotModule.class),
    SPEAR_MACE("Spear Mace Bot", 5_000, SpearMaceBotModule.class),
    CART("Cart Bot", 9_000, CartBotModule.class),
    DIAMOND_SMP("Diamond SMP", 15_000, DiamondSmpBotModule.class),
    SMP("SMP Bot", 25_000, SmpBotModule.class);

    public final String title;
    public final int points;
    private final List<Class<? extends Module>> modules;

    @SafeVarargs
    BotUnlock(String title, int points, Class<? extends Module>... modules) {
        this.title = title;
        this.points = points;
        this.modules = List.of(modules);
    }

    public boolean unlocked() {
        return StarBank.peak() >= points || StarBank.coded(this);
    }

    /** The unlock a module belongs to, or null when it is free. */
    public static BotUnlock of(Module module) {
        for (BotUnlock unlock : values()) if (unlock.modules.contains(module.getClass())) return unlock;
        return null;
    }

    public static boolean locked(Module module) {
        BotUnlock unlock = of(module);
        return unlock != null && !unlock.unlocked();
    }

    /** The next bot to unlock, or null when nothing is left. */
    public static BotUnlock next() {
        for (BotUnlock unlock : values()) if (!unlock.unlocked()) return unlock;
        return null;
    }

    /** 0..1 between the previous unlock and this one. */
    public float progress(int points) {
        int from = ordinal() == 0 ? 0 : values()[ordinal() - 1].points;
        return Math.clamp((points - from) / (float) (this.points - from), 0, 1);
    }

    public static String format(int points) {
        return String.format(Locale.ROOT, "%,d", points);
    }
}

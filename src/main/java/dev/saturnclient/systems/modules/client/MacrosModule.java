package dev.saturnclient.systems.modules.client;

import dev.saturnclient.SaturnClient;
import dev.saturnclient.settings.BindSetting;
import dev.saturnclient.settings.StringSetting;
import dev.saturnclient.systems.modules.Category;
import dev.saturnclient.systems.modules.Module;
import dev.saturnclient.utils.player.InputTaps;
import dev.saturnclient.utils.player.SlotSelection;

import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.network.chat.Component;
import net.minecraft.util.StringUtil;

import java.util.ArrayDeque;
import java.util.Deque;
import java.util.Locale;

/** One key for a chain of actions: commands, chat messages, modules, hotbar slots and pauses. */
public final class MacrosModule extends Module {
    private static final int MACROS = 6, MOST_STEPS = 20, LONGEST_WAIT = 30_000;
    /** Servers kick for messages that come faster than this. */
    private static final long BETWEEN_MESSAGES = 300_000_000L;

    private record Macro(BindSetting key, StringSetting actions) {
        boolean empty() {
            return key.get() == -1 && actions.get().isBlank();
        }
    }

    private final Macro[] macros = new Macro[MACROS];
    private final boolean[] pressed = new boolean[MACROS];
    private final Deque<String> steps = new ArrayDeque<>();
    private int running = -1;
    private long nextStep, nextMessage;
    private ClientLevel level;

    public MacrosModule() {
        super("Macros", "One key runs a chain of actions, separated by ; such as: /kit sword; wait 500; on Kill Aura; slot 1. You can use /command, wait, on, off, toggle, slot or a chat message.", Category.CLIENT);
        for (int i = 0; i < MACROS; i++) {
            int number = i + 1, before = i - 1;
            macros[i] = new Macro(addSetting(new BindSetting("Macro " + number + " key")), addSetting(new StringSetting("Macro " + number, "")));
            // One free macro at a time, so the list stays short.
            if (i > 0) {
                Macro macro = macros[i];
                macro.key().visibleWhen(() -> !macro.empty() || !macros[before].empty());
                macro.actions().visibleWhen(() -> !macro.empty() || !macros[before].empty());
            }
        }
    }

    @Override
    protected void onEnable() {
        level = Minecraft.getInstance().level;
    }

    @Override
    protected void onDisable() {
        stop();
    }

    @Override
    public void tick(Minecraft client) {
        if (client.level != level) {
            level = client.level;
            stop();
        }
        boolean listens = client.gui.screen() == null && client.getWindow().isFocused();
        for (int i = 0; i < MACROS; i++) {
            int key = macros[i].key().get();
            boolean down = key != -1 && (macros[i].key().isDown() || InputTaps.tapped(key));
            if (down && !pressed[i] && listens) press(i);
            pressed[i] = down;
        }
        // At most one step a tick; a server sees them in the order they were written.
        if (!steps.isEmpty() && System.nanoTime() >= nextStep) run(client, steps.peek());
        if (steps.isEmpty()) running = -1;
    }

    /** The same key again stops a macro that is still running. */
    private void press(int macro) {
        boolean again = running == macro;
        stop();
        if (again) return;
        for (String step : macros[macro].actions().get().split(";")) {
            if (!step.isBlank() && steps.size() < MOST_STEPS) steps.add(step.strip());
        }
        if (!steps.isEmpty()) running = macro;
    }

    private void stop() {
        steps.clear();
        running = -1;
        nextStep = 0;
    }

    private void run(Minecraft client, String step) {
        int space = step.indexOf(' ');
        String word = (space < 0 ? step : step.substring(0, space)).toLowerCase(Locale.ROOT);
        String rest = space < 0 ? "" : step.substring(space + 1).strip();
        boolean done = switch (word) {
            case "wait" -> pause(rest);
            case "slot" -> slot(client, rest);
            case "on", "off", "toggle" -> module(word, rest);
            default -> false;
        };
        // Anything else is something to say. A module name with a typo stays here instead of going into the chat.
        if (!done) {
            if (System.nanoTime() < nextMessage) return;
            say(client, step);
            nextMessage = System.nanoTime() + BETWEEN_MESSAGES;
        }
        steps.poll();
    }

    private boolean pause(String time) {
        if (!time.matches("\\d{1,6}")) return false;
        nextStep = System.nanoTime() + Math.min(LONGEST_WAIT, Integer.parseInt(time)) * 1_000_000L;
        return true;
    }

    private static boolean slot(Minecraft client, String number) {
        if (!number.matches("[1-9]")) return false;
        // A module that is holding an item for a moment puts its own slot back afterwards.
        if (!SlotSelection.isOwned()) client.player.getInventory().setSelectedSlot(Integer.parseInt(number) - 1);
        return true;
    }

    private boolean module(String word, String name) {
        String wanted = plain(name);
        for (Module module : SaturnClient.MODULES.modules()) {
            if (!plain(module.name()).equals(wanted)) continue;
            if (module != this) module.setEnabled(word.equals("on") || word.equals("toggle") && !module.isEnabled());
            return true;
        }
        if (wanted.isEmpty()) return false;
        Minecraft.getInstance().gui.hud.getChat().addClientSystemMessage(Component.literal("Macros: there is no module called " + name));
        return true;
    }

    private static String plain(String name) {
        return name.toLowerCase(Locale.ROOT).replace(" ", "");
    }

    private static void say(Minecraft client, String text) {
        String clean = StringUtil.trimChatMessage(StringUtil.filterText(text));
        if (clean.startsWith("/")) client.player.connection.sendCommand(clean.substring(1));
        else if (!clean.isBlank()) client.player.connection.sendChat(clean);
    }
}

package dev.saturnclient.systems.modules;

import dev.saturnclient.SaturnClient;
import net.minecraft.client.Minecraft;
import net.minecraft.server.RunningOnDifferentThreadException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.Map;
import java.util.WeakHashMap;

/**
 * Keeps one module's error from taking the game down. A single error is logged and skipped; a module
 * that keeps failing is switched off, which also shows the usual toggle notification with its name.
 */
public final class ModuleFaults {
    private static final Logger LOGGER = LoggerFactory.getLogger(ModuleFaults.class);
    private static final int LIMIT = 3;
    private static final long WINDOW_NANOS = 5_000_000_000L;
    private static final Map<Object, Faults> FAULTS = new WeakHashMap<>();

    public static void guard(Module module, Runnable action) {
        try {
            action.run();
        } catch (RunningOnDifferentThreadException error) {
            throw error; // vanilla control flow, not a fault
        } catch (RuntimeException | LinkageError error) {
            report(module, error);
        }
    }

    public static void report(Object source, Throwable error) {
        String name = source instanceof Module module ? module.name() : source.getClass().getSimpleName();
        boolean log;
        boolean disable;
        synchronized (FAULTS) {
            Faults faults = FAULTS.computeIfAbsent(source, ignored -> new Faults());
            long now = System.nanoTime();
            if (faults.count == 0 || now - faults.windowStart > WINDOW_NANOS) {
                faults.windowStart = now;
                faults.count = 0;
            }
            faults.count++;
            log = faults.count <= LIMIT;
            disable = faults.count == LIMIT && source instanceof Module;
        }
        if (log) LOGGER.error("{} failed", name, error);
        // Events can arrive on the network thread; modules are only ever switched on the game thread.
        if (disable) Minecraft.getInstance().execute(() -> disable((Module) source));
    }

    private static void disable(Module module) {
        LOGGER.error("{} kept failing and was switched off", module.name());
        try {
            module.setEnabled(false);
        } catch (RuntimeException | LinkageError error) {
            LOGGER.error("{} failed while being switched off", module.name(), error);
            SaturnClient.EVENTS.unsubscribe(module);
        }
    }

    private static final class Faults {
        private long windowStart;
        private int count;
    }

    private ModuleFaults() {
    }
}

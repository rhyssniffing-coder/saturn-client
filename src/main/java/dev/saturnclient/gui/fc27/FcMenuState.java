package dev.saturnclient.gui.fc27;

import dev.saturnclient.systems.beta.ModuleProfile;
import dev.saturnclient.systems.modules.Category;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/** Selection and filtering are identity-based so filtering cannot retarget edits. */
final class FcMenuState {
    enum Filter {
        ALL, ENABLED, FAVORITES, NEW_IN_BETA
    }

    final FcCatalog catalog;
    private final Map<String, String> selections = new HashMap<>();
    private final Set<String> favorites = new HashSet<>();
    private int category;
    private Filter filter = Filter.ALL;
    private String query = "";
    private FcModule selected;

    FcMenuState(FcCatalog catalog) {
        this.catalog = catalog;
        category = Math.max(0, catalog.categories.indexOf(Category.COMBAT));
        selected = catalog.in(catalog.categories.get(category)).stream().findFirst().orElse(null);
        reconcile();
    }

    int categoryIndex() {
        return category;
    }

    Category category() {
        return catalog.categories.get(category);
    }

    FcModule selected() {
        return selected;
    }

    Filter filter() {
        return filter;
    }

    String query() {
        return query;
    }

    boolean favorite(FcModule module) {
        return favorites.contains(module.id);
    }

    void favoriteToggle(FcModule module) {
        if (!favorites.remove(module.id)) {
            favorites.add(module.id);
        }
    }

    void category(int index) {
        category = Math.floorMod(index, catalog.categories.size());
        filter = Filter.ALL;
        query = "";
        selected = catalog.in(category()).stream()
                .filter(module -> module.id.equals(selections.get(category().name())))
                .findFirst().orElse(null);
        reconcile();
    }

    List<FcModule> visible() {
        String[] tokens = query.toLowerCase(Locale.ROOT).split("\\s+");
        List<FcModule> result = new ArrayList<>();
        for (FcModule module : catalog.in(category())) {
            ModuleProfile.Info profile = ModuleProfile.of(module.module);
            if (filter == Filter.ENABLED && !module.enabled()) continue;
            if (filter == Filter.FAVORITES && !favorite(module)) continue;
            if (filter == Filter.NEW_IN_BETA && !profile.newInBeta()) continue;
            if (!matches(module, profile, tokens)) continue;
            result.add(module);
        }
        return result;
    }

    private static boolean matches(FcModule module, ModuleProfile.Info profile, String[] tokens) {
        String name = module.name.toLowerCase(Locale.ROOT);
        String description = module.description.toLowerCase(Locale.ROOT);
        String category = module.module.category().name().toLowerCase(Locale.ROOT);
        String tag = profile.tag().toLowerCase(Locale.ROOT);
        String writes = profile.writes().toLowerCase(Locale.ROOT);
        String status = profile.status().toLowerCase(Locale.ROOT);
        for (String token : tokens) {
            if (token.isEmpty()) continue;
            if (token.equals("new") || token.equals("new:true") || token.equals("new:yes")) {
                if (!profile.newInBeta()) return false;
                continue;
            }
            if (token.equals("new:false") || token.equals("new:no")) {
                if (profile.newInBeta()) return false;
                continue;
            }
            if (token.startsWith("cat:")) {
                if (!category.contains(token.substring(4))) return false;
                continue;
            }
            if (token.startsWith("tag:")) {
                if (!tag.contains(token.substring(4))) return false;
                continue;
            }
            if (!name.contains(token) && !description.contains(token) && !category.contains(token)
                    && !tag.contains(token) && !writes.contains(token) && !status.contains(token)) {
                return false;
            }
        }
        return true;
    }

    void filter(Filter next) {
        filter = next;
        reconcile();
    }

    void query(String next) {
        query = next;
        reconcile();
    }

    void select(FcModule module) {
        if (!visible().contains(module)) {
            return;
        }
        selected = module;
        selections.put(category().name(), module.id);
    }

    void step(int amount) {
        List<FcModule> list = visible();
        if (list.isEmpty()) {
            return;
        }
        int index = Math.clamp(list.indexOf(selected) + amount, 0, list.size() - 1);
        select(list.get(index));
    }

    void toggle() {
        if (selected != null) {
            selected.toggle();
        }
    }

    void reset() {
        if (selected != null) {
            selected.reset();
        }
    }

    long active() {
        return catalog.active();
    }

    void reconcile() {
        List<FcModule> list = visible();
        if (!list.contains(selected)) {
            selected = list.isEmpty() ? null : list.getFirst();
        }
        if (selected != null) {
            selections.put(category().name(), selected.id);
        }
    }

    /** Re-resolve the selection after the live registry has finished loading. */
    void refresh() {
        reconcile();
    }

    static float approach(float value, float target, double rate, double dt) {
        return (float) (target + (value - target) * Math.exp(-rate * Math.clamp(dt, 0, 0.1)));
    }
}

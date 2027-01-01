package dev.saturnclient.settings;

import java.util.List;
import java.util.function.Consumer;

public class ModeSetting extends Setting<String> implements ChoiceSetting {
    private final List<String> choices;
    private java.util.Map<String, String> retired = java.util.Map.of();
    private Consumer<String> onChanged = ignored -> { };

    public ModeSetting(String name, String defaultValue, String... choices) {
        super(name, defaultValue);
        this.choices = choices.length == 0 ? List.of(defaultValue) : List.of(choices);
        if (!this.choices.contains(defaultValue)) {
            set(this.choices.getFirst());
        }
        defaultTo(get());
    }

    public ModeSetting onChanged(Consumer<String> listener) {
        onChanged = listener;
        return this;
    }

    /** A choice that is no longer offered; configs that still hold it get {@code current} instead. */
    public ModeSetting retired(String old, String current) {
        var all = new java.util.HashMap<>(retired);
        all.put(old, current);
        retired = java.util.Map.copyOf(all);
        return this;
    }

    /** True for a choice on offer and for one that older configs may hold. */
    public boolean accepts(String choice) {
        return choices.contains(choice) || retired.containsKey(choice);
    }

    @Override
    public List<String> choices() {
        return choices;
    }

    @Override
    public String selectedChoice() {
        return get();
    }

    @Override
    public void selectChoice(String wanted) {
        String choice = retired.getOrDefault(wanted, wanted);
        if (choices.contains(choice) && !choice.equals(get())) {
            set(choice);
            onChanged.accept(choice);
        }
    }

    /** Goes through selectChoice so change listeners hear about the reset. */
    @Override
    public void reset() {
        selectChoice(defaultValue());
    }

    @Override
    public void cycle() {
        int nextIndex = (choices.indexOf(get()) + 1) % choices.size();
        selectChoice(choices.get(nextIndex));
    }

    @Override
    public String displayValue() {
        return get();
    }
}

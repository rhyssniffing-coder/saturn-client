package dev.saturnclient.settings;

import java.util.function.BooleanSupplier;

public abstract class Setting<T> {
    private final String name;
    private String label;
    private T value;
    private T defaultValue;
    private BooleanSupplier visibility = () -> true;

    protected Setting(String name, T defaultValue) {
        this.name = name;
        this.value = defaultValue;
        this.defaultValue = defaultValue;
    }

    public String name() {
        return name;
    }

    /** The name as shown in menus. {@link #name()} stays as it is, because configs are saved under it. */
    public String label() {
        if (label == null) label = SettingLabels.of(name());
        return label;
    }

    /** Shows another name than the saved one. */
    public Setting<T> labelled(String shown) {
        label = shown;
        return this;
    }

    public T get() {
        return value;
    }

    protected void set(T value) {
        this.value = value;
    }

    public Setting<T> visibleWhen(BooleanSupplier visibility) {
        this.visibility = visibility;
        return this;
    }

    public Setting<T> visibleAlsoWhen(BooleanSupplier extra) {
        BooleanSupplier current = visibility;
        visibility = () -> extra.getAsBoolean() && current.getAsBoolean();
        return this;
    }

    public boolean isVisible() {
        return visibility.getAsBoolean();
    }

    protected void defaultTo(T value) {
        defaultValue = value;
    }

    protected T defaultValue() {
        return defaultValue;
    }

    /** True while the value matches the one the setting was created with. */
    public boolean isDefault() {
        return java.util.Objects.equals(value, defaultValue);
    }

    public void reset() {
        set(defaultValue);
    }

    public abstract void cycle();

    public abstract String displayValue();
}

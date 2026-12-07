package dev.saturnclient.settings;

public class StringSetting extends Setting<String> {
    public StringSetting(String name, String defaultValue) {
        super(name, defaultValue);
    }

    public void setValue(String value) {
        set(value == null ? "" : value);
    }

    @Override
    public void cycle() {
    }

    @Override
    public String displayValue() {
        return get();
    }
}

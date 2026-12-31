package dev.saturnclient.audio;

/** The sets of menu sounds a player can give a theme. */
public enum MenuSounds {
    SATURN("Saturn", "saturn"), FELT("Felt", "felt"), CRYSTAL("Crystal", "crystal"), ARCADE("Arcade", "arcade"),
    KEYBOARD("Keyboard", "keyboard"), BUBBLES("Bubbles", "bubbles"), SILENT("Silent", "silent");

    public final String title;
    /** Folder of its files, and its name in saved and shared themes. */
    public final String key;

    MenuSounds(String title, String key) {
        this.title = title;
        this.key = key;
    }
}

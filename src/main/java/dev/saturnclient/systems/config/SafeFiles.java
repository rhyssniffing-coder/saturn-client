package dev.saturnclient.systems.config;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;

/** File handling shared by everything Saturn keeps on disk. */
public final class SafeFiles {
    private static final Logger LOGGER = LoggerFactory.getLogger(SafeFiles.class);
    private static final DateTimeFormatter STAMP = DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss-SSS");

    /** Writes through a temporary file, so a crash mid-save never leaves a half-written target. */
    public static void write(Path target, String content) throws IOException {
        Files.createDirectories(target.getParent());
        Path temporary = Files.createTempFile(target.getParent(), ".saving-", ".tmp");
        try {
            Files.writeString(temporary, content);
            try {
                Files.move(temporary, target, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
            } catch (AtomicMoveNotSupportedException ignored) {
                Files.move(temporary, target, StandardCopyOption.REPLACE_EXISTING);
            }
        } finally {
            Files.deleteIfExists(temporary);
        }
    }

    /**
     * Copies a file that could not be read fully next to itself, so the next save cannot destroy
     * what was in it. Never throws: a failed copy must not stop the caller.
     */
    public static void keepUnreadable(Path source) {
        if (!Files.isRegularFile(source, LinkOption.NOFOLLOW_LINKS)) return;
        Path copy = source.resolveSibling(source.getFileName() + ".unreadable-" + LocalDateTime.now().format(STAMP));
        try {
            Files.copy(source, copy);
            LOGGER.warn("Kept a copy of {} as {}", source.getFileName(), copy.getFileName());
        } catch (IOException error) {
            LOGGER.error("Could not keep a copy of {}", source.getFileName(), error);
        }
    }

    private SafeFiles() {
    }
}

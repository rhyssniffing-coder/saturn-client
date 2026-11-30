package dev.saturnclient.systems.beta;

import dev.saturnclient.SaturnClient;
import dev.saturnclient.systems.modules.Module;

import net.fabricmc.loader.api.FabricLoader;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;

/**
 * Local-only beta feedback. Reports are written under the game directory;
 * nothing is uploaded and no account token is read.
 */
public final class FeedbackReporter {
    private static final DateTimeFormatter STAMP = DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss");

    public static Path directory() {
        return FabricLoader.getInstance().getGameDir().resolve("Saturn Client").resolve("feedback");
    }

    /** Writes a plain-text report and returns its path for the status line. */
    public static Path write(String subject, String details) throws IOException {
        String safeSubject = clamp(subject, 80);
        String safeDetails = clamp(details, 2000);
        Path folder = directory();
        Files.createDirectories(folder);
        String file = "feedback-" + LocalDateTime.now().format(STAMP) + ".txt";
        Path target = folder.resolve(file);
        int suffix = 1;
        while (Files.exists(target)) {
            target = folder.resolve("feedback-" + LocalDateTime.now().format(STAMP) + "-" + suffix++ + ".txt");
        }
        StringBuilder report = new StringBuilder();
        report.append("Saturn Client beta feedback (local only)\n");
        report.append("Build: ").append(BetaBuildInfo.footerLine()).append('\n');
        report.append("SHA-256: ").append(BetaBuildInfo.sha256()).append('\n');
        report.append("Created: ").append(LocalDateTime.now()).append('\n');
        report.append("Subject: ").append(redact(safeSubject)).append("\n\n");
        report.append("Details:\n").append(redact(safeDetails)).append("\n\n");
        report.append(diagnostics());
        Files.writeString(target, report.toString());
        return target;
    }

    /** Diagnostics with paths and usernames removed, safe to paste into chat. */
    public static String diagnostics() {
        List<String> enabled = new ArrayList<>();
        int total = 0;
        for (Module module : SaturnClient.MODULES.modules()) {
            total++;
            if (module.isEnabled()) enabled.add(module.name());
        }
        StringBuilder text = new StringBuilder();
        text.append("Saturn Client beta diagnostics (redacted)\n");
        text.append("Build: ").append(BetaBuildInfo.footerLine()).append('\n');
        text.append("SHA-256: ").append(BetaBuildInfo.sha256()).append('\n');
        text.append("Java: ").append(System.getProperty("java.version", "unknown"))
                .append(" / ").append(System.getProperty("java.vendor", "unknown")).append('\n');
        text.append("OS: ").append(System.getProperty("os.name", "unknown"))
                .append(' ').append(System.getProperty("os.version", "")).append('\n');
        text.append("Game dir: <gameDir>\n");
        text.append("Modules: ").append(enabled.size()).append(" enabled / ").append(total).append(" total\n");
        text.append("Enabled: ").append(String.join(", ", enabled)).append('\n');
        text.append("Reports: ").append(redact(directory().toString())).append('\n');
        text.append("No telemetry. No bypass claim. Paths and usernames redacted.");
        return redact(text.toString());
    }

    public static String redact(String input) {
        if (input == null || input.isEmpty()) return "";
        String result = input;
        result = replaceAllIgnore(result, directory().toString(), "<feedbackDir>");
        result = replaceAllIgnore(result, FabricLoader.getInstance().getGameDir().toString(), "<gameDir>");
        result = replaceAllIgnore(result, System.getProperty("user.home"), "<home>");
        String user = System.getProperty("user.name", "");
        if (user.length() >= 3) result = replaceAllIgnore(result, user, "<user>");
        result = result.replaceAll("(?i)[A-Za-z]:\\\\Users\\\\[^\\\\/\\s]+", "<home>");
        result = result.replaceAll("(?i)/(?:home|Users)/[^/\\s]+", "<home>");
        return result;
    }

    private static String clamp(String value, int limit) {
        if (value == null) return "";
        String cleaned = value.replace('\r', ' ').replace('\n', ' ').strip();
        return cleaned.length() <= limit ? cleaned : cleaned.substring(0, limit);
    }

    private static String replaceAllIgnore(String source, String target, String replacement) {
        if (target == null || target.isBlank()) return source;
        String quoted = java.util.regex.Pattern.quote(target);
        return source.replaceAll("(?i)" + quoted, replacement);
    }

    private FeedbackReporter() {
    }
}

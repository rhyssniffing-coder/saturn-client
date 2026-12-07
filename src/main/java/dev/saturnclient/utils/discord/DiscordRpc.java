package dev.saturnclient.utils.discord;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.io.RandomAccessFile;
import java.nio.charset.StandardCharsets;
import java.util.UUID;

/**
 * Minimal Discord rich-presence IPC client: speaks the named-pipe protocol
 * (op/length-framed JSON) directly, no external libraries. Presence updates are
 * pushed by {@code DiscordRpcModule}; reconnects happen automatically in a
 * daemon thread.
 */
public final class DiscordRpc {
    private static final Logger LOGGER = LoggerFactory.getLogger(DiscordRpc.class);
    private static final int OP_HANDSHAKE = 0;
    private static final int OP_ACTIVITY = 1;
    private static final int OP_HEARTBEAT = 3;

    private static final Object LOCK = new Object();
    private static Thread thread;
    private static String clientId = "";
    private static String details = "";
    private static String state = "";
    private static long startTimestamp;
    private static volatile long lastChange;
    private static volatile long lastActivitySent;
    private static volatile boolean reconnectRequested;

    private DiscordRpc() {
    }

    /** Pushes presence; no-op when nothing changed. Pass a blank client id to clear. */
    public static void update(String newClientId, String newDetails, String newState, long newStart) {
        synchronized (LOCK) {
            if (newClientId == null || newClientId.isBlank()) {
                // Clearing: blank out the payload so the running thread pushes an
                // empty activity. The client id is kept - the SET_ACTIVITY frame
                // needs no id and the handshake already bound the pipe.
                boolean hadPresence = !details.isBlank() || !state.isBlank() || startTimestamp != 0;
                details = "";
                state = "";
                startTimestamp = 0;
                if (hadPresence) {
                    lastChange = System.currentTimeMillis();
                }
                if (clientId.isBlank()) {
                    return; // never connected; nothing to clear
                }
            } else {
                boolean idChanged = !newClientId.equals(clientId);
                boolean same = !idChanged && newDetails.equals(details) && newStart == startTimestamp;
                if (idChanged) {
                    reconnectRequested = true; // a new app id needs a fresh handshake
                }
                clientId = newClientId;
                details = newDetails == null ? "" : newDetails;
                state = newState == null ? "" : newState;
                startTimestamp = newStart;
                if (!same) {
                    lastChange = System.currentTimeMillis();
                }
            }
            if (thread == null || !thread.isAlive()) {
                thread = new Thread(DiscordRpc::loop, "Saturn Client discord rpc");
                thread.setDaemon(true);
                thread.start();
            }
        }
    }

    private static void loop() {
        RandomAccessFile pipe = null;
        long lastBeat = 0;
        while (true) {
            try {
                long now = System.currentTimeMillis();
                if (pipe != null && reconnectRequested) {
                    shutdownPipe();
                    pipe = null;
                    reconnectRequested = false;
                }
                if (pipe == null) {
                    pipe = connect();
                    handshake(pipe);
                    send(pipe, OP_ACTIVITY, activityPayload());
                    lastActivitySent = now;
                    lastBeat = now;
                }
                Thread.sleep(1000);
                now = System.currentTimeMillis();
                if (now - lastBeat >= 15_000) {
                    send(pipe, OP_HEARTBEAT, "{}");
                    lastBeat = now;
                }
                // Discord rate-limits SET_ACTIVITY (about one per 15s sustained);
                // pushing every second gets later updates silently dropped. Only
                // send when the presence actually changed, plus a 15s keepalive.
                boolean dirty = lastChange > lastActivitySent && now - lastChange >= 500;
                if (dirty || now - lastActivitySent >= 15_000) {
                    String snapshot;
                    synchronized (LOCK) {
                        snapshot = activityPayload();
                    }
                    send(pipe, OP_ACTIVITY, snapshot);
                    lastActivitySent = now;
                }
                drain(pipe);
            } catch (InterruptedException ignored) {
                shutdownPipe();
                return;
            } catch (Exception error) {
                shutdownPipe();
                pipe = null;
                try {
                    Thread.sleep(10_000);
                } catch (InterruptedException ignored) {
                    return;
                }
            }
        }
    }

    private static RandomAccessFile connect() throws IOException {
        for (int i = 0; i < 10; i++) {
            try {
                return new RandomAccessFile("\\\\.\\pipe\\discord-ipc-" + i, "rw");
            } catch (Exception ignored) {
            }
        }
        throw new IOException("Discord IPC pipe not found (is Discord running?)");
    }

    private static void handshake(RandomAccessFile pipe) throws IOException {
        send(pipe, OP_HANDSHAKE, "{\"v\":1,\"client_id\":\"" + clientId + "\",\"nonce\":\""
                + UUID.randomUUID() + "\"}");
        drain(pipe);
    }

    private static String activityPayload() {
        StringBuilder activity = new StringBuilder("{");
        boolean first = true;
        if (!details.isBlank()) {
            activity.append("\"details\":\"").append(escape(details)).append("\"");
            first = false;
        }
        if (!state.isBlank()) {
            if (!first) activity.append(",");
            activity.append("\"state\":\"").append(escape(state)).append("\"");
            first = false;
        }
        if (startTimestamp > 0) {
            if (!first) activity.append(",");
            activity.append("\"timestamps\":{\"start\":").append(startTimestamp).append("}");
        }
        activity.append("}");
        return "{\"cmd\":\"SET_ACTIVITY\",\"args\":{\"pid\":" + ProcessHandle.current().pid()
                + ",\"activity\":" + activity + "},\"nonce\":\"" + UUID.randomUUID() + "\"}";
    }

    private static String escape(String value) {
        StringBuilder out = new StringBuilder(value.length() + 8);
        for (char c : value.toCharArray()) {
            switch (c) {
                case '"' -> out.append("\\\"");
                case '\\' -> out.append("\\\\");
                case '\n' -> out.append("\\n");
                case '\r' -> out.append("\\r");
                case '\t' -> out.append("\\t");
                default -> {
                    if (c < 0x20) out.append(' ');
                    else out.append(c);
                }
            }
        }
        return out.toString();
    }

    private static void send(RandomAccessFile pipe, int op, String payload) throws IOException {
        byte[] body = payload.getBytes(StandardCharsets.UTF_8);
        pipe.writeInt(Integer.reverseBytes(op));
        pipe.writeInt(Integer.reverseBytes(body.length));
        pipe.write(body);
    }

    /** Discards pending frames so the pipe buffer never fills. */
    private static void drain(RandomAccessFile pipe) throws IOException {
        long pointer = pipe.getFilePointer();
        long length = pipe.length();
        if (length > pointer) {
            pipe.seek(length);
        }
    }

    private static void shutdownPipe() {
        // Pipes close with the RandomAccessFile reference going out of scope in the loop.
    }
}

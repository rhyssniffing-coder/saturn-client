package dev.saturnclient.utils.discord;

import java.nio.ByteOrder;
import java.nio.ByteBuffer;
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
    private static final int OP_CLOSE = 2;
    private static final int OP_PING = 3;
    private static final int OP_PONG = 4;
    private static final int MAX_FRAME = 1 << 20;
    /** Discord allows roughly five updates every 20 seconds. */
    private static final long MIN_SEND_INTERVAL = 4_000;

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
                boolean same = !idChanged && java.util.Objects.requireNonNullElse(newDetails, "").equals(details)
                        && java.util.Objects.requireNonNullElse(newState, "").equals(state) && newStart == startTimestamp;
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
        while (true) {
            try {
                long now = System.currentTimeMillis();
                if (pipe != null && reconnectRequested) {
                    shutdownPipe(pipe);
                    pipe = null;
                }
                if (pipe == null) {
                    pipe = connect();
                    reconnectRequested = false;
                    handshake(pipe);
                    sendActivity(pipe);
                }
                Thread.sleep(1000);
                now = System.currentTimeMillis();
                // Discord rate-limits SET_ACTIVITY (about one per 15s sustained);
                // pushing every second gets later updates silently dropped. Only
                // send when the presence actually changed, plus a 15s keepalive.
                boolean dirty = lastChange > lastActivitySent && now - lastChange >= 500
                        && now - lastActivitySent >= MIN_SEND_INTERVAL;
                if (dirty || now - lastActivitySent >= 15_000) {
                    sendActivity(pipe);
                }
                readFrames(pipe);
            } catch (InterruptedException ignored) {
                shutdownPipe(pipe);
                return;
            } catch (Exception error) {
                LOGGER.debug("Discord connection lost", error);
                shutdownPipe(pipe);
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

    private static void sendActivity(RandomAccessFile pipe) throws IOException {
        String snapshot;
        synchronized (LOCK) {
            snapshot = activityPayload();
            lastActivitySent = System.currentTimeMillis();
        }
        send(pipe, OP_ACTIVITY, snapshot);
    }

    /** Discord ignores activity sent before it has answered the handshake. */
    private static void handshake(RandomAccessFile pipe) throws IOException, InterruptedException {
        String id;
        synchronized (LOCK) {
            id = clientId;
        }
        send(pipe, OP_HANDSHAKE, "{\"v\":1,\"client_id\":\"" + escape(id) + "\"}");
        for (int waited = 0; waited < 5_000; waited += 50) {
            if (readFrames(pipe)) return;
            Thread.sleep(50);
        }
        throw new IOException("Discord did not answer the handshake");
    }

    private static String activityPayload() {
        if (details.isBlank() && state.isBlank() && startTimestamp <= 0) return activityFrame("null");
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
        return activityFrame(activity.toString());
    }

    private static String activityFrame(String activity) {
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
        // One write per frame, so Discord never sees half a header.
        pipe.write(ByteBuffer.allocate(8 + body.length).order(ByteOrder.LITTLE_ENDIAN)
                .putInt(op).putInt(body.length).put(body).array());
    }

    /** Reads every waiting frame, answers pings and reports whether anything arrived. */
    private static boolean readFrames(RandomAccessFile pipe) throws IOException {
        boolean received = false;
        while (pipe.length() > 0) {
            int op = Integer.reverseBytes(pipe.readInt());
            int length = Integer.reverseBytes(pipe.readInt());
            if (length < 0 || length > MAX_FRAME) throw new IOException("Bad Discord frame length " + length);
            byte[] body = new byte[length];
            pipe.readFully(body);
            String text = new String(body, StandardCharsets.UTF_8);
            if (op == OP_CLOSE) throw new IOException("Discord closed the connection: " + text);
            if (op == OP_PING) send(pipe, OP_PONG, text);
            received = true;
        }
        return received;
    }

    private static void shutdownPipe(RandomAccessFile pipe) {
        if (pipe == null) return;
        try {
            pipe.close();
        } catch (IOException ignored) {
        }
    }
}

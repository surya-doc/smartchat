package com.smartchat.smartchat.assistant;

import java.util.function.Consumer;
import java.util.function.LongSupplier;

/**
 * Models produce a few characters at a time. Sending each piece as its own WebSocket message
 * would mean hundreds of tiny frames per answer, so pieces are collected and sent at most every
 * 80 ms (or once 400 characters are waiting). The first piece goes out at once, so the answer
 * starts appearing without delay.
 */
public class StreamBatcher {

    static final long INTERVAL_MS = 80;
    static final int MAX_BUFFERED = 400;

    private final Consumer<String> sink;
    private final LongSupplier clock;
    private final StringBuilder buffer = new StringBuilder();
    private long lastSent = Long.MIN_VALUE;

    public StreamBatcher(Consumer<String> sink) {
        this(sink, System::currentTimeMillis);
    }

    StreamBatcher(Consumer<String> sink, LongSupplier clock) {
        this.sink = sink;
        this.clock = clock;
    }

    public void add(String piece) {
        buffer.append(piece);
        long now = clock.getAsLong();
        if (lastSent == Long.MIN_VALUE || now - lastSent >= INTERVAL_MS || buffer.length() >= MAX_BUFFERED) {
            send(now);
        }
    }

    /** Sends whatever is still waiting. */
    public void flush() {
        send(clock.getAsLong());
    }

    private void send(long now) {
        if (buffer.isEmpty()) {
            return;
        }
        sink.accept(buffer.toString());
        buffer.setLength(0);
        lastSent = now;
    }
}

package com.smartchat.smartchat.assistant;

import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicLong;

import static org.assertj.core.api.Assertions.assertThat;

class StreamBatcherTest {

    private final List<String> sent = new ArrayList<>();
    private final AtomicLong now = new AtomicLong(1_000);
    private final StreamBatcher batcher = new StreamBatcher(sent::add, now::get);

    @Test
    void theFirstPieceGoesOutAtOnceThenPiecesAreBatched() {
        batcher.add("Hel");
        batcher.add("lo");
        batcher.add(" wor");
        now.addAndGet(StreamBatcher.INTERVAL_MS);
        batcher.add("ld");

        assertThat(sent).containsExactly("Hel", "lo wor" + "ld");
    }

    @Test
    void sendsEarlyWhenALotIsWaiting() {
        batcher.add("x");
        batcher.add("y".repeat(StreamBatcher.MAX_BUFFERED));

        assertThat(sent).hasSize(2);
    }

    @Test
    void flushSendsTheRestOnce() {
        batcher.add("a");
        batcher.add("b");
        batcher.flush();
        batcher.flush();

        assertThat(sent).containsExactly("a", "b");
    }
}

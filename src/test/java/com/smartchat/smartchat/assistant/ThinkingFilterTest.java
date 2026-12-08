package com.smartchat.smartchat.assistant;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class ThinkingFilterTest {

    private static String run(List<String> pieces) {
        ThinkingFilter filter = new ThinkingFilter();
        StringBuilder out = new StringBuilder();
        pieces.forEach(piece -> out.append(filter.accept(piece)));
        return out.append(filter.finish()).toString();
    }

    @Test
    void passesNormalTextThrough() {
        assertThat(run(List.of("Hello ", "there", "!"))).isEqualTo("Hello there!");
    }

    @Test
    void dropsTheThinkingBlock() {
        assertThat(run(List.of("<think>The user wants a joke.</think>\n\nWhy did..."))).isEqualTo("\n\nWhy did...");
    }

    @Test
    void handlesTagsSplitAcrossPieces() {
        assertThat(run(List.of("<thi", "nk>secret plan</th", "ink>Answer: 4"))).isEqualTo("Answer: 4");
    }

    @Test
    void releasesTextThatOnlyLookedLikeATag() {
        assertThat(run(List.of("Use <thi", "s> tag"))).isEqualTo("Use <this> tag");
        assertThat(run(List.of("a <"))).isEqualTo("a <");
    }

    @Test
    void hidesAnUnfinishedThinkingBlock() {
        assertThat(run(List.of("<think>still thinking when the stream ended"))).isEmpty();
    }

    @Test
    void streamsVisibleTextWithoutWaitingForTheEnd() {
        ThinkingFilter filter = new ThinkingFilter();
        assertThat(filter.accept("Hello")).isEqualTo("Hello");
        assertThat(filter.accept(" world <")).isEqualTo(" world "); // "<" might start a tag
        assertThat(filter.accept("3")).isEqualTo("<3");
    }
}

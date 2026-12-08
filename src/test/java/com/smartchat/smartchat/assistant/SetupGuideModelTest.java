package com.smartchat.smartchat.assistant;

import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class SetupGuideModelTest {

    @Test
    void explainsHowToConnectAFreeModelAndStreamsLikeARealOne() {
        SetupGuideModel model = new SetupGuideModel();
        List<String> pieces = new ArrayList<>();

        ModelReply reply = model.reply(List.of(ChatTurn.user("hi")), pieces::add);

        assertThat(model.connected()).isFalse();
        assertThat(pieces).hasSizeGreaterThan(10);
        assertThat(String.join("", pieces)).isEqualTo(reply.text());
        assertThat(reply.text()).contains("ASSISTANT_BASE_URL").contains("Groq").contains("Ollama");
    }
}

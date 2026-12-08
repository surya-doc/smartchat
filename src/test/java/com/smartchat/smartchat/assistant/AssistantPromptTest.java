package com.smartchat.smartchat.assistant;

import com.smartchat.smartchat.assistant.AssistantPrompt.Command;
import com.smartchat.smartchat.assistant.AssistantPrompt.HistoryMessage;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class AssistantPromptTest {

    private static HistoryMessage user(String text) {
        return new HistoryMessage(false, text);
    }

    private static HistoryMessage bot(String text) {
        return new HistoryMessage(true, text);
    }

    private static List<String> texts(List<ChatTurn> turns) {
        return turns.stream().map(turn -> turn.role().apiName() + ": " + turn.content()).toList();
    }

    @Test
    void startsWithTheSystemPromptThenTheConversationInOrder() {
        List<ChatTurn> turns = AssistantPrompt.build("SYS", List.of(user("hi"), bot("hello!"), user("2+2?")), 10_000);

        assertThat(texts(turns)).containsExactly("system: SYS", "user: hi", "assistant: hello!", "user: 2+2?");
    }

    @Test
    void forgetsEverythingBeforeTheLastClear() {
        List<ChatTurn> turns = AssistantPrompt.build("SYS",
                List.of(user("old question"), bot("old answer"), user("/clear"), bot("Okay, fresh start!"), user("new question")),
                10_000);

        assertThat(texts(turns)).containsExactly("system: SYS", "user: new question");
    }

    @Test
    void leavesOutHelpAndItsReply() {
        List<ChatTurn> turns = AssistantPrompt.build("SYS",
                List.of(user("hi"), bot("hello"), user("/help"), bot("**What I can do**..."), user("thanks")), 10_000);

        assertThat(texts(turns)).containsExactly("system: SYS", "user: hi", "assistant: hello", "user: thanks");
    }

    @Test
    void dropsTheOldestMessagesToFitAndNeverStartsWithTheAssistant() {
        List<ChatTurn> turns = AssistantPrompt.build("SYS",
                List.of(user("a".repeat(50)), bot("b".repeat(50)), user("c".repeat(50))), 120);

        // Dropping the first user turn leaves the bot first, which is dropped too.
        assertThat(texts(turns)).containsExactly("system: SYS", "user: " + "c".repeat(50));
    }

    @Test
    void cutsAQuestionThatIsTooLongOnItsOwn() {
        List<ChatTurn> turns = AssistantPrompt.build("SYS", List.of(user("x".repeat(500))), 100);

        assertThat(turns.get(1).content()).startsWith("x".repeat(100)).contains("cut because it was too long");
    }

    @Test
    void recognisesCommands() {
        assertThat(Command.of(" /CLEAR ")).isEqualTo(Command.CLEAR);
        assertThat(Command.of("/new")).isEqualTo(Command.CLEAR);
        assertThat(Command.of("/help")).isEqualTo(Command.HELP);
        assertThat(Command.of("/clear the table please")).isEqualTo(Command.NONE);
        assertThat(Command.of(null)).isEqualTo(Command.NONE);
    }

    @Test
    void theSystemPromptNamesTheBotTheUserAndTheDate() {
        assertThat(AssistantPrompt.systemPrompt("smartbot", "asha", "2026-12-07"))
                .contains("You are smartbot").contains("private chat with asha").contains("2026-12-07");
    }
}

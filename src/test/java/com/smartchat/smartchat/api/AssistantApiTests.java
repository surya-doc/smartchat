package com.smartchat.smartchat.api;

import com.jayway.jsonpath.JsonPath;
import com.smartchat.smartchat.IntegrationTestBase;
import com.smartchat.smartchat.assistant.AssistantModelException;
import com.smartchat.smartchat.assistant.AssistantReply;
import com.smartchat.smartchat.assistant.AssistantReplyRepository;
import com.smartchat.smartchat.assistant.AssistantRequestEvent;
import com.smartchat.smartchat.assistant.AssistantService;
import com.smartchat.smartchat.assistant.ChatTurn;
import com.smartchat.smartchat.assistant.ModelReply;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockMultipartFile;

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.function.Consumer;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Asking SmartBot: DM -> outbox -> Kafka -> answer -> DM back. The model is a mock (no AI service
 * is called); everything else is real.
 */
class AssistantApiTests extends IntegrationTestBase {

    private static final Duration TIMEOUT = Duration.ofSeconds(30);

    @Autowired
    private AssistantReplyRepository replies;

    @Autowired
    private AssistantService assistantService;

    @BeforeEach
    void connectedModel() {
        when(assistantModel.connected()).thenReturn(true);
        when(assistantModel.displayName()).thenReturn("test-model (localhost)");
    }

    /**
     * doAnswer().when() rather than when().thenAnswer(): the latter calls reply() while stubbing,
     * which runs any earlier stub (with a null callback) when a test sets a second answer.
     */
    @SuppressWarnings("unchecked")
    private void modelAnswers(String text) {
        doAnswer(invocation -> {
            Consumer<String> onText = invocation.getArgument(1);
            onText.accept(text);
            return new ModelReply(text, 12, 3);
        }).when(assistantModel).reply(anyList(), any());
    }

    @Test
    void theAssistantIsDescribedWithTodaysAllowance() throws Exception {
        TestUser alice = registerUser();

        mockMvc.perform(get("/api/assistant").header(HttpHeaders.AUTHORIZATION, alice.bearer()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.botUsername").value("smartbot"))
                .andExpect(jsonPath("$.connected").value(true))
                .andExpect(jsonPath("$.model").value("test-model (localhost)"))
                .andExpect(jsonPath("$.dailyLimit").value(3))
                .andExpect(jsonPath("$.usedToday").value(0));
    }

    @Test
    void aQuestionGetsAnAnswerAsADirectMessage() throws Exception {
        TestUser alice = registerUser();
        long botId = botId(alice);
        modelAnswers("2 + 2 = **4**");

        long questionId = ask(alice, botId, "What is 2+2?");

        String reply = awaitReply(alice, botId, questionId);
        assertThat(JsonPath.<String>read(reply, "$.content")).isEqualTo("2 + 2 = **4**");
        assertThat(JsonPath.<Boolean>read(reply, "$.senderBot")).isTrue();

        AssistantReply logged = replies.findById(questionId).orElseThrow();
        assertThat(logged.getStatus()).isEqualTo(AssistantReply.Status.ANSWERED);
        assertThat(logged.getPromptTokens()).isEqualTo(12);
        assertThat(logged.getModel()).isEqualTo("test-model (localhost)");

        mockMvc.perform(get("/api/assistant").header(HttpHeaders.AUTHORIZATION, alice.bearer()))
                .andExpect(jsonPath("$.usedToday").value(1));
    }

    @Test
    @SuppressWarnings("unchecked")
    void theConversationSoFarIsSentAsContext() throws Exception {
        TestUser alice = registerUser();
        long botId = botId(alice);
        modelAnswers("Nice to meet you, Asha!");
        long first = ask(alice, botId, "My name is Asha.");
        awaitReply(alice, botId, first);

        modelAnswers("Your name is Asha.");
        long second = ask(alice, botId, "What's my name?");
        awaitReply(alice, botId, second);

        ArgumentCaptor<List<ChatTurn>> conversations = ArgumentCaptor.forClass(List.class);
        verify(assistantModel, times(2)).reply(conversations.capture(), any());
        List<ChatTurn> last = conversations.getAllValues().get(1);
        assertThat(last).extracting(ChatTurn::role).containsExactly(
                ChatTurn.Role.SYSTEM, ChatTurn.Role.USER, ChatTurn.Role.ASSISTANT, ChatTurn.Role.USER);
        assertThat(last.get(1).content()).isEqualTo("My name is Asha.");
        assertThat(last.get(2).content()).isEqualTo("Nice to meet you, Asha!");
        assertThat(last.get(3).content()).isEqualTo("What's my name?");
    }

    @Test
    @SuppressWarnings("unchecked")
    void anAttachedTextFileIsReadToTheModel() throws Exception {
        TestUser alice = registerUser();
        long botId = botId(alice);
        modelAnswers("It's a shopping list.");
        long fileId = upload(alice, "list.txt", "milk\neggs\nbread\n");

        String sent = mockMvc.perform(post("/api/dm")
                        .header(HttpHeaders.AUTHORIZATION, alice.bearer())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"receiverId\": %d, \"content\": \"What is this?\", \"attachmentId\": %d}".formatted(botId, fileId)))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        awaitReply(alice, botId, ((Number) JsonPath.read(sent, "$.id")).longValue());

        ArgumentCaptor<List<ChatTurn>> conversation = ArgumentCaptor.forClass(List.class);
        verify(assistantModel).reply(conversation.capture(), any());
        String question = conversation.getValue().get(conversation.getValue().size() - 1).content();
        assertThat(question).startsWith("What is this?").contains("list.txt").contains("milk\neggs\nbread");
    }

    @Test
    void clearIsAnsweredWithoutTheModelAndDoesntCount() throws Exception {
        TestUser alice = registerUser();
        long botId = botId(alice);

        long questionId = ask(alice, botId, "/clear");

        String reply = awaitReply(alice, botId, questionId);
        assertThat(JsonPath.<String>read(reply, "$.content")).contains("fresh start");
        verify(assistantModel, never()).reply(anyList(), any());
        assertThat(replies.findById(questionId).orElseThrow().getStatus()).isEqualTo(AssistantReply.Status.COMMAND);
        mockMvc.perform(get("/api/assistant").header(HttpHeaders.AUTHORIZATION, alice.bearer()))
                .andExpect(jsonPath("$.usedToday").value(0));
    }

    @Test
    void theDailyLimitStopsFurtherQuestions() throws Exception {
        TestUser alice = registerUser();
        long botId = botId(alice);
        modelAnswers("ok");

        for (int i = 1; i <= 3; i++) {
            ask(alice, botId, "Question " + i);
        }
        mockMvc.perform(post("/api/dm")
                        .header(HttpHeaders.AUTHORIZATION, alice.bearer())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"receiverId\": %d, \"content\": \"One more\"}".formatted(botId)))
                .andExpect(status().isTooManyRequests())
                .andExpect(jsonPath("$.detail").value(org.hamcrest.Matchers.containsString("all 3 of today's questions")));

        // Let the three answers finish, so none is still being written when the next test starts.
        await().atMost(TIMEOUT).pollInterval(Duration.ofMillis(200)).until(() -> {
            String json = mockMvc.perform(get("/api/dm/{id}", botId).header(HttpHeaders.AUTHORIZATION, alice.bearer()))
                    .andReturn().getResponse().getContentAsString();
            return JsonPath.<List<Object>>read(json, "$[?(@.senderBot == true)]").size() == 3;
        });
    }

    @Test
    void aModelFailureIsAnsweredWithAnApology() throws Exception {
        TestUser alice = registerUser();
        long botId = botId(alice);
        doThrow(new AssistantModelException("I've hit my AI service's free usage limit for now.", "HTTP 429"))
                .when(assistantModel).reply(anyList(), any());

        long questionId = ask(alice, botId, "Tell me a joke");

        String reply = awaitReply(alice, botId, questionId);
        assertThat(JsonPath.<String>read(reply, "$.content")).contains("free usage limit");
        AssistantReply logged = replies.findById(questionId).orElseThrow();
        assertThat(logged.getStatus()).isEqualTo(AssistantReply.Status.FAILED);
        assertThat(logged.getError()).isEqualTo("HTTP 429");
    }

    @Test
    void aRedeliveredQuestionIsAnsweredOnlyOnce() throws Exception {
        TestUser alice = registerUser();
        long botId = botId(alice);
        modelAnswers("Once.");
        long questionId = ask(alice, botId, "Say it once");
        awaitReply(alice, botId, questionId);

        // Kafka delivers at least once: simulate the same event arriving again.
        assistantService.answer(new AssistantRequestEvent("dup", questionId, userId(alice), Instant.now()));

        String conversation = mockMvc.perform(get("/api/dm/{id}", botId).header(HttpHeaders.AUTHORIZATION, alice.bearer()))
                .andReturn().getResponse().getContentAsString();
        assertThat(JsonPath.<List<Object>>read(conversation, "$[?(@.senderBot == true)]")).hasSize(1);
    }

    // ---------- helpers ----------

    private long botId(TestUser user) throws Exception {
        String json = mockMvc.perform(get("/api/assistant").header(HttpHeaders.AUTHORIZATION, user.bearer()))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        return ((Number) JsonPath.read(json, "$.botUserId")).longValue();
    }

    private long ask(TestUser user, long botId, String question) throws Exception {
        String json = mockMvc.perform(post("/api/dm")
                        .header(HttpHeaders.AUTHORIZATION, user.bearer())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"receiverId\": %d, \"content\": \"%s\"}".formatted(botId, question)))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        return ((Number) JsonPath.read(json, "$.id")).longValue();
    }

    /** Waits until the bot has replied after {@code questionId}; returns that reply. */
    private String awaitReply(TestUser user, long botId, long questionId) {
        String[] reply = new String[1];
        await().atMost(TIMEOUT).pollInterval(Duration.ofMillis(200)).until(() -> {
            String json = mockMvc.perform(get("/api/dm/{id}", botId).header(HttpHeaders.AUTHORIZATION, user.bearer()))
                    .andExpect(status().isOk())
                    .andReturn().getResponse().getContentAsString();
            List<Object> answers = JsonPath.read(json, "$[?(@.senderBot == true && @.id > " + questionId + ")]");
            if (answers.isEmpty()) {
                return false;
            }
            reply[0] = JsonPath.parse(answers.get(answers.size() - 1)).jsonString();
            return true;
        });
        return reply[0];
    }

    private long upload(TestUser user, String name, String text) throws Exception {
        String json = mockMvc.perform(multipart("/api/files")
                        .file(new MockMultipartFile("file", name, "text/plain", text.getBytes(StandardCharsets.UTF_8)))
                        .header(HttpHeaders.AUTHORIZATION, user.bearer()))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        return ((Number) JsonPath.read(json, "$.id")).longValue();
    }
}

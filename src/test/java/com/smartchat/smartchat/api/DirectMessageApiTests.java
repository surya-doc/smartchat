package com.smartchat.smartchat.api;

import com.jayway.jsonpath.JsonPath;
import com.smartchat.smartchat.IntegrationTestBase;
import com.smartchat.smartchat.entity.DirectMessage;
import com.smartchat.smartchat.entity.User;
import com.smartchat.smartchat.repository.DirectMessageRepository;
import com.smartchat.smartchat.repository.UserRepository;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import java.util.List;
import java.util.stream.IntStream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.hasSize;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class DirectMessageApiTests extends IntegrationTestBase {

    @Autowired
    private UserRepository userRepository;

    @Autowired
    private DirectMessageRepository directMessageRepository;

    @Test
    void conversationFlow() throws Exception {
        TestUser alice = registerUser();
        TestUser bob = registerUser();
        long aliceId = userRepository.findByEmail(alice.email()).orElseThrow().getId();
        long bobId = userRepository.findByEmail(bob.email()).orElseThrow().getId();

        mockMvc.perform(post("/api/dm")
                        .header(HttpHeaders.AUTHORIZATION, alice.bearer())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"receiverId\": %d, \"content\": \"hi bob\"}".formatted(bobId)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.senderId").value((int) aliceId))
                .andExpect(jsonPath("$.receiverUsername").value(bob.username()))
                .andExpect(jsonPath("$.isRead").value(false));

        mockMvc.perform(post("/api/dm/{id}/read", aliceId).header(HttpHeaders.AUTHORIZATION, bob.bearer()))
                .andExpect(status().isNoContent());

        mockMvc.perform(get("/api/dm/{id}", aliceId).header(HttpHeaders.AUTHORIZATION, bob.bearer()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$", hasSize(1)))
                .andExpect(jsonPath("$[0].isRead").value(true));

        // bob got a notification for the DM
        mockMvc.perform(get("/api/notifications/unread").header(HttpHeaders.AUTHORIZATION, bob.bearer()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].type").value("DIRECT_MESSAGE"))
                .andExpect(jsonPath("$[0].referenceId").value((int) aliceId));
    }

    @Test
    void cannotMessageYourself() throws Exception {
        TestUser alice = registerUser();
        long aliceId = userRepository.findByEmail(alice.email()).orElseThrow().getId();

        mockMvc.perform(post("/api/dm")
                        .header(HttpHeaders.AUTHORIZATION, alice.bearer())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"receiverId\": %d, \"content\": \"me again\"}".formatted(aliceId)))
                .andExpect(status().isBadRequest());
    }

    @Test
    void sendingTooFastReturns429WithRetryAfter() throws Exception {
        TestUser alice = registerUser();
        TestUser bob = registerUser();
        long bobId = userRepository.findByEmail(bob.email()).orElseThrow().getId();

        MvcResult last = null;
        for (int i = 0; i < 11 && (last == null || last.getResponse().getStatus() != 429); i++) {
            last = mockMvc.perform(post("/api/dm")
                            .header(HttpHeaders.AUTHORIZATION, alice.bearer())
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("{\"receiverId\": %d, \"content\": \"ping %d\"}".formatted(bobId, i)))
                    .andReturn();
        }

        assertThat(last.getResponse().getStatus()).isEqualTo(429);
        assertThat(last.getResponse().getHeader(HttpHeaders.RETRY_AFTER)).isNotBlank();
        assertThat(last.getResponse().getContentAsString()).contains("Too many requests");
    }

    @Test
    void blankContentWithoutAnAttachmentIsRejected() throws Exception {
        TestUser alice = registerUser();
        TestUser bob = registerUser();
        long bobId = userRepository.findByEmail(bob.email()).orElseThrow().getId();

        mockMvc.perform(post("/api/dm")
                        .header(HttpHeaders.AUTHORIZATION, alice.bearer())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"receiverId\": %d, \"content\": \"   \"}".formatted(bobId)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.detail").value("Write a message or attach a file."));
    }

    @Test
    void conversationListShowsLatestMessageAndUnreadCountPerPerson() throws Exception {
        TestUser alice = registerUser();
        TestUser bob = registerUser();
        TestUser carol = registerUser();
        long aliceId = userRepository.findByEmail(alice.email()).orElseThrow().getId();
        long bobId = userRepository.findByEmail(bob.email()).orElseThrow().getId();
        long carolId = userRepository.findByEmail(carol.email()).orElseThrow().getId();

        sendDm(alice, bobId, "hi bob");
        sendDm(alice, bobId, "are you there?");
        sendDm(bob, aliceId, "yes!");
        sendDm(carol, bobId, "hello from carol");

        // Newest conversation first; unread counts only what the other person sent.
        mockMvc.perform(get("/api/dm").header(HttpHeaders.AUTHORIZATION, bob.bearer()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$", hasSize(2)))
                .andExpect(jsonPath("$[0].userId").value((int) carolId))
                .andExpect(jsonPath("$[0].lastMessage").value("hello from carol"))
                .andExpect(jsonPath("$[0].unreadCount").value(1))
                .andExpect(jsonPath("$[1].userId").value((int) aliceId))
                .andExpect(jsonPath("$[1].username").value(alice.username()))
                .andExpect(jsonPath("$[1].lastMessage").value("yes!"))
                .andExpect(jsonPath("$[1].lastFromMe").value(true))
                .andExpect(jsonPath("$[1].unreadCount").value(2));

        mockMvc.perform(post("/api/dm/{id}/read", aliceId).header(HttpHeaders.AUTHORIZATION, bob.bearer()))
                .andExpect(status().isNoContent());
        mockMvc.perform(get("/api/dm").header(HttpHeaders.AUTHORIZATION, bob.bearer()))
                .andExpect(jsonPath("$[1].unreadCount").value(0));
    }

    @Test
    void historyIsPagedNewestFirstWithBefore() throws Exception {
        TestUser alice = registerUser();
        TestUser bob = registerUser();
        User aliceUser = userRepository.findByEmail(alice.email()).orElseThrow();
        User bobUser = userRepository.findByEmail(bob.email()).orElseThrow();
        // Saved directly: going through the API would hit the per-user rate limit.
        List<DirectMessage> saved = directMessageRepository.saveAll(IntStream.rangeClosed(1, 55)
                .mapToObj(i -> DirectMessage.builder()
                        .sender(i % 2 == 0 ? aliceUser : bobUser)
                        .receiver(i % 2 == 0 ? bobUser : aliceUser)
                        .content("message " + i)
                        .build())
                .toList());
        long oldestOnFirstPage = saved.get(5).getId();

        mockMvc.perform(get("/api/dm/{id}", bobUser.getId()).header(HttpHeaders.AUTHORIZATION, alice.bearer()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$", hasSize(50)))
                .andExpect(jsonPath("$[0].content").value("message 55"))
                .andExpect(jsonPath("$[49].content").value("message 6"));

        mockMvc.perform(get("/api/dm/{id}", bobUser.getId())
                        .param("before", String.valueOf(oldestOnFirstPage))
                        .header(HttpHeaders.AUTHORIZATION, alice.bearer()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$", hasSize(5)))
                .andExpect(jsonPath("$[0].content").value("message 5"))
                .andExpect(jsonPath("$[4].content").value("message 1"));
    }

    @Test
    void repliesCanOnlyQuoteMessagesFromTheSameConversation() throws Exception {
        TestUser alice = registerUser();
        TestUser bob = registerUser();
        TestUser carol = registerUser();
        long aliceId = userRepository.findByEmail(alice.email()).orElseThrow().getId();
        long bobId = userRepository.findByEmail(bob.email()).orElseThrow().getId();
        long question = sendDm(alice, bobId, "lunch at 1?");

        mockMvc.perform(post("/api/dm")
                        .header(HttpHeaders.AUTHORIZATION, bob.bearer())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"receiverId\": %d, \"content\": \"sure\", \"replyToId\": %d}".formatted(aliceId, question)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.replyToId").value((int) question))
                .andExpect(jsonPath("$.replyToContent").value("lunch at 1?"))
                .andExpect(jsonPath("$.replyToSenderUsername").value(alice.username()));

        // Carol can't quote (and so read) a message from Alice and Bob's conversation.
        mockMvc.perform(post("/api/dm")
                        .header(HttpHeaders.AUTHORIZATION, carol.bearer())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"receiverId\": %d, \"content\": \"me too\", \"replyToId\": %d}".formatted(bobId, question)))
                .andExpect(status().isBadRequest());
    }

    @Test
    void onlyTheSenderCanEditOrDeleteAndOutsidersCantTouchTheMessage() throws Exception {
        TestUser alice = registerUser();
        TestUser bob = registerUser();
        TestUser carol = registerUser();
        long bobId = userRepository.findByEmail(bob.email()).orElseThrow().getId();
        long messageId = sendDm(alice, bobId, "helo");

        mockMvc.perform(edit(bob, messageId, "hacked")).andExpect(status().isForbidden());
        mockMvc.perform(edit(alice, messageId, "hello"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content").value("hello"))
                .andExpect(jsonPath("$.isEdited").value(true));

        mockMvc.perform(react(carol, messageId, "👍")).andExpect(status().isNotFound());
        mockMvc.perform(react(bob, messageId, "👍"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.reactions['👍']").value(1));
        mockMvc.perform(react(bob, messageId, "👍")) // same emoji again removes it
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.reactions['👍']").doesNotExist());

        mockMvc.perform(delete("/api/dm/messages/{id}", messageId).header(HttpHeaders.AUTHORIZATION, bob.bearer()))
                .andExpect(status().isForbidden());
        mockMvc.perform(delete("/api/dm/messages/{id}", messageId).header(HttpHeaders.AUTHORIZATION, alice.bearer()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.isDeleted").value(true))
                .andExpect(jsonPath("$.content").value("This message was deleted."));

        mockMvc.perform(react(bob, messageId, "❤️")).andExpect(status().isBadRequest());
        mockMvc.perform(edit(alice, messageId, "back again")).andExpect(status().isBadRequest());
    }

    @Test
    void searchOnlyLooksInsideThisConversation() throws Exception {
        TestUser alice = registerUser();
        TestUser bob = registerUser();
        TestUser carol = registerUser();
        long aliceId = userRepository.findByEmail(alice.email()).orElseThrow().getId();
        long bobId = userRepository.findByEmail(bob.email()).orElseThrow().getId();
        long carolId = userRepository.findByEmail(carol.email()).orElseThrow().getId();

        sendDm(alice, bobId, "pizza tonight?");
        sendDm(bob, aliceId, "yes, PIZZA!");
        sendDm(alice, carolId, "pizza with carol");
        long deleted = sendDm(alice, bobId, "secret pizza");
        mockMvc.perform(delete("/api/dm/messages/{id}", deleted).header(HttpHeaders.AUTHORIZATION, alice.bearer()))
                .andExpect(status().isOk());

        mockMvc.perform(get("/api/dm/{id}/search", bobId).param("q", "pizza")
                        .header(HttpHeaders.AUTHORIZATION, alice.bearer()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$", hasSize(2)))
                .andExpect(jsonPath("$[0].content").value("yes, PIZZA!"))
                .andExpect(jsonPath("$[1].content").value("pizza tonight?"));

        mockMvc.perform(get("/api/dm/{id}/search", bobId).param("q", "p")
                        .header(HttpHeaders.AUTHORIZATION, alice.bearer()))
                .andExpect(status().isBadRequest());
    }

    private long sendDm(TestUser from, long toId, String content) throws Exception {
        String json = mockMvc.perform(post("/api/dm")
                        .header(HttpHeaders.AUTHORIZATION, from.bearer())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"receiverId\": %d, \"content\": \"%s\"}".formatted(toId, content)))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        return ((Number) JsonPath.read(json, "$.id")).longValue();
    }

    private static MockHttpServletRequestBuilder edit(TestUser user, long messageId, String content) {
        return put("/api/dm/messages/{id}", messageId)
                .header(HttpHeaders.AUTHORIZATION, user.bearer())
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"content\": \"%s\"}".formatted(content));
    }

    private static MockHttpServletRequestBuilder react(TestUser user, long messageId, String emoji) {
        return post("/api/dm/messages/{id}/reactions", messageId)
                .header(HttpHeaders.AUTHORIZATION, user.bearer())
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"emoji\": \"%s\"}".formatted(emoji));
    }
}

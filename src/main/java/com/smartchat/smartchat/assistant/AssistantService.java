package com.smartchat.smartchat.assistant;

import com.smartchat.smartchat.config.AppProperties;
import com.smartchat.smartchat.dto.assistant.AssistantInfoResponse;
import com.smartchat.smartchat.dto.chat.DmTypingEvent;
import com.smartchat.smartchat.entity.DirectMessage;
import com.smartchat.smartchat.entity.StoredFile;
import com.smartchat.smartchat.entity.User;
import com.smartchat.smartchat.event.DirectMessageSentEvent;
import com.smartchat.smartchat.event.UserQueueEvent;
import com.smartchat.smartchat.files.FileStorage;
import com.smartchat.smartchat.files.conversion.ConversionException;
import com.smartchat.smartchat.files.conversion.PdfConverters;
import com.smartchat.smartchat.messaging.OutboxService;
import com.smartchat.smartchat.repository.DirectMessageRepository;
import com.smartchat.smartchat.service.UserService;
import com.smartchat.smartchat.service.chat.DirectMessageService;
import com.smartchat.smartchat.websocket.WebSocketPublisher;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.context.event.EventListener;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * SmartBot, the AI assistant users chat with in direct messages.
 *
 * <ol>
 *   <li>A user DMs the bot. In the same transaction (see {@link #onDirectMessageSent}) today's
 *       question count is checked and an "answer this" event goes to the outbox.</li>
 *   <li>The outbox publishes it to Kafka; {@link AssistantConsumer} calls {@link #answer}.</li>
 *   <li>The answer is generated with the recent conversation as context and streamed to the
 *       user's /user/queue/assistant as it's written.</li>
 *   <li>The full reply is saved as a DM from the bot. {@code assistant_replies} makes sure a
 *       question redelivered by Kafka is never answered twice.</li>
 * </ol>
 * Going through Kafka keeps slow model calls out of HTTP requests, survives restarts (an
 * unanswered question is still in the topic) and caps how many answers are written at once.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class AssistantService {

    /** direct_messages.content is TEXT (64 KB); stay well under it. */
    static final int MAX_REPLY_CHARS = 20_000;
    private static final int MAX_PDF_PAGES_READ = 50;

    private final AssistantBot bot;
    private final AssistantQuota quota;
    private final AssistantModel model;
    private final AssistantReplyRepository replies;
    private final DirectMessageRepository directMessages;
    private final DirectMessageService directMessageService;
    private final OutboxService outbox;
    private final FileStorage storage;
    private final UserService userService;
    private final WebSocketPublisher publisher;
    private final ApplicationEventPublisher events;
    private final TransactionTemplate transactions;
    private final AppProperties properties;
    private final Clock clock;

    /**
     * Runs inside the transaction that saves a new DM. For messages to the bot: counts the
     * question (a 429 cancels the send, so the user's message isn't saved) and queues the answer.
     */
    @EventListener
    public void onDirectMessageSent(DirectMessageSentEvent event) {
        DirectMessage message = event.message();
        if (!message.getReceiver().isBot()) {
            return;
        }
        boolean command = AssistantPrompt.Command.of(message.getContent()) != AssistantPrompt.Command.NONE;
        if (!command && model.connected()) {
            quota.consume(message.getSender());
        }
        outbox.assistantRequested(message);
    }

    @Transactional(readOnly = true)
    public AssistantInfoResponse info(String email) {
        User user = userService.getByEmail(email);
        User assistant = bot.require();
        return new AssistantInfoResponse(assistant.getId(), assistant.getUsername(), userService.avatarUrl(assistant),
                model.connected(), model.displayName(), quota.dailyLimit(user), quota.usedToday(user), quota.resetsAt());
    }

    /** Called by the Kafka consumer, once per question (more often only if redelivered). */
    public void answer(AssistantRequestEvent event) {
        long requestId = event.requestMessageId();
        if (replies.existsById(requestId)) {
            log.debug("Message {} was already answered", requestId);
            return;
        }
        Question question = transactions.execute(status -> loadQuestion(requestId));
        if (question == null) {
            return;
        }
        if (question.skip()) {
            transactions.executeWithoutResult(status -> replies.insertIgnore(requestId, question.userId(),
                    AssistantReply.Status.SKIPPED.name(), null, null, null, null, null, LocalDateTime.now(clock)));
            return;
        }

        long started = System.nanoTime();
        Outcome outcome = switch (question.command()) {
            case CLEAR -> Outcome.command("Okay, fresh start! I've forgotten our earlier messages.");
            case HELP -> Outcome.command(helpText(question));
            case NONE -> ask(question);
        };
        int durationMs = (int) Math.min(Integer.MAX_VALUE, (System.nanoTime() - started) / 1_000_000);
        transactions.executeWithoutResult(status -> saveReply(question, outcome, durationMs));
    }

    private Outcome ask(Question question) {
        String today = LocalDate.now(clock).toString();
        List<ChatTurn> conversation = AssistantPrompt.build(
                AssistantPrompt.systemPrompt(question.botName(), question.username(), today),
                question.history(), properties.assistant().contextChars());

        publisher.toUser(question.userEmail(), WebSocketPublisher.QUEUE_DM_TYPING,
                new DmTypingEvent(question.botId(), question.botName(), true));
        StreamBatcher stream = new StreamBatcher(text -> publisher.toUser(question.userEmail(), WebSocketPublisher.QUEUE_ASSISTANT,
                AssistantStreamEvent.text(question.requestId(), question.botId(), text)));
        try {
            ModelReply reply = model.reply(conversation, stream::add);
            stream.flush();
            String text = reply.text().isBlank()
                    ? "Sorry, I couldn't come up with an answer. Try asking another way."
                    : reply.text();
            return new Outcome(text, AssistantReply.Status.ANSWERED, model.displayName(),
                    reply.promptTokens(), reply.completionTokens(), null);
        } catch (AssistantModelException e) {
            log.warn("Assistant couldn't answer message {}: {}", question.requestId(), e.getMessage());
            return new Outcome(e.userMessage(), AssistantReply.Status.FAILED, model.displayName(), null, null, e.getMessage());
        } catch (RuntimeException e) {
            log.error("Assistant failed on message {}", question.requestId(), e);
            return new Outcome("Sorry, something went wrong on my side. Try again in a moment.",
                    AssistantReply.Status.FAILED, model.displayName(), null, null, e.toString());
        }
    }

    /** Null if the message is gone; {@code skip} if it was deleted or isn't to the bot. */
    private Question loadQuestion(long requestId) {
        DirectMessage message = directMessages.findById(requestId).orElse(null);
        if (message == null) {
            return null;
        }
        User user = message.getSender();
        User assistant = message.getReceiver();
        if (message.getIsDeleted() || !assistant.isBot()) {
            return Question.skipped(requestId, user.getId());
        }

        AssistantPrompt.Command command = AssistantPrompt.Command.of(message.getContent());
        List<AssistantPrompt.HistoryMessage> history = new ArrayList<>();
        if (command == AssistantPrompt.Command.NONE) {
            // Newest first from the query, up to and including the question.
            List<DirectMessage> recent = new ArrayList<>(directMessages.findConversationPage(user, assistant, requestId + 1,
                    PageRequest.of(0, properties.assistant().contextMessages())));
            Collections.reverse(recent);
            for (DirectMessage m : recent) {
                if (!m.getIsDeleted()) {
                    history.add(new AssistantPrompt.HistoryMessage(m.getSender().isBot(), describe(m, m.getId() == requestId)));
                }
            }
        }
        return new Question(requestId, user.getId(), user.getEmail(), user.getUsername(), assistant.getId(),
                assistant.getUsername(), command, history, quota.dailyLimit(user), quota.usedToday(user), false);
    }

    /** The message text, plus its attachment: read in full for the question, just named for older messages. */
    private String describe(DirectMessage message, boolean isQuestion) {
        String text = message.getContent() == null ? "" : message.getContent();
        StoredFile file = message.getAttachment();
        if (file == null) {
            return text;
        }
        String note = isQuestion ? attachmentText(file) : "[Attached file: " + file.getOriginalName() + "]";
        return text.isBlank() ? note : text + "\n\n" + note;
    }

    /** Text files and PDFs are given to the model (up to a limit); anything else is only named. */
    String attachmentText(StoredFile file) {
        String name = file.getOriginalName();
        String type = file.getContentType();
        int limit = properties.assistant().attachmentChars();
        try {
            String content;
            if (type.startsWith("text/") || type.equals("application/json")) {
                try (InputStream in = storage.read(file.getStorageKey())) {
                    content = new String(in.readNBytes(limit * 4), StandardCharsets.UTF_8);
                }
            } else if (type.equals("application/pdf")) {
                try (InputStream in = storage.read(file.getStorageKey())) {
                    content = PdfConverters.extractText(in.readAllBytes(), MAX_PDF_PAGES_READ);
                }
                if (content.isBlank()) {
                    return "[The user attached the PDF \"" + name + "\", but it has no text you can read (it may be a scan).]";
                }
            } else {
                return "[The user attached \"" + name + "\" (" + type + "). You can't open this kind of file; you can read text files and PDFs.]";
            }
            boolean cut = content.length() > limit;
            String shown = cut ? content.substring(0, limit) : content;
            return "[Attached file \"" + name + "\"" + (cut ? " (only the first " + limit + " characters)" : "") + ":]\n"
                    + shown + "\n[End of file]";
        } catch (IOException | ConversionException e) {
            log.warn("Assistant couldn't read attachment {} ({})", file.getId(), e.getMessage());
            return "[The user attached \"" + name + "\", but it couldn't be read.]";
        }
    }

    private void saveReply(Question question, Outcome outcome, int durationMs) {
        int claimed = replies.insertIgnore(question.requestId(), question.userId(), outcome.status().name(), outcome.model(),
                outcome.promptTokens(), outcome.completionTokens(), durationMs, truncate(outcome.error(), 255),
                LocalDateTime.now(clock));
        if (claimed == 0) {
            log.info("Message {} was answered by another worker meanwhile; dropping this answer", question.requestId());
            return;
        }
        User user = userService.getById(question.userId());
        User assistant = userService.getById(question.botId());
        DirectMessage reply = directMessageService.saveAssistantReply(assistant, user, truncate(outcome.text(), MAX_REPLY_CHARS));
        replies.setReplyMessage(question.requestId(), reply.getId());

        // After the reply DM (same order after commit): the UI drops its draft and the typing dots.
        events.publishEvent(new UserQueueEvent(question.userEmail(), WebSocketPublisher.QUEUE_ASSISTANT,
                AssistantStreamEvent.done(question.requestId(), question.botId())));
        events.publishEvent(new UserQueueEvent(question.userEmail(), WebSocketPublisher.QUEUE_DM_TYPING,
                new DmTypingEvent(question.botId(), question.botName(), false)));
    }

    private String helpText(Question question) {
        String connection = model.connected()
                ? "I'm running on " + model.displayName() + "."
                : "I'm not connected to an AI model yet, so for now I can only explain how to set one up.";
        return """
                **What I can do**
                - Answer questions and explain things
                - Help you write, rewrite or translate text
                - Help with code: explain it, find bugs, write examples
                - Read text files and PDFs you attach to a message

                **Commands**
                - `/clear`: forget our earlier messages and start fresh
                - `/help`: show this message

                You can ask me %d questions a day (%d used today). %s"""
                .formatted(question.dailyLimit(), question.usedToday(), connection);
    }

    private static String truncate(String text, int max) {
        return text == null || text.length() <= max ? text : text.substring(0, max);
    }

    /** Everything about the question that's needed after its transaction ends. */
    private record Question(
            long requestId, long userId, String userEmail, String username, long botId, String botName,
            AssistantPrompt.Command command, List<AssistantPrompt.HistoryMessage> history,
            int dailyLimit, long usedToday, boolean skip) {

        static Question skipped(long requestId, long userId) {
            return new Question(requestId, userId, null, null, 0, null, AssistantPrompt.Command.NONE, List.of(), 0, 0, true);
        }
    }

    private record Outcome(String text, AssistantReply.Status status, String model,
                           Integer promptTokens, Integer completionTokens, String error) {

        static Outcome command(String text) {
            return new Outcome(text, AssistantReply.Status.COMMAND, null, null, null, null);
        }
    }
}

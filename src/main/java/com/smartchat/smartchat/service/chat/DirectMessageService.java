package com.smartchat.smartchat.service.chat;

import com.smartchat.smartchat.dto.chat.ConversationResponse;
import com.smartchat.smartchat.dto.chat.DirectMessageRequest;
import com.smartchat.smartchat.dto.chat.DirectMessageResponse;
import com.smartchat.smartchat.dto.chat.DmTypingEvent;
import com.smartchat.smartchat.entity.DirectMessage;
import com.smartchat.smartchat.entity.DirectMessageReaction;
import com.smartchat.smartchat.entity.Notification;
import com.smartchat.smartchat.entity.StoredFile;
import com.smartchat.smartchat.entity.User;
import com.smartchat.smartchat.event.DirectMessageSentEvent;
import com.smartchat.smartchat.event.UserQueueEvent;
import com.smartchat.smartchat.exception.BadRequestException;
import com.smartchat.smartchat.exception.ForbiddenException;
import com.smartchat.smartchat.exception.ResourceNotFoundException;
import com.smartchat.smartchat.files.FileService;
import com.smartchat.smartchat.repository.DirectMessageReactionRepository;
import com.smartchat.smartchat.repository.DirectMessageRepository;
import com.smartchat.smartchat.repository.DirectMessageRepository.UnreadBySender;
import com.smartchat.smartchat.repository.MessageReactionRepository.ReactionCount;
import com.smartchat.smartchat.service.RateLimiter;
import com.smartchat.smartchat.service.UserService;
import com.smartchat.smartchat.websocket.WebSocketPublisher;
import lombok.RequiredArgsConstructor;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

/**
 * Direct messages between two users. New messages go to both users' /queue/dm; edits, deletes
 * and reactions go to /queue/dm-updates as the full message, and clients replace it by id.
 * Keeping the two apart means an edit never counts as a new unread message.
 */
@Service
@RequiredArgsConstructor
@Transactional
public class DirectMessageService {

    private static final int PAGE_SIZE = 50;
    private static final int SEARCH_LIMIT = 50;
    private static final String DELETED_PLACEHOLDER = "This message was deleted.";

    private final DirectMessageRepository directMessageRepository;
    private final DirectMessageReactionRepository reactionRepository;
    private final UserService userService;
    private final NotificationService notificationService;
    private final RateLimiter rateLimiter;
    private final FileService fileService;
    private final ApplicationEventPublisher eventPublisher;
    private final WebSocketPublisher publisher;

    /**
     * Saves the DM and pushes it to both users (the sender's other tabs need it too).
     * Works the same whether it was sent over REST or STOMP.
     */
    public DirectMessageResponse sendMessage(DirectMessageRequest request, String senderEmail) {
        if (request.receiverId() == null) {
            throw new BadRequestException("Receiver ID is required.");
        }
        rateLimiter.checkMessageRate(senderEmail);
        User sender = userService.getByEmail(senderEmail);
        User receiver = userService.getById(request.receiverId());

        if (sender.getId().equals(receiver.getId())) {
            throw new BadRequestException("You can't send a message to yourself.");
        }

        StoredFile attachment = request.attachmentId() == null
                ? null
                : fileService.claimAttachment(request.attachmentId(), sender);

        DirectMessage.DirectMessageBuilder builder = DirectMessage.builder()
                .sender(sender)
                .receiver(receiver)
                .attachment(attachment)
                .content(ContentRules.requireContentOrAttachment(request.content(), attachment != null));

        if (request.replyToId() != null) {
            DirectMessage replyTo = getMessageEntity(request.replyToId());
            // Without this check anyone could quote (and so read) a message from someone else's conversation.
            if (!isBetween(replyTo, sender, receiver)) {
                throw new BadRequestException("You can only reply to messages in this conversation.");
            }
            builder.replyTo(replyTo);
        }

        DirectMessage saved = directMessageRepository.save(builder.build());
        // e.g. the assistant checks the user's daily limit and queues its answer; throwing cancels the send
        eventPublisher.publishEvent(new DirectMessageSentEvent(saved));

        DirectMessageResponse response = toResponse(saved, Map.of()); // a new message has no reactions yet
        eventPublisher.publishEvent(new UserQueueEvent(receiver.getEmail(), WebSocketPublisher.QUEUE_DM, response));
        eventPublisher.publishEvent(new UserQueueEvent(sender.getEmail(), WebSocketPublisher.QUEUE_DM, response));

        if (!receiver.isBot()) {
            notificationService.notify(receiver, Notification.NotificationType.DIRECT_MESSAGE,
                    sender.getUsername() + (attachment == null ? " sent you a message." : " sent you a file."), sender.getId());
        }
        return response;
    }

    /**
     * Saves a message written by the AI assistant and delivers it like any other DM. No rate limit,
     * attachment or content checks: the text comes from the app, not from a user's request.
     */
    public DirectMessage saveAssistantReply(User bot, User recipient, String content) {
        DirectMessage saved = directMessageRepository.save(DirectMessage.builder()
                .sender(bot)
                .receiver(recipient)
                .content(content)
                .build());
        DirectMessageResponse response = toResponse(saved, Map.of());
        eventPublisher.publishEvent(new UserQueueEvent(recipient.getEmail(), WebSocketPublisher.QUEUE_DM, response));
        notificationService.notify(recipient, Notification.NotificationType.DIRECT_MESSAGE,
                bot.getUsername() + " replied.", bot.getId());
        return saved;
    }

    /**
     * Newest first, 50 at a time. Without {@code beforeId}: the latest page. With it: the messages
     * older than that id (keyset pagination: stable even while new messages arrive).
     */
    @Transactional(readOnly = true)
    public List<DirectMessageResponse> getConversation(Long otherUserId, String email, Long beforeId) {
        User user = userService.getByEmail(email);
        User other = userService.getById(otherUserId);
        long before = beforeId == null ? Long.MAX_VALUE : beforeId;

        return toResponses(directMessageRepository.findConversationPage(user, other, before, PageRequest.of(0, PAGE_SIZE)));
    }

    @Transactional(readOnly = true)
    public List<DirectMessageResponse> searchConversation(Long otherUserId, String keyword, String email) {
        String term = keyword == null ? "" : keyword.trim();
        if (term.length() < 2) {
            throw new BadRequestException("Search term must be at least 2 characters.");
        }
        User user = userService.getByEmail(email);
        User other = userService.getById(otherUserId);

        return toResponses(directMessageRepository.searchConversation(user, other,
                MessageService.escapeLike(term), PageRequest.of(0, SEARCH_LIMIT)));
    }

    /** The user's conversations, most recent first, with unread counts. */
    @Transactional(readOnly = true)
    public List<ConversationResponse> getConversations(String email) {
        User me = userService.getByEmail(email);
        Map<Long, Long> unread = directMessageRepository.countUnreadBySender(me.getId()).stream()
                .collect(Collectors.toMap(UnreadBySender::getSenderId, UnreadBySender::getUnread));

        return directMessageRepository.findLatestPerConversation(me.getId()).stream()
                .map(latest -> {
                    boolean fromMe = latest.getSender().getId().equals(me.getId());
                    User other = fromMe ? latest.getReceiver() : latest.getSender();
                    return new ConversationResponse(other.getId(), other.getUsername(), userService.avatarUrl(other),
                            latest.getId(), MessageService.previewOf(latest.getContent(), latest.getAttachment()),
                            latest.getSentAt(), fromMe, unread.getOrDefault(other.getId(), 0L), other.isBot());
                })
                .toList();
    }

    /** Marks everything the other user sent me as read, in one UPDATE. */
    public void markAsRead(Long otherUserId, String email) {
        User me = userService.getByEmail(email);
        User other = userService.getById(otherUserId);
        directMessageRepository.markConversationRead(other, me);
    }

    public DirectMessageResponse editMessage(Long messageId, String newContent, String email) {
        DirectMessage message = getMessageEntity(messageId);
        User user = requireParticipant(message, email);

        if (!message.getSender().getId().equals(user.getId())) {
            throw new ForbiddenException("You can only edit your own messages.");
        }
        if (message.getIsDeleted()) {
            throw new BadRequestException("Deleted messages can't be edited.");
        }

        message.setContent(ContentRules.requireContent(newContent));
        message.setIsEdited(true);
        return publishChange(message);
    }

    /** Only the sender can delete a DM; it stays in the conversation as "This message was deleted." */
    public DirectMessageResponse deleteMessage(Long messageId, String email) {
        DirectMessage message = getMessageEntity(messageId);
        User user = requireParticipant(message, email);

        if (!message.getSender().getId().equals(user.getId())) {
            throw new ForbiddenException("You can only delete your own messages.");
        }
        if (message.getIsDeleted()) {
            return toResponse(message); // deleting twice is a no-op
        }

        message.setIsDeleted(true);
        message.setContent(DELETED_PLACEHOLDER);
        message.setAttachment(null); // the file is now unreferenced, so the cleanup job deletes it
        return publishChange(message);
    }

    /** Same user + same emoji again removes the reaction (toggle). Either side of the conversation can react. */
    public DirectMessageResponse toggleReaction(Long messageId, String emoji, String email) {
        DirectMessage message = getMessageEntity(messageId);
        User user = requireParticipant(message, email);

        if (message.getIsDeleted()) {
            throw new BadRequestException("You can't react to a deleted message.");
        }
        String value = ContentRules.requireEmoji(emoji);

        reactionRepository.findByMessageAndUserAndEmoji(message, user, value)
                .ifPresentOrElse(
                        reactionRepository::delete,
                        () -> reactionRepository.save(DirectMessageReaction.builder()
                                .message(message)
                                .user(user)
                                .emoji(value)
                                .build()));
        reactionRepository.flush(); // make the change visible to the count query below

        return publishChange(message);
    }

    /**
     * Tells the other person we started or stopped typing. Fire-and-forget: nothing is stored,
     * so it's sent straight away instead of after a commit.
     */
    @Transactional(readOnly = true)
    public void sendTyping(Long recipientId, boolean typing, String email) {
        if (recipientId == null) {
            throw new BadRequestException("Recipient ID is required.");
        }
        User sender = userService.getByEmail(email);
        User recipient = userService.getById(recipientId);
        if (sender.getId().equals(recipient.getId())) {
            return;
        }
        publisher.toUser(recipient.getEmail(), WebSocketPublisher.QUEUE_DM_TYPING,
                new DmTypingEvent(sender.getId(), sender.getUsername(), typing));
    }

    // ─── helpers ──────────────────────────────────────────────────────────────

    /** Both users see the change, including the actor's other tabs. */
    private DirectMessageResponse publishChange(DirectMessage message) {
        DirectMessageResponse response = toResponse(message);
        eventPublisher.publishEvent(new UserQueueEvent(message.getSender().getEmail(), WebSocketPublisher.QUEUE_DM_UPDATES, response));
        eventPublisher.publishEvent(new UserQueueEvent(message.getReceiver().getEmail(), WebSocketPublisher.QUEUE_DM_UPDATES, response));
        return response;
    }

    private DirectMessage getMessageEntity(Long messageId) {
        return directMessageRepository.findById(messageId)
                .orElseThrow(() -> new ResourceNotFoundException("Message not found"));
    }

    /** Outsiders get the same 404 as for a missing message, so ids can't be probed. */
    private User requireParticipant(DirectMessage message, String email) {
        User user = userService.getByEmail(email);
        boolean participant = message.getSender().getId().equals(user.getId())
                || message.getReceiver().getId().equals(user.getId());
        if (!participant) {
            throw new ResourceNotFoundException("Message not found");
        }
        return user;
    }

    private static boolean isBetween(DirectMessage message, User a, User b) {
        Long senderId = message.getSender().getId();
        Long receiverId = message.getReceiver().getId();
        return (senderId.equals(a.getId()) && receiverId.equals(b.getId()))
                || (senderId.equals(b.getId()) && receiverId.equals(a.getId()));
    }

    /** Maps a page of messages with one extra query for all their reactions (not one per message). */
    private List<DirectMessageResponse> toResponses(List<DirectMessage> messages) {
        Map<Long, Map<String, Long>> reactions = reactionsFor(messages.stream().map(DirectMessage::getId).toList());
        return messages.stream()
                .map(message -> toResponse(message, reactions.getOrDefault(message.getId(), Map.of())))
                .toList();
    }

    private DirectMessageResponse toResponse(DirectMessage message) {
        return toResponse(message, reactionsFor(List.of(message.getId())).getOrDefault(message.getId(), Map.of()));
    }

    private Map<Long, Map<String, Long>> reactionsFor(List<Long> messageIds) {
        if (messageIds.isEmpty()) {
            return Map.of();
        }
        Map<Long, Map<String, Long>> result = new HashMap<>();
        for (ReactionCount count : reactionRepository.countByMessageIds(messageIds)) {
            result.computeIfAbsent(count.getMessageId(), id -> new LinkedHashMap<>())
                    .put(count.getEmoji(), count.getTotal());
        }
        return result;
    }

    private DirectMessageResponse toResponse(DirectMessage dm, Map<String, Long> reactions) {
        DirectMessageResponse.DirectMessageResponseBuilder builder = DirectMessageResponse.builder()
                .id(dm.getId())
                .senderId(dm.getSender().getId())
                .senderUsername(dm.getSender().getUsername())
                .senderAvatarUrl(userService.avatarUrl(dm.getSender()))
                .senderPremium(userService.isPremium(dm.getSender()))
                .senderBot(dm.getSender().isBot())
                .receiverId(dm.getReceiver().getId())
                .receiverUsername(dm.getReceiver().getUsername())
                .content(dm.getContent())
                .isRead(dm.getIsRead())
                .sentAt(dm.getSentAt())
                .isEdited(dm.getIsEdited())
                .isDeleted(dm.getIsDeleted())
                .reactions(reactions);

        if (dm.getAttachment() != null) {
            builder.attachment(fileService.toAttachment(dm.getAttachment()));
        }

        DirectMessage replyTo = dm.getReplyTo();
        if (replyTo != null) {
            builder.replyToId(replyTo.getId())
                    .replyToContent(MessageService.previewOf(replyTo.getContent(), replyTo.getAttachment()))
                    .replyToSenderUsername(replyTo.getSender().getUsername());
        }
        return builder.build();
    }
}

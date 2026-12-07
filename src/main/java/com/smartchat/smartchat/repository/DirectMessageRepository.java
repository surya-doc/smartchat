package com.smartchat.smartchat.repository;

import com.smartchat.smartchat.entity.DirectMessage;
import com.smartchat.smartchat.entity.User;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;

public interface DirectMessageRepository extends JpaRepository<DirectMessage, Long> {

    boolean existsByAttachment_Id(Long attachmentId);


    /**
     * One page of a conversation, newest first: the messages older than {@code beforeId}
     * (keyset pagination, like room history). The entity graph loads senders and reply previews
     * in the same query, so mapping a page doesn't cause N+1 queries.
     */
    @EntityGraph(attributePaths = {"sender", "receiver", "replyTo", "replyTo.sender"})
    @Query("""
            SELECT dm FROM DirectMessage dm
            WHERE ((dm.sender = :userA AND dm.receiver = :userB)
                OR (dm.sender = :userB AND dm.receiver = :userA))
              AND dm.id < :beforeId
            ORDER BY dm.id DESC
            """)
    List<DirectMessage> findConversationPage(@Param("userA") User userA,
                                             @Param("userB") User userB,
                                             @Param("beforeId") Long beforeId,
                                             Pageable pageable);

    /** Case-insensitive search in one conversation. '!' escapes % and _ (see MessageService#escapeLike). */
    @EntityGraph(attributePaths = {"sender", "receiver", "replyTo", "replyTo.sender"})
    @Query("""
            SELECT dm FROM DirectMessage dm
            WHERE ((dm.sender = :userA AND dm.receiver = :userB)
                OR (dm.sender = :userB AND dm.receiver = :userA))
              AND dm.isDeleted = false
              AND LOWER(dm.content) LIKE LOWER(CONCAT('%', :keyword, '%')) ESCAPE '!'
            ORDER BY dm.id DESC
            """)
    List<DirectMessage> searchConversation(@Param("userA") User userA,
                                           @Param("userB") User userB,
                                           @Param("keyword") String keyword,
                                           Pageable pageable);

    /**
     * The latest message of each conversation the user is in, newest conversation first.
     * The inner query picks the highest id per partner (the partner is whichever side isn't the user).
     */
    @Query(value = """
            SELECT dm.* FROM direct_messages dm
            JOIN (SELECT MAX(id) AS id
                  FROM direct_messages
                  WHERE sender_id = :userId OR receiver_id = :userId
                  GROUP BY CASE WHEN sender_id = :userId THEN receiver_id ELSE sender_id END) latest
              ON latest.id = dm.id
            ORDER BY dm.id DESC
            """, nativeQuery = true)
    List<DirectMessage> findLatestPerConversation(@Param("userId") Long userId);

    /** Unread messages sent to the user, counted per sender. */
    @Query("""
            SELECT dm.sender.id AS senderId, COUNT(dm) AS unread
            FROM DirectMessage dm
            WHERE dm.receiver.id = :userId AND dm.isRead = false
            GROUP BY dm.sender.id
            """)
    List<UnreadBySender> countUnreadBySender(@Param("userId") Long userId);

    interface UnreadBySender {
        Long getSenderId();

        Long getUnread();
    }

    /** One UPDATE statement instead of loading and saving every message. */
    @Modifying(clearAutomatically = true)
    @Query("""
            UPDATE DirectMessage dm SET dm.isRead = true
            WHERE dm.sender = :sender AND dm.receiver = :receiver AND dm.isRead = false
            """)
    int markConversationRead(@Param("sender") User sender, @Param("receiver") User receiver);
}

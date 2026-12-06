package com.smartchat.smartchat.repository;

import com.smartchat.smartchat.entity.DirectMessage;
import com.smartchat.smartchat.entity.DirectMessageReaction;
import com.smartchat.smartchat.entity.User;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Collection;
import java.util.List;
import java.util.Optional;

public interface DirectMessageReactionRepository extends JpaRepository<DirectMessageReaction, Long> {

    Optional<DirectMessageReaction> findByMessageAndUserAndEmoji(DirectMessage message, User user, String emoji);

    /** Reaction counts for a page of messages in one GROUP BY query. */
    @Query("""
            SELECT r.message.id AS messageId, r.emoji AS emoji, COUNT(r) AS total
            FROM DirectMessageReaction r
            WHERE r.message.id IN :messageIds
            GROUP BY r.message.id, r.emoji
            """)
    List<MessageReactionRepository.ReactionCount> countByMessageIds(@Param("messageIds") Collection<Long> messageIds);
}

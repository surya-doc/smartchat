package com.smartchat.smartchat.entity;

import jakarta.persistence.*;
import lombok.*;
import org.hibernate.annotations.CreationTimestamp;

import java.time.LocalDateTime;

/** An emoji reaction on a direct message. Mirrors {@link MessageReaction} for room messages. */
@Entity
@Table(name = "direct_message_reactions",
        uniqueConstraints = @UniqueConstraint(columnNames = {"direct_message_id", "user_id", "emoji"}))
@Data
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class DirectMessageReaction {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "direct_message_id", nullable = false)
    private DirectMessage message;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "user_id", nullable = false)
    private User user;

    @Column(nullable = false, length = 32)
    private String emoji;

    @CreationTimestamp
    private LocalDateTime reactedAt;
}

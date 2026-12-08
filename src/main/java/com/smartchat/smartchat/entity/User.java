package com.smartchat.smartchat.entity;

import jakarta.persistence.*;
import lombok.*;
import org.hibernate.annotations.CreationTimestamp;

import java.time.LocalDateTime;

@Entity
@Table(name = "users")
@Data
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class User {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false, unique = true, length = 50)
    private String username;

    @Column(nullable = false, unique = true, length = 150)
    private String email;

    /** BCrypt hash. Null for accounts created with Google sign-in (they have no password). */
    private String password;

    /** Google's stable id for the account ("sub" claim), set once the user signs in with Google. */
    @Column(unique = true)
    private String googleSubject;

    /** The tier last granted. Use {@link #isPremium(LocalDateTime)} for the effective tier, since Premium expires. */
    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    @Builder.Default
    private UserTier tier = UserTier.FREE;

    /** Premium is active while this is in the future. Buying again extends it. */
    private LocalDateTime premiumUntil;

    /**
     * The avatar's row in stored_files. Kept as a plain id (not a relation) because building the
     * avatar URL only needs the id, so showing avatars in a message list costs no extra query.
     */
    private Long avatarFileId;

    @Column(length = 160)
    private String bio;

    /** The built-in AI assistant ("smartbot"). It can't sign in; its messages are written by the app. */
    @Column(name = "is_bot", nullable = false)
    @Builder.Default
    private boolean bot = false;

    @CreationTimestamp
    private LocalDateTime createdAt;

    public boolean isPremium(LocalDateTime now) {
        return premiumUntil != null && premiumUntil.isAfter(now);
    }

    public UserTier effectiveTier(LocalDateTime now) {
        return isPremium(now) ? UserTier.PREMIUM : UserTier.FREE;
    }

    public boolean hasPassword() {
        return password != null;
    }

    public enum UserTier {
        FREE, PREMIUM
    }
}

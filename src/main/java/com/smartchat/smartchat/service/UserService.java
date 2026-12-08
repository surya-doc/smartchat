package com.smartchat.smartchat.service;

import com.smartchat.smartchat.config.AppProperties;
import com.smartchat.smartchat.dto.UserResponse;
import com.smartchat.smartchat.dto.UserSummary;
import com.smartchat.smartchat.entity.StoredFile;
import com.smartchat.smartchat.entity.User;
import com.smartchat.smartchat.exception.BadRequestException;
import com.smartchat.smartchat.exception.FileTooLargeException;
import com.smartchat.smartchat.exception.ResourceNotFoundException;
import com.smartchat.smartchat.exception.UnsupportedFileTypeException;
import com.smartchat.smartchat.files.FileService;
import com.smartchat.smartchat.files.FileTypeDetector;
import com.smartchat.smartchat.files.ImageProcessor;
import com.smartchat.smartchat.repository.UserRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.cache.annotation.Cacheable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.time.Clock;
import java.time.LocalDateTime;
import java.util.Collection;
import java.util.List;
import java.util.Set;

@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class UserService {

    /** ImageIO can decode these; WebP would need an extra library. */
    private static final Set<String> AVATAR_TYPES = Set.of("image/png", "image/jpeg", "image/gif", "image/webp");

    private final UserRepository userRepository;
    private final FileService fileService;
    private final AppProperties properties;
    private final Clock clock;

    public User getByEmail(String email) {
        return userRepository.findByEmail(email)
                .orElseThrow(() -> new ResourceNotFoundException("User not found"));
    }

    public User getById(Long id) {
        return userRepository.findById(id)
                .orElseThrow(() -> new ResourceNotFoundException("User not found"));
    }

    /**
     * Cached in Redis: typing indicators and presence events need the username for an email
     * many times per second, and usernames never change, so there is nothing to invalidate.
     * (If renaming is ever added, that method must evict this entry.)
     */
    @Cacheable(cacheNames = "usernames", key = "#email")
    public String getUsername(String email) {
        return getByEmail(email).getUsername();
    }

    public List<String> getUsernames(Collection<String> emails) {
        return userRepository.findByEmailIn(emails).stream().map(User::getUsername).toList();
    }

    /** Another user's public profile (no email). */
    public UserSummary getSummary(Long id) {
        return toSummary(getById(id));
    }

    /** Up to 10 users whose username contains {@code query} (any case), excluding the caller. */
    public List<UserSummary> search(String query, String callerEmail) {
        String term = query == null ? "" : query.trim();
        if (term.isEmpty()) {
            return List.of();
        }
        return userRepository.findTop11ByUsernameContainingIgnoreCaseOrderByUsernameAsc(term).stream()
                .filter(user -> !user.getEmail().equals(callerEmail))
                .limit(10)
                .map(this::toSummary)
                .toList();
    }

    public UserResponse getProfile(String email) {
        return toProfile(getByEmail(email));
    }

    @Transactional
    public UserResponse updateProfile(String email, String bio) {
        User user = getByEmail(email);
        String value = bio == null ? "" : bio.strip();
        if (value.length() > 160) {
            throw new BadRequestException("Bio must be at most 160 characters.");
        }
        user.setBio(value.isEmpty() ? null : value);
        return toProfile(user);
    }

    /**
     * Replaces the avatar. The image is cropped, resized and re-encoded (see {@link ImageProcessor});
     * the old avatar file is left for the cleanup job, which deletes files nothing refers to.
     */
    @Transactional
    public UserResponse updateAvatar(String email, MultipartFile file) {
        if (file == null || file.isEmpty()) {
            throw new BadRequestException("Choose an image to upload.");
        }
        long limit = properties.files().avatarMaxUploadSize().toBytes();
        if (file.getSize() > limit) {
            throw new FileTooLargeException("That image is too large. Use one under " + (limit / (1024 * 1024)) + " MB.");
        }
        boolean supported;
        try (InputStream in = file.getInputStream()) {
            supported = FileTypeDetector.detect(in.readNBytes(FileTypeDetector.HEADER_SIZE), file.getOriginalFilename())
                    .filter(type -> AVATAR_TYPES.contains(type.contentType()))
                    .isPresent();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        if (!supported) {
            throw new UnsupportedFileTypeException("Use a PNG, JPG, GIF or WebP image.");
        }

        User user = getByEmail(email);
        try (InputStream in = file.getInputStream()) {
            StoredFile avatar = fileService.storeAvatar(user, ImageProcessor.toAvatar(in));
            user.setAvatarFileId(avatar.getId());
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        return toProfile(user);
    }

    @Transactional
    public UserResponse removeAvatar(String email) {
        User user = getByEmail(email);
        user.setAvatarFileId(null);
        return toProfile(user);
    }

    /** Signed avatar URL, or null. Shared by every response that shows a user. */
    public String avatarUrl(User user) {
        return fileService.avatarUrl(user.getAvatarFileId());
    }

    public boolean isPremium(User user) {
        return user.isPremium(LocalDateTime.now(clock));
    }

    public UserSummary toSummary(User user) {
        return new UserSummary(user.getId(), user.getUsername(), avatarUrl(user), user.getBio(),
                isPremium(user), user.getCreatedAt(), user.isBot());
    }

    private UserResponse toProfile(User user) {
        return new UserResponse(
                user.getId(),
                user.getUsername(),
                user.getEmail(),
                user.effectiveTier(LocalDateTime.now(clock)).name(),
                avatarUrl(user),
                user.getBio(),
                user.getPremiumUntil(),
                user.hasPassword(),
                user.getGoogleSubject() != null,
                fileService.uploadLimitBytes(user),
                user.getCreatedAt());
    }
}

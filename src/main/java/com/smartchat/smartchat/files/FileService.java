package com.smartchat.smartchat.files;

import com.smartchat.smartchat.config.AppProperties;
import com.smartchat.smartchat.dto.AttachmentResponse;
import com.smartchat.smartchat.entity.StoredFile;
import com.smartchat.smartchat.entity.User;
import com.smartchat.smartchat.exception.BadRequestException;
import com.smartchat.smartchat.exception.ConflictException;
import com.smartchat.smartchat.exception.FileTooLargeException;
import com.smartchat.smartchat.exception.ForbiddenException;
import com.smartchat.smartchat.exception.ResourceNotFoundException;
import com.smartchat.smartchat.exception.UnsupportedFileTypeException;
import com.smartchat.smartchat.files.FileTypeDetector.DetectedType;
import com.smartchat.smartchat.files.conversion.ConvertedFile;
import com.smartchat.smartchat.repository.DirectMessageRepository;
import com.smartchat.smartchat.repository.MessageRepository;
import com.smartchat.smartchat.repository.StoredFileRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.domain.PageRequest;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.util.StringUtils;
import org.springframework.web.multipart.MultipartFile;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.security.DigestInputStream;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Clock;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.Arrays;
import java.util.HexFormat;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * Uploads, downloads and cleanup of stored files (message attachments and avatars).
 * Bytes go to the {@link FileStorage}; metadata goes to the stored_files table.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class FileService {

    private static final int MAX_NAME_LENGTH = 255;
    private static final int CLEANUP_BATCH = 200;
    private static final DateTimeFormatter MONTH_FOLDER = DateTimeFormatter.ofPattern("yyyy/MM");

    private final StoredFileRepository storedFileRepository;
    private final MessageRepository messageRepository;
    private final DirectMessageRepository directMessageRepository;
    private final FileStorage storage;
    private final FileUrlSigner urlSigner;
    private final AppProperties properties;
    private final Clock clock;

    /**
     * Stores a file to send in a message. It belongs to the uploader and isn't visible to anyone
     * until it is sent; files never sent are deleted by {@link #deleteUnreferencedFiles()}.
     */
    @Transactional
    public AttachmentResponse uploadAttachment(MultipartFile file, User owner) {
        requireNotEmpty(file);
        long limit = uploadLimitBytes(owner);
        if (file.getSize() > limit) {
            throw new FileTooLargeException(owner.isPremium(now())
                    ? "That file is too large. The limit is " + megabytes(limit) + "."
                    : "That file is too large. Free accounts can send files up to " + megabytes(limit)
                      + "; Premium raises the limit to " + megabytes(properties.files().premiumMaxUploadSize().toBytes()) + ".");
        }

        DetectedType type = detectType(file);
        Integer width = null;
        Integer height = null;
        if (type.isImage()) {
            Optional<ImageProcessor.Dimensions> dimensions = readDimensions(file);
            if (dimensions.isPresent()) {
                width = dimensions.get().width();
                height = dimensions.get().height();
            }
        }

        try (InputStream content = file.getInputStream()) {
            StoredFile stored = store(owner, StoredFile.Purpose.ATTACHMENT, content, file.getSize(),
                    cleanName(file.getOriginalFilename(), type), type.contentType(), type.extension(), width, height);
            return toAttachment(stored);
        } catch (IOException e) {
            throw new UncheckedIOException("Could not store the upload", e);
        }
    }

    /** The largest attachment this user may upload right now (Premium has a higher limit). */
    public long uploadLimitBytes(User user) {
        AppProperties.Files files = properties.files();
        return (user.isPremium(now()) ? files.premiumMaxUploadSize() : files.freeMaxUploadSize()).toBytes();
    }

    /**
     * Stores the output of a file conversion as a new, unsent attachment of {@code owner}. The
     * bytes are checked like an upload: a converter bug must not be able to store, say, HTML
     * labelled as a PNG.
     */
    @Transactional
    public StoredFile storeConverted(User owner, String name, ConvertedFile converted) {
        DetectedType type = FileTypeDetector.detect(
                        Arrays.copyOf(converted.bytes(), Math.min(converted.bytes().length, FileTypeDetector.HEADER_SIZE)), name)
                .filter(detected -> detected.contentType().equals(converted.contentType()))
                .orElseThrow(() -> new IllegalStateException(
                        "Converted file is not the " + converted.contentType() + " it claims to be"));
        try (InputStream content = new ByteArrayInputStream(converted.bytes())) {
            return store(owner, StoredFile.Purpose.ATTACHMENT, content, converted.bytes().length,
                    cleanName(name, type), type.contentType(), type.extension(), converted.width(), converted.height());
        } catch (IOException e) {
            throw new UncheckedIOException("Could not store the converted file", e);
        }
    }

    /** Stores an already processed avatar image. */
    @Transactional
    public StoredFile storeAvatar(User owner, ImageProcessor.ProcessedImage image) {
        try (InputStream content = new ByteArrayInputStream(image.bytes())) {
            return store(owner, StoredFile.Purpose.AVATAR, content, image.bytes().length,
                    "avatar." + image.extension(), image.contentType(), image.extension(), image.width(), image.height());
        } catch (IOException e) {
            throw new UncheckedIOException("Could not store the avatar", e);
        }
    }

    /**
     * Checks that {@code attachmentId} is a file the sender uploaded and hasn't sent yet. The
     * UNIQUE keys on messages.attachment_id and direct_messages.attachment_id back this up if two
     * requests race to send the same file.
     */
    @Transactional(readOnly = true)
    public StoredFile claimAttachment(Long attachmentId, User sender) {
        StoredFile file = storedFileRepository.findById(attachmentId)
                .filter(f -> f.getPurpose() == StoredFile.Purpose.ATTACHMENT)
                .filter(f -> f.getOwner().getId().equals(sender.getId()))
                // Someone else's file looks exactly like a missing one, so ids can't be probed.
                .orElseThrow(() -> new BadRequestException("Attachment not found. Upload the file again."));

        if (messageRepository.existsByAttachment_Id(attachmentId) || directMessageRepository.existsByAttachment_Id(attachmentId)) {
            throw new ConflictException("That file was already sent. Upload it again to send it to another chat.");
        }
        return file;
    }

    /** Opens a file for download after checking its signed URL. */
    @Transactional(readOnly = true)
    public Download open(long fileId, long expires, String signature) {
        if (!urlSigner.isValid(fileId, expires, signature)) {
            throw new ForbiddenException("This link is invalid or has expired. Reload the page to get a new one.");
        }
        StoredFile file = storedFileRepository.findById(fileId)
                .orElseThrow(() -> new ResourceNotFoundException("File not found"));
        try {
            return new Download(file, storage.read(file.getStorageKey()));
        } catch (IOException e) {
            log.error("Stored file {} is missing from storage ({})", fileId, file.getStorageKey(), e);
            throw new ResourceNotFoundException("File not found");
        }
    }

    public AttachmentResponse toAttachment(StoredFile file) {
        return new AttachmentResponse(file.getId(), file.getOriginalName(), file.getContentType(),
                file.getSizeBytes(), urlSigner.signedUrl(file.getId()), file.isImage(),
                file.getWidth(), file.getHeight());
    }

    /** Null when the user has no avatar. */
    public String avatarUrl(Long avatarFileId) {
        return avatarFileId == null ? null : urlSigner.signedUrl(avatarFileId);
    }

    /**
     * Deletes files nothing refers to any more: uploads never sent, attachments of deleted
     * messages and replaced avatars. Runs on every instance; deleting is idempotent, so that's safe.
     */
    @Scheduled(fixedDelayString = "${app.files.cleanup-interval-ms}", initialDelayString = "${app.files.cleanup-interval-ms}")
    @Transactional
    public void deleteUnreferencedFiles() {
        LocalDateTime cutoff = now().minus(properties.files().orphanTtl());
        List<StoredFile> files = storedFileRepository.findUnreferencedBefore(cutoff, PageRequest.of(0, CLEANUP_BATCH));
        for (StoredFile file : files) {
            try {
                storage.delete(file.getStorageKey());
                storedFileRepository.delete(file);
            } catch (IOException e) {
                log.warn("Could not delete stored file {} ({}); will retry", file.getId(), file.getStorageKey(), e);
            }
        }
        if (!files.isEmpty()) {
            log.info("Deleted {} unreferenced files", files.size());
        }
    }

    // ─── helpers ──────────────────────────────────────────────────────────────

    private StoredFile store(User owner, StoredFile.Purpose purpose, InputStream content, long size,
                             String name, String contentType, String extension, Integer width, Integer height) throws IOException {
        String folder = purpose == StoredFile.Purpose.AVATAR ? "avatars" : "attachments";
        String key = folder + "/" + now().format(MONTH_FOLDER) + "/" + UUID.randomUUID() + "." + extension;

        MessageDigest sha256 = sha256();
        storage.write(key, new DigestInputStream(content, sha256));
        deleteFromStorageIfRolledBack(key);

        return storedFileRepository.save(StoredFile.builder()
                .owner(owner)
                .purpose(purpose)
                .storageKey(key)
                .originalName(name)
                .contentType(contentType)
                .sizeBytes(size)
                .sha256(HexFormat.of().formatHex(sha256.digest()))
                .width(width)
                .height(height)
                .build());
    }

    /** The bytes are written before the row is committed; if the transaction fails, remove them again. */
    private void deleteFromStorageIfRolledBack(String key) {
        if (!TransactionSynchronizationManager.isSynchronizationActive()) {
            return;
        }
        TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
            @Override
            public void afterCompletion(int status) {
                if (status != STATUS_COMMITTED) {
                    try {
                        storage.delete(key);
                    } catch (IOException e) {
                        log.warn("Could not remove {} after a rollback; the cleanup job won't see it", key, e);
                    }
                }
            }
        });
    }

    private DetectedType detectType(MultipartFile file) {
        return FileTypeDetector.detect(readHeader(file), file.getOriginalFilename())
                .orElseThrow(() -> new UnsupportedFileTypeException(
                        "This file type isn't supported. You can send " + FileTypeDetector.ALLOWED_DESCRIPTION + "."));
    }

    static byte[] readHeader(MultipartFile file) {
        try (InputStream in = file.getInputStream()) {
            return in.readNBytes(FileTypeDetector.HEADER_SIZE);
        } catch (IOException e) {
            throw new UncheckedIOException("Could not read the upload", e);
        }
    }

    private static Optional<ImageProcessor.Dimensions> readDimensions(MultipartFile file) {
        try (InputStream in = file.getInputStream()) {
            return ImageProcessor.dimensions(in);
        } catch (IOException e) {
            return Optional.empty(); // not fatal: the UI just doesn't reserve space for it
        }
    }

    static void requireNotEmpty(MultipartFile file) {
        if (file == null || file.isEmpty()) {
            throw new BadRequestException("Choose a file to upload.");
        }
    }

    /**
     * The name is only ever displayed (and offered as the download name), never used as a path.
     * Still, drop any folder part and control characters, and make sure it has an extension.
     */
    static String cleanName(String original, DetectedType type) {
        String name = StringUtils.hasText(original) ? original : "file";
        name = name.substring(Math.max(name.lastIndexOf('/'), name.lastIndexOf('\\')) + 1);
        name = name.replaceAll("\\p{Cntrl}", "").strip();
        if (name.isEmpty() || name.equals(".") || name.equals("..")) {
            name = "file." + type.extension();
        }
        if (name.length() > MAX_NAME_LENGTH) {
            String extension = "." + type.extension();
            name = name.substring(0, MAX_NAME_LENGTH - extension.length()) + extension;
        }
        return name;
    }

    private static String megabytes(long bytes) {
        long mb = bytes / (1024 * 1024);
        return mb >= 1 ? mb + " MB" : (bytes / 1024) + " KB";
    }

    private static MessageDigest sha256() {
        try {
            return MessageDigest.getInstance("SHA-256");
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    private LocalDateTime now() {
        return LocalDateTime.now(clock);
    }

    /** An open file: the caller streams {@code content} and must close it. */
    public record Download(StoredFile file, InputStream content) {
    }
}

package com.smartchat.smartchat.files.conversion;

import com.smartchat.smartchat.config.AppProperties;
import com.smartchat.smartchat.dto.conversion.ConversionJobResponse;
import com.smartchat.smartchat.dto.conversion.ConversionTargetResponse;
import com.smartchat.smartchat.dto.conversion.StartConversionRequest;
import com.smartchat.smartchat.entity.StoredFile;
import com.smartchat.smartchat.entity.User;
import com.smartchat.smartchat.event.UserQueueEvent;
import com.smartchat.smartchat.exception.BadRequestException;
import com.smartchat.smartchat.exception.ResourceNotFoundException;
import com.smartchat.smartchat.exception.TooManyRequestsException;
import com.smartchat.smartchat.files.FileService;
import com.smartchat.smartchat.files.FileStorage;
import com.smartchat.smartchat.service.RateLimiter;
import com.smartchat.smartchat.service.UserService;
import com.smartchat.smartchat.websocket.WebSocketPublisher;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.io.InputStream;
import java.time.Clock;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.RejectedExecutionException;

/**
 * Converts uploaded attachments to other formats before they're sent.
 *
 * <p>Starting a conversion only records a PENDING job; once that commits, the work runs on
 * {@link ConversionWorkers}, so a slow PDF never ties up a web request. The finished job (with the
 * new attachment, or the reason it failed) is pushed to the owner's /user/queue/conversions, and
 * can also be polled with {@link #get}.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class ConversionService {

    private static final List<FileConversion.Status> UNFINISHED =
            List.of(FileConversion.Status.PENDING, FileConversion.Status.RUNNING);
    private static final String GENERIC_FAILURE = "This file couldn't be converted.";
    private static final int MAX_ERROR_LENGTH = 255;

    private final FileConversionRepository conversions;
    private final ConverterRegistry registry;
    private final ConversionWorkers workers;
    private final FileService fileService;
    private final FileStorage storage;
    private final UserService userService;
    private final RateLimiter rateLimiter;
    private final ApplicationEventPublisher events;
    private final TransactionTemplate transactions;
    private final AppProperties properties;
    private final Clock clock;

    /** What one of the user's unsent uploads can be converted to. */
    @Transactional(readOnly = true)
    public List<ConversionTargetResponse> targets(long fileId, String email) {
        User user = userService.getByEmail(email);
        StoredFile file = fileService.claimAttachment(fileId, user);
        return registry.targetsFor(file.getContentType()).stream().map(ConversionTargetResponse::of).toList();
    }

    @Transactional
    public ConversionJobResponse start(long fileId, StartConversionRequest request, String email) {
        rateLimiter.checkConversionRate(email);
        User user = userService.getByEmail(email);
        StoredFile source = fileService.claimAttachment(fileId, user);

        ConversionFormat target = ConversionFormat.fromId(request.target())
                .orElseThrow(() -> new BadRequestException("Unknown format: " + request.target()));
        Converter converter = registry.find(source.getContentType(), target)
                .orElseThrow(() -> new BadRequestException(
                        "This file can't be converted to " + target.id().toUpperCase(Locale.ROOT) + "."));
        ConversionOptions options = new ConversionOptions(
                converter.supportsResize() ? request.maxDimension() : null,
                converter.supportsQuality() ? ConversionOptions.parseQuality(request.quality()) : null);

        if (conversions.countByOwner_IdAndStatusIn(user.getId(), UNFINISHED) >= properties.conversion().maxActivePerUser()) {
            throw new TooManyRequestsException("Wait for your other conversions to finish first.", 3);
        }

        FileConversion job = conversions.save(FileConversion.builder()
                .owner(user)
                .sourceFile(source)
                .targetFormat(target)
                .maxDimension(options.maxDimension())
                .quality(options.quality())
                .status(FileConversion.Status.PENDING)
                .createdAt(now())
                .build());

        long jobId = job.getId();
        TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
            @Override
            public void afterCommit() {
                submit(jobId); // the worker must be able to see the row
            }
        });
        return toResponse(job);
    }

    /** Only the owner can see a conversion; anyone else gets the same 404 as for a missing one. */
    @Transactional(readOnly = true)
    public ConversionJobResponse get(long jobId, String email) {
        User user = userService.getByEmail(email);
        return conversions.findById(jobId)
                .filter(job -> job.getOwner().getId().equals(user.getId()))
                .map(this::toResponse)
                .orElseThrow(() -> new ResourceNotFoundException("Conversion not found"));
    }

    void submit(long jobId) {
        try {
            workers.submit(() -> run(jobId));
        } catch (RejectedExecutionException e) {
            finish(jobId, null, "The converter is busy right now. Try again in a minute.");
        }
    }

    /**
     * Runs on a conversion thread. Reading and converting happen outside any transaction (they can
     * take a few seconds); only the status updates use one.
     */
    void run(long jobId) {
        Work work = transactions.execute(status -> startWork(jobId));
        if (work == null) {
            return; // already handled, e.g. failed as stale
        }

        ConvertedFile output;
        try {
            byte[] bytes;
            try (InputStream in = storage.read(work.storageKey())) {
                bytes = in.readAllBytes();
            }
            output = work.converter().convert(bytes, work.options(), properties.conversion().limits());
            if (output.bytes().length > work.sizeLimit()) {
                throw new ConversionException("The converted file would be " + megabytes(output.bytes().length)
                        + ", over your " + megabytes(work.sizeLimit()) + " limit. Try a smaller size or lower quality.");
            }
        } catch (ConversionException e) {
            finish(jobId, null, e.getMessage());
            return;
        } catch (Exception | OutOfMemoryError e) {
            log.warn("Conversion {} failed", jobId, e);
            finish(jobId, null, GENERIC_FAILURE);
            return;
        }

        try {
            finish(jobId, output, null);
        } catch (RuntimeException e) {
            log.error("Could not store the result of conversion {}", jobId, e);
            finish(jobId, null, GENERIC_FAILURE);
        }
    }

    private Work startWork(long jobId) {
        FileConversion job = conversions.findById(jobId).orElse(null);
        if (job == null || job.getStatus() != FileConversion.Status.PENDING) {
            return null;
        }
        StoredFile source = job.getSourceFile();
        Converter converter = registry.find(source.getContentType(), job.getTargetFormat())
                .orElseThrow(() -> new IllegalStateException("No converter for job " + jobId));
        job.setStatus(FileConversion.Status.RUNNING);
        publish(job);
        return new Work(source.getStorageKey(), converter, job.options(), fileService.uploadLimitBytes(job.getOwner()));
    }

    /** Records the result (a new attachment) or the error, and tells the user. */
    private void finish(long jobId, ConvertedFile output, String error) {
        transactions.executeWithoutResult(status -> {
            FileConversion job = conversions.findById(jobId).orElse(null);
            if (job == null || job.isFinished()) {
                return;
            }
            if (output != null) {
                String name = outputName(job.getSourceFile().getOriginalName(), output.extension());
                job.setResultFile(fileService.storeConverted(job.getOwner(), name, output));
                job.setStatus(FileConversion.Status.DONE);
            } else {
                job.setStatus(FileConversion.Status.FAILED);
                job.setError(error.length() > MAX_ERROR_LENGTH ? error.substring(0, MAX_ERROR_LENGTH) : error);
            }
            job.setFinishedAt(now());
            publish(job);
        });
    }

    /** Jobs still unfinished long after they started were lost (e.g. a restart); fail them so the UI stops waiting. */
    @Scheduled(fixedDelay = 60_000, initialDelay = 60_000)
    @Transactional
    public void failStaleConversions() {
        LocalDateTime now = now();
        int failed = conversions.failUnfinishedBefore(FileConversion.Status.FAILED, UNFINISHED,
                now.minus(properties.conversion().staleAfter()), "The conversion was interrupted. Try again.", now);
        if (failed > 0) {
            log.warn("Marked {} interrupted conversions as failed", failed);
        }
    }

    private void publish(FileConversion job) {
        events.publishEvent(new UserQueueEvent(job.getOwner().getEmail(), WebSocketPublisher.QUEUE_CONVERSIONS, toResponse(job)));
    }

    private ConversionJobResponse toResponse(FileConversion job) {
        return new ConversionJobResponse(
                job.getId(),
                job.getSourceFile().getId(),
                job.getTargetFormat().id(),
                job.getStatus().name(),
                job.getResultFile() == null ? null : fileService.toAttachment(job.getResultFile()),
                job.getError(),
                job.getCreatedAt(),
                job.getFinishedAt());
    }

    /** "holiday.webp" -> "holiday.jpg"; page images of "report.pdf" -> "report-pages.zip". */
    static String outputName(String original, String extension) {
        int dot = original.lastIndexOf('.');
        String base = dot > 0 ? original.substring(0, dot) : original;
        return "zip".equals(extension) ? base + "-pages.zip" : base + "." + extension;
    }

    private static String megabytes(long bytes) {
        return bytes >= 1024 * 1024
                ? String.format(Locale.ROOT, "%.1f MB", bytes / (1024.0 * 1024.0))
                : (bytes / 1024) + " KB";
    }

    private LocalDateTime now() {
        return LocalDateTime.now(clock);
    }

    private record Work(String storageKey, Converter converter, ConversionOptions options, long sizeLimit) {
    }
}

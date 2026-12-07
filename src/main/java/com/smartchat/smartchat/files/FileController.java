package com.smartchat.smartchat.files;

import com.smartchat.smartchat.dto.AttachmentResponse;
import com.smartchat.smartchat.service.UserService;
import lombok.RequiredArgsConstructor;
import org.springframework.core.io.InputStreamResource;
import org.springframework.http.CacheControl;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RequestPart;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

import java.nio.charset.StandardCharsets;
import java.time.Duration;

/**
 * Upload: {@code POST /api/files} (authenticated), then send the returned id as the
 * {@code attachmentId} of a room message or DM.
 * Download: {@code GET /api/files/{id}?expires=&signature=}, open to anyone holding a valid
 * signed URL (see {@link FileUrlSigner}), so plain {@code <img>} and download links work.
 */
@RestController
@RequestMapping("/api/files")
@RequiredArgsConstructor
public class FileController {

    private final FileService fileService;
    private final UserService userService;

    @PostMapping(consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public ResponseEntity<AttachmentResponse> upload(@RequestPart("file") MultipartFile file,
                                                     @AuthenticationPrincipal UserDetails user) {
        AttachmentResponse attachment = fileService.uploadAttachment(file, userService.getByEmail(user.getUsername()));
        return ResponseEntity.status(HttpStatus.CREATED).body(attachment);
    }

    @GetMapping("/{fileId:\\d+}")
    public ResponseEntity<InputStreamResource> download(@PathVariable long fileId,
                                                        @RequestParam long expires,
                                                        @RequestParam String signature) {
        FileService.Download download = fileService.open(fileId, expires, signature);
        var file = download.file();

        MediaType type = MediaType.parseMediaType(file.getContentType());
        if ("text".equals(type.getType()) || type.equals(MediaType.APPLICATION_JSON)) {
            type = new MediaType(type, StandardCharsets.UTF_8);
        }
        // Images open in the browser; everything else downloads, so a document never renders in our origin.
        ContentDisposition disposition = (file.isImage() ? ContentDisposition.inline() : ContentDisposition.attachment())
                .filename(file.getOriginalName(), StandardCharsets.UTF_8)
                .build();

        return ResponseEntity.ok()
                .contentType(type)
                .contentLength(file.getSizeBytes())
                .header(HttpHeaders.CONTENT_DISPOSITION, disposition.toString())
                .eTag(file.getSha256())
                .cacheControl(CacheControl.maxAge(Duration.ofHours(1)).cachePrivate())
                // Belt and braces: never let the browser guess a different type or run anything from the file.
                .header("X-Content-Type-Options", "nosniff")
                .header("Content-Security-Policy", "default-src 'none'; img-src 'self'; style-src 'unsafe-inline'; sandbox")
                .body(new InputStreamResource(download.content()));
    }
}

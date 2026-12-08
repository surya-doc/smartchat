package com.smartchat.smartchat.files.conversion;

import com.smartchat.smartchat.dto.conversion.ConversionJobResponse;
import com.smartchat.smartchat.dto.conversion.ConversionTargetResponse;
import com.smartchat.smartchat.dto.conversion.StartConversionRequest;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/** Convert an uploaded (not yet sent) attachment to another format, right in the composer. */
@RestController
@RequiredArgsConstructor
public class ConversionController {

    private final ConversionService conversionService;

    /** The formats this upload can be converted to (an empty list if none). */
    @GetMapping("/api/files/{fileId:\\d+}/conversions")
    public List<ConversionTargetResponse> targets(@PathVariable long fileId, @AuthenticationPrincipal UserDetails user) {
        return conversionService.targets(fileId, user.getUsername());
    }

    /** Starts a conversion: 202 with the job; follow it on /user/queue/conversions or by polling. */
    @PostMapping("/api/files/{fileId:\\d+}/conversions")
    public ResponseEntity<ConversionJobResponse> start(@PathVariable long fileId,
                                                       @Valid @RequestBody StartConversionRequest request,
                                                       @AuthenticationPrincipal UserDetails user) {
        return ResponseEntity.accepted().body(conversionService.start(fileId, request, user.getUsername()));
    }

    @GetMapping("/api/conversions/{id:\\d+}")
    public ConversionJobResponse get(@PathVariable long id, @AuthenticationPrincipal UserDetails user) {
        return conversionService.get(id, user.getUsername());
    }
}

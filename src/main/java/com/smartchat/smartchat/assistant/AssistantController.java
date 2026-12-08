package com.smartchat.smartchat.assistant;

import com.smartchat.smartchat.dto.assistant.AssistantInfoResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

/** To ask SmartBot something, send a normal DM to {@code botUserId} (POST /api/dm). */
@RestController
@RequiredArgsConstructor
public class AssistantController {

    private final AssistantService assistantService;

    @GetMapping("/api/assistant")
    public AssistantInfoResponse info(@AuthenticationPrincipal UserDetails user) {
        return assistantService.info(user.getUsername());
    }
}

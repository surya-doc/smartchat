package com.smartchat.smartchat.controller.chat;

import com.smartchat.smartchat.dto.chat.ConversationResponse;
import com.smartchat.smartchat.dto.chat.DirectMessageRequest;
import com.smartchat.smartchat.dto.chat.DirectMessageResponse;
import com.smartchat.smartchat.dto.chat.EditMessageRequest;
import com.smartchat.smartchat.dto.chat.ReactionRequest;
import com.smartchat.smartchat.service.chat.DirectMessageService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

@RestController
@RequestMapping("/api/dm")
@RequiredArgsConstructor
public class DirectMessageController {

    private final DirectMessageService directMessageService;

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public DirectMessageResponse sendMessage(@Valid @RequestBody DirectMessageRequest request,
                                             @AuthenticationPrincipal UserDetails user) {
        return directMessageService.sendMessage(request, user.getUsername());
    }

    /** Everyone the user has talked to, most recent first, with unread counts. */
    @GetMapping
    public List<ConversationResponse> getConversations(@AuthenticationPrincipal UserDetails user) {
        return directMessageService.getConversations(user.getUsername());
    }

    /** Newest first, 50 per page; pass {@code before} (a message id) for older pages. */
    @GetMapping("/{userId:\\d+}")
    public List<DirectMessageResponse> getConversation(@PathVariable Long userId,
                                                       @RequestParam(required = false) Long before,
                                                       @AuthenticationPrincipal UserDetails user) {
        return directMessageService.getConversation(userId, user.getUsername(), before);
    }

    @GetMapping("/{userId:\\d+}/search")
    public List<DirectMessageResponse> search(@PathVariable Long userId,
                                              @RequestParam("q") String keyword,
                                              @AuthenticationPrincipal UserDetails user) {
        return directMessageService.searchConversation(userId, keyword, user.getUsername());
    }

    @PostMapping("/{userId:\\d+}/read")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void markAsRead(@PathVariable Long userId, @AuthenticationPrincipal UserDetails user) {
        directMessageService.markAsRead(userId, user.getUsername());
    }

    @PutMapping("/messages/{messageId}")
    public DirectMessageResponse editMessage(@PathVariable Long messageId,
                                             @Valid @RequestBody EditMessageRequest request,
                                             @AuthenticationPrincipal UserDetails user) {
        return directMessageService.editMessage(messageId, request.content(), user.getUsername());
    }

    @DeleteMapping("/messages/{messageId}")
    public DirectMessageResponse deleteMessage(@PathVariable Long messageId,
                                               @AuthenticationPrincipal UserDetails user) {
        return directMessageService.deleteMessage(messageId, user.getUsername());
    }

    @PostMapping("/messages/{messageId}/reactions")
    public DirectMessageResponse toggleReaction(@PathVariable Long messageId,
                                                @Valid @RequestBody ReactionRequest request,
                                                @AuthenticationPrincipal UserDetails user) {
        return directMessageService.toggleReaction(messageId, request.emoji(), user.getUsername());
    }
}

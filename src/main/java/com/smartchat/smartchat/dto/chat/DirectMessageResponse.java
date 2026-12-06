package com.smartchat.smartchat.dto.chat;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.LocalDateTime;
import java.util.Map;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class DirectMessageResponse {
    private Long id;
    private Long senderId;
    private String senderUsername;
    private Long receiverId;
    private String receiverUsername;
    private String content;
    private Boolean isRead;
    private LocalDateTime sentAt;
    private Boolean isEdited;
    private Boolean isDeleted;
    private Long replyToId;                    // the message being replied to, if any
    private String replyToContent;             // preview of the replied message
    private String replyToSenderUsername;
    private Map<String, Long> reactions;       // e.g. {"👍": 1, "❤️": 2}
}

package com.smartchat.smartchat.service.chat;

import com.smartchat.smartchat.dto.chat.UnreadUpdate;
import com.smartchat.smartchat.event.UserQueueEvent;
import com.smartchat.smartchat.service.UserService;
import com.smartchat.smartchat.websocket.WebSocketPublisher;
import lombok.RequiredArgsConstructor;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;
import org.springframework.data.redis.core.script.RedisScript;
import org.springframework.stereotype.Service;

import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Unread message counts per user and room, stored in Redis:
 * hash {@code smartchat:unread:{userId}}, field = roomId, value = count.
 * <p>
 * Counts are incremented by the Kafka consumer (asynchronously, so sending a message stays fast)
 * and reset when the user opens the room. Every change is pushed to the user's
 * {@code /user/queue/unread}, so badges update live in every open tab.
 */
@Service
@RequiredArgsConstructor
public class UnreadService {

    private static final Duration DEDUP_TTL = Duration.ofDays(7);

    /**
     * Idempotent increment in one atomic step: "first time we see this eventId?" and
     * "add 1 for every recipient" either both happen or neither does. Doing them as separate
     * commands would double-count (or lose) an event when the app crashes in between.
     * KEYS[1] = dedup key, KEYS[2..n] = unread hashes. ARGV[1] = dedup TTL (ms), ARGV[2] = room id.
     * Returns {1, newCount1, newCount2, ...} (counts in KEYS order) for a new event, or {0} for a duplicate.
     * The script always returns a list: a list-typed script that returns nil reaches Java as [null], not null.
     */
    @SuppressWarnings("rawtypes")
    private static final RedisScript<List> COUNT_ONCE = new DefaultRedisScript<>("""
            if redis.call('SET', KEYS[1], '1', 'NX', 'PX', ARGV[1]) then
                local result = {1}
                for i = 2, #KEYS do
                    result[#result + 1] = redis.call('HINCRBY', KEYS[i], ARGV[2], 1)
                end
                return result
            end
            return {0}
            """, List.class);

    private final StringRedisTemplate redis;
    private final UserService userService;
    private final RoomAccessService roomAccessService;
    private final ApplicationEventPublisher eventPublisher;

    /**
     * Adds one unread message for each recipient and pushes their new counts.
     *
     * @param recipients userId -> email of everyone who hasn't seen the message
     * @return false if this event was already counted (a redelivery); nothing is pushed then
     */
    public boolean countNewMessage(String eventId, Long roomId, Map<Long, String> recipients) {
        List<Long> userIds = new ArrayList<>(recipients.keySet());
        List<String> keys = new ArrayList<>();
        keys.add("smartchat:processed:unread:" + eventId);
        userIds.forEach(id -> keys.add(unreadKey(id)));

        List<?> result = redis.execute(COUNT_ONCE, keys, String.valueOf(DEDUP_TTL.toMillis()), String.valueOf(roomId));
        if (result == null || result.isEmpty() || toLong(result.get(0)) != 1) {
            return false;
        }
        for (int i = 0; i < userIds.size() && i + 1 < result.size(); i++) {
            pushCount(recipients.get(userIds.get(i)), roomId, toLong(result.get(i + 1)));
        }
        return true;
    }

    /** roomId -> unread count, only for rooms with something unread. */
    public Map<Long, Long> getUnreadCounts(String email) {
        Long userId = userService.getByEmail(email).getId();
        Map<Object, Object> raw = redis.opsForHash().entries(unreadKey(userId));

        Map<Long, Long> counts = new LinkedHashMap<>();
        raw.forEach((room, count) -> counts.put(Long.valueOf(room.toString()), Long.valueOf(count.toString())));
        return counts;
    }

    public void markRoomRead(Long roomId, String email) {
        roomAccessService.requireActiveMember(roomId, email);
        Long userId = userService.getByEmail(email).getId();
        redis.opsForHash().delete(unreadKey(userId), String.valueOf(roomId));
        // Clears the badge in the user's other tabs and devices too.
        pushCount(email, roomId, 0);
    }

    private void pushCount(String email, Long roomId, long count) {
        eventPublisher.publishEvent(new UserQueueEvent(email, WebSocketPublisher.QUEUE_UNREAD, new UnreadUpdate(roomId, count)));
    }

    private static long toLong(Object value) {
        return value instanceof Number number ? number.longValue() : Long.parseLong(String.valueOf(value));
    }

    private static String unreadKey(Long userId) {
        return "smartchat:unread:" + userId;
    }
}

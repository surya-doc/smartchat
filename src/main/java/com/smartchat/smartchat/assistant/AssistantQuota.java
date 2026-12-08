package com.smartchat.smartchat.assistant;

import com.smartchat.smartchat.config.AppProperties;
import com.smartchat.smartchat.entity.User;
import com.smartchat.smartchat.exception.TooManyRequestsException;
import lombok.RequiredArgsConstructor;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;
import org.springframework.data.redis.core.script.RedisScript;
import org.springframework.stereotype.Component;

import java.time.Clock;
import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.List;

/**
 * How many questions each user may ask the assistant per day (UTC). Free AI tiers have daily
 * limits too, so this keeps one user from using up everyone's share. Premium gets more.
 * Counters live in Redis, shared by all instances, and expire on their own.
 */
@Component
@RequiredArgsConstructor
public class AssistantQuota {

    private static final RedisScript<Long> INCREMENT_WITH_EXPIRY = new DefaultRedisScript<>("""
            local current = redis.call('INCR', KEYS[1])
            if current == 1 then
                redis.call('PEXPIRE', KEYS[1], ARGV[1])
            end
            return current
            """, Long.class);
    private static final long KEY_TTL_MS = Duration.ofHours(48).toMillis();

    private final StringRedisTemplate redis;
    private final AppProperties properties;
    private final Clock clock;

    public int dailyLimit(User user) {
        AppProperties.Assistant settings = properties.assistant();
        return user.isPremium(LocalDateTime.now(clock)) ? settings.premiumDailyMessages() : settings.freeDailyMessages();
    }

    public long usedToday(User user) {
        String value = redis.opsForValue().get(key(user));
        return value == null ? 0 : Long.parseLong(value);
    }

    /** Counts one question, or refuses with 429 when today's are used up. */
    public void consume(User user) {
        int limit = dailyLimit(user);
        String key = key(user);
        Long count = redis.execute(INCREMENT_WITH_EXPIRY, List.of(key), String.valueOf(KEY_TTL_MS));
        if (count != null && count > limit) {
            redis.opsForValue().decrement(key); // a refused question doesn't count
            String upsell = user.isPremium(LocalDateTime.now(clock))
                    ? ""
                    : " Premium raises the limit to " + properties.assistant().premiumDailyMessages() + " a day.";
            throw new TooManyRequestsException("You've used all " + limit + " of today's questions to SmartBot."
                    + upsell + " The count resets at midnight UTC.", secondsUntilReset());
        }
    }

    /** When today's count resets. */
    public LocalDateTime resetsAt() {
        return today().plusDays(1).atStartOfDay();
    }

    private long secondsUntilReset() {
        return Math.max(1, Duration.between(LocalDateTime.now(clock.withZone(ZoneOffset.UTC)), resetsAt()).toSeconds());
    }

    private LocalDate today() {
        return LocalDate.now(clock.withZone(ZoneOffset.UTC));
    }

    private String key(User user) {
        return "smartchat:assistant:questions:" + user.getId() + ":" + today();
    }
}

package com.smartchat.smartchat.assistant;

import com.smartchat.smartchat.entity.User;
import com.smartchat.smartchat.repository.UserRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.util.Optional;

/** Finds the assistant's user account ("smartbot", flagged is_bot by the migrations). */
@Component
@RequiredArgsConstructor
public class AssistantBot {

    private final UserRepository userRepository;
    private volatile Long cachedId;

    /** Empty only if the bot account was deleted from the database. */
    public Optional<User> find() {
        Long id = cachedId;
        if (id != null) {
            Optional<User> bot = userRepository.findById(id);
            if (bot.isPresent()) {
                return bot;
            }
        }
        Optional<User> bot = userRepository.findFirstByBotTrueOrderByIdAsc();
        cachedId = bot.map(User::getId).orElse(null);
        return bot;
    }

    public User require() {
        return find().orElseThrow(() -> new IllegalStateException("The assistant's user account (is_bot = TRUE) is missing"));
    }
}

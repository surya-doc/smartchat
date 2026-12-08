package com.smartchat.smartchat.assistant;

import com.smartchat.smartchat.config.AppProperties;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import tools.jackson.databind.json.JsonMapper;

@Slf4j
@Configuration
public class AssistantConfig {

    /** A real model when ASSISTANT_BASE_URL and ASSISTANT_MODEL are set, otherwise the setup guide. */
    @Bean
    public AssistantModel assistantModel(AppProperties properties, JsonMapper jsonMapper) {
        AppProperties.Assistant settings = properties.assistant();
        if (!settings.modelConfigured()) {
            log.info("AI assistant: no model configured (ASSISTANT_BASE_URL / ASSISTANT_MODEL); it will reply with setup instructions");
            return new SetupGuideModel();
        }
        OpenAiCompatibleModel model = new OpenAiCompatibleModel(settings, jsonMapper);
        log.info("AI assistant: using {}", model.displayName());
        return model;
    }
}

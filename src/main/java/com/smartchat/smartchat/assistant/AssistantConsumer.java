package com.smartchat.smartchat.assistant;

import com.smartchat.smartchat.messaging.KafkaTopics;
import lombok.RequiredArgsConstructor;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;
import tools.jackson.databind.json.JsonMapper;

/**
 * Answers questions from {@code chat.assistant-requests}.
 * <ul>
 *   <li>{@code concurrency}: how many answers this instance writes at once (each call to the
 *       model can take a while, especially on a local CPU model).</li>
 *   <li>{@code max.poll.records=1}: take one question at a time, so a slow answer never holds a
 *       batch of other people's questions past Kafka's poll timeout.</li>
 * </ul>
 * Model failures are answered with an apology, not thrown, so only real infrastructure errors
 * (database down) are retried and end up in the .DLT topic.
 */
@Component
@RequiredArgsConstructor
public class AssistantConsumer {

    private final AssistantService assistantService;
    private final JsonMapper jsonMapper;

    @KafkaListener(topics = KafkaTopics.ASSISTANT_REQUESTS, groupId = "assistant",
            concurrency = "${app.assistant.concurrency}",
            properties = {"max.poll.records=1", "max.poll.interval.ms=600000"})
    public void onQuestion(ConsumerRecord<String, String> record) {
        // A parse error is not retried: the error handler sends the record straight to the DLT.
        AssistantRequestEvent event = jsonMapper.readValue(record.value(), AssistantRequestEvent.class);
        assistantService.answer(event);
    }
}

package com.smartchat.smartchat;

import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.context.annotation.Bean;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.kafka.KafkaContainer;
import org.testcontainers.mysql.MySQLContainer;
import org.testcontainers.utility.DockerImageName;

/**
 * Starts real MySQL, Redis and Kafka in Docker for the tests. {@code @ServiceConnection} points
 * the DataSource, the Redis client and the Kafka clients at them automatically, so migrations,
 * Redis commands, producers and consumers run exactly as in production.
 */
@TestConfiguration(proxyBeanMethods = false)
public class TestcontainersConfiguration {

    @Bean
    @ServiceConnection
    MySQLContainer mysqlContainer() {
        return new MySQLContainer(DockerImageName.parse("mysql:8.4"));
    }

    /**
     * The Kafka container waits for Testcontainers to copy in its start script and then runs it.
     * On a slow Docker host the script can be run while it is still being written, and the
     * container exits with "Text file busy" (exit code 126). Retrying with a fresh container
     * avoids failing the whole test suite on that race.
     */
    @Bean
    @ServiceConnection
    KafkaContainer kafkaContainer() {
        return new KafkaContainer(DockerImageName.parse("apache/kafka:4.1.0")).withStartupAttempts(3);
    }

    @Bean
    @ServiceConnection(name = "redis")
    GenericContainer<?> redisContainer() {
        return new GenericContainer<>(DockerImageName.parse("redis:7.4-alpine")).withExposedPorts(6379);
    }
}

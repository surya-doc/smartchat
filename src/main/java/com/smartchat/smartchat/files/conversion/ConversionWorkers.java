package com.smartchat.smartchat.files.conversion;

import com.smartchat.smartchat.config.AppProperties;
import org.springframework.beans.factory.DisposableBean;
import org.springframework.stereotype.Component;

import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ThreadFactory;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * The threads conversions run on: a fixed number with a bounded queue, so a burst of requests
 * waits its turn instead of using all the memory and CPU, and a full queue is refused.
 *
 * <p>Deliberately not a Spring {@code Executor} bean: one would replace Spring Boot's default
 * task executor, which other parts of the app may use.
 */
@Component
public class ConversionWorkers implements DisposableBean {

    private final ThreadPoolExecutor executor;

    public ConversionWorkers(AppProperties properties) {
        AppProperties.Conversion settings = properties.conversion();
        AtomicInteger count = new AtomicInteger();
        ThreadFactory threads = task -> {
            Thread thread = new Thread(task, "conversion-" + count.incrementAndGet());
            thread.setDaemon(false);
            return thread;
        };
        executor = new ThreadPoolExecutor(settings.threads(), settings.threads(), 0, TimeUnit.MILLISECONDS,
                new ArrayBlockingQueue<>(settings.queueCapacity()), threads, new ThreadPoolExecutor.AbortPolicy());
    }

    /** @throws RejectedExecutionException when every thread is busy and the queue is full */
    public void submit(Runnable task) {
        executor.execute(task);
    }

    /** Lets running conversions finish (briefly) when the app shuts down. */
    @Override
    public void destroy() throws InterruptedException {
        executor.shutdown();
        if (!executor.awaitTermination(30, TimeUnit.SECONDS)) {
            executor.shutdownNow();
        }
    }
}

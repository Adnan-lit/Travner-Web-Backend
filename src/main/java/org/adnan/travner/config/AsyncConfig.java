package org.adnan.travner.config;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableAsync;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;

/**
 * Enables {@code @Async} for outbound email.
 *
 * <p>The STOMP broker registers its own executors, so an unqualified {@code @Async} cannot pick one and
 * Spring falls back to a new thread per call. Email uses this named, bounded pool instead.
 */
@Configuration
@EnableAsync
public class AsyncConfig {

    public static final String EMAIL_EXECUTOR = "emailExecutor";

    @Bean(name = EMAIL_EXECUTOR)
    public ThreadPoolTaskExecutor emailExecutor() {
        ThreadPoolTaskExecutor executor = new ThreadPoolTaskExecutor();
        executor.setCorePoolSize(2);
        executor.setMaxPoolSize(4);
        // Email sends are slow but rare; a short queue absorbs bursts without unbounded memory.
        executor.setQueueCapacity(200);
        executor.setThreadNamePrefix("email-");
        executor.setWaitForTasksToCompleteOnShutdown(true);
        executor.setAwaitTerminationSeconds(20);
        return executor;
    }
}

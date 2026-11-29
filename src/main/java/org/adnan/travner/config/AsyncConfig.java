package org.adnan.travner.config;

import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableAsync;

/** Enables {@code @Async} (used for outbound email) on Boot's bounded task executor. */
@Configuration
@EnableAsync
public class AsyncConfig {
}

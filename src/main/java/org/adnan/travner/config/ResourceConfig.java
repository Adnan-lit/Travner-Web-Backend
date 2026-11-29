package org.adnan.travner.config;

import org.adnan.travner.web.ValidObjectIdArgumentResolver;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.method.support.HandlerMethodArgumentResolver;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

import java.util.List;

@Configuration
public class ResourceConfig implements WebMvcConfigurer {

    @Override
    public void addArgumentResolvers(@org.springframework.lang.NonNull List<HandlerMethodArgumentResolver> resolvers) {
        resolvers.add(new ValidObjectIdArgumentResolver());
    }
}

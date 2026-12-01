package org.adnan.travner.config;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.config.YamlPropertiesFactoryBean;
import org.springframework.context.annotation.Profile;
import org.springframework.core.io.ClassPathResource;

import java.util.Properties;

import static org.assertj.core.api.Assertions.assertThat;

class SeedingProfileTest {

    @Test
    void demoSeederNeverRunsInTests() {
        Profile profile = DataSeeder.class.getAnnotation(Profile.class);

        assertThat(profile).as("DataSeeder must be profile-gated").isNotNull();
        assertThat(profile.value()).containsExactly("!test");
    }

    @Test
    void productionIsOptInAndDemoAccountsHaveNoKnownPassword() {
        YamlPropertiesFactoryBean yaml = new YamlPropertiesFactoryBean();
        yaml.setResources(new ClassPathResource("application-prod.yml"));
        Properties prod = yaml.getObject();

        assertThat(prod.getProperty("app.demo-content.enabled")).isEqualTo("${DEMO_CONTENT_ENABLED:false}");
        assertThat(prod.getProperty("app.demo-content.password")).isEqualTo("${DEMO_CONTENT_PASSWORD:}");
    }
}

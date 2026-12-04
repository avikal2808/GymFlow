package com.gymflow.backend;

import com.gymflow.backend.config.PlatformAdminBootstrap;
import com.gymflow.backend.config.PlatformAdminRecovery;
import com.gymflow.backend.repository.AppUserRepository;
import com.gymflow.backend.seed.DemoDataSeeder;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.ApplicationContext;
import org.springframework.core.env.Environment;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.web.context.WebApplicationContext;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Proves the one-off jobs are doubly opt-in: even inside the non-web
 * {@code bootstrap} profile, neither job is registered unless its own flag is
 * {@code true}. This is the behaviour an operator gets by accidentally setting
 * {@code SPRING_PROFILES_ACTIVE=bootstrap} without the enable flag.
 *
 * <p>Runs on the fast H2 test profile: with both jobs disabled no PostgreSQL
 * specific SQL is reached.</p>
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.NONE)
@ActiveProfiles({"test", "bootstrap"})
class PlatformAdminProfileGatingIT {

    @Autowired
    private ApplicationContext context;
    @Autowired
    private Environment environment;
    @Autowired
    private AppUserRepository userRepository;

    @Test
    void neitherJobRunsWhenItsFlagIsNotEnabled() {
        assertThat(context.getBeanNamesForType(PlatformAdminBootstrap.class)).isEmpty();
        assertThat(context.getBeanNamesForType(PlatformAdminRecovery.class)).isEmpty();
        assertThat(userRepository.count()).isZero();
    }

    @Test
    void theBootstrapProfileStartsNoHttpServer() {
        assertThat(context).isNotInstanceOf(WebApplicationContext.class);
        assertThat(environment.getProperty("spring.main.web-application-type")).isEqualTo("none");
    }

    @Test
    void demoSeedingStaysDisabled() {
        assertThat(environment.getProperty("gymflow.seed.enabled", Boolean.class)).isFalse();
        assertThat(context.getBeanNamesForType(DemoDataSeeder.class)).isEmpty();
    }
}

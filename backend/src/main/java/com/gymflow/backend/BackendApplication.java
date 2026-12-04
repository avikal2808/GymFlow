package com.gymflow.backend;

import com.gymflow.backend.config.GymFlowProperties;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.security.autoconfigure.UserDetailsServiceAutoConfiguration;

@SpringBootApplication(exclude = UserDetailsServiceAutoConfiguration.class)
@EnableConfigurationProperties(GymFlowProperties.class)
public class BackendApplication {

    private static final Logger log = LoggerFactory.getLogger(BackendApplication.class);

    public static void main(String[] args) {
        try {
            SpringApplication.run(BackendApplication.class, args);
        } catch (Throwable ex) {
            // Report a non-zero process exit code so orchestrators (Render Job,
            // `docker run`) see the failure. Spring Boot has already logged the
            // full failure report; only the exit code is added here.
            log.error("GymFlow startup failed; exiting with code 1");
            System.exit(1);
        }
    }
}

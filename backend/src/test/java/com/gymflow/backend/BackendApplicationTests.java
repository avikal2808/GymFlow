package com.gymflow.backend;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Boots the full application context with the H2 test profile. Catches wiring,
 * entity mapping and repository-query problems early.
 */
class BackendApplicationTests extends IntegrationTestSupport {

    @Test
    void contextLoads() {
        assertThat(webApplicationContext).isNotNull();
    }
}

package com.gymflow.backend.config;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.time.Clock;
import java.time.ZoneId;

/**
 * Business dates ("today", "this month's collection") are evaluated in the gym
 * operator's timezone, which is configurable and defaults to Asia/Kolkata.
 */
@Configuration
public class TimeConfig {

    @Bean
    public ZoneId appZoneId(GymFlowProperties properties) {
        return ZoneId.of(properties.timezone());
    }

    @Bean
    public Clock appClock(ZoneId appZoneId) {
        return Clock.system(appZoneId);
    }
}

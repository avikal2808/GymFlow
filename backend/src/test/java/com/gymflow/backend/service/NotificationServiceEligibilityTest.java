package com.gymflow.backend.service;

import com.gymflow.backend.common.ApiException;
import com.gymflow.backend.domain.Gym;
import com.gymflow.backend.domain.SubscriptionStatus;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.time.Instant;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * The batch endpoint's subscription gate must be the exact inverse of
 * {@link GymService#assertWritable}: a gym that may be written to is a gym whose
 * reminder automation may run, with no additional rules.
 */
class NotificationServiceEligibilityTest {

    private final GymService gymService = new GymService(null, null, null, null, null, null, null);

    @Test
    void subscriptionGateMatchesAssertWritableAcrossTheMatrix() {
        Instant now = Instant.now();
        for (SubscriptionStatus status : SubscriptionStatus.values()) {
            for (Instant grace : new Instant[]{null,
                    now.minus(Duration.ofMinutes(5)), now.plus(Duration.ofMinutes(5))}) {
                Gym gym = gym(status, grace);
                assertThat(NotificationService.isSubscriptionEligible(gym, now))
                        .as("status=%s grace=%s", status, grace)
                        .isEqualTo(!assertWritableRejects(gym));
            }
        }
    }

    @Test
    void trialIsEligibleRegardlessOfTrialEndsAt() {
        Gym gym = gym(SubscriptionStatus.TRIAL, null);
        gym.setTrialEndsAt(Instant.now().minus(Duration.ofDays(30)));

        assertThat(NotificationService.isSubscriptionEligible(gym, Instant.now())).isTrue();
    }

    @Test
    void pastDueGraceBoundaryIsInclusiveOnEquality() {
        Instant now = Instant.now();

        assertThat(NotificationService.isSubscriptionEligible(gym(SubscriptionStatus.PAST_DUE, now), now))
                .as("now == graceEndsAt is eligible")
                .isTrue();
        assertThat(NotificationService
                .isSubscriptionEligible(gym(SubscriptionStatus.PAST_DUE, now.plusNanos(1)), now))
                .as("now just before graceEndsAt is eligible")
                .isTrue();
        assertThat(NotificationService
                .isSubscriptionEligible(gym(SubscriptionStatus.PAST_DUE, now.minusNanos(1)), now))
                .as("now just after graceEndsAt is excluded")
                .isFalse();
    }

    private boolean assertWritableRejects(Gym gym) {
        try {
            gymService.assertWritable(gym);
            return false;
        } catch (ApiException ex) {
            return true;
        }
    }

    private static Gym gym(SubscriptionStatus status, Instant graceEndsAt) {
        Gym gym = new Gym();
        gym.setSubscriptionStatus(status);
        gym.setGraceEndsAt(graceEndsAt);
        return gym;
    }
}

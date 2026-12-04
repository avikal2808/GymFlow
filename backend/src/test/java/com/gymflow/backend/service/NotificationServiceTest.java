package com.gymflow.backend.service;

import com.gymflow.backend.common.ApiException;
import com.gymflow.backend.config.GymFlowProperties;
import com.gymflow.backend.domain.NotificationType;
import com.gymflow.backend.repository.GymRepository;
import com.gymflow.backend.repository.MemberRepository;
import com.gymflow.backend.repository.MembershipRepository;
import com.gymflow.backend.repository.NotificationLogRepository;
import com.gymflow.backend.web.dto.InternalDtos;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Duration;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowableOfType;
import static org.mockito.Mockito.verifyNoInteractions;

/**
 * The paid-messaging kill switch must reject the transitional record flow before
 * any tenant or wallet data is touched.
 */
@ExtendWith(MockitoExtension.class)
class NotificationServiceTest {

    @Mock
    private GymRepository gymRepository;
    @Mock
    private MemberRepository memberRepository;
    @Mock
    private MembershipRepository membershipRepository;
    @Mock
    private NotificationLogRepository notificationLogRepository;
    @Mock
    private WalletService walletService;

    @Test
    void paidMessagingDisabledRejectsRecordWithoutSideEffects() {
        GymFlowProperties properties = properties(false);
        NotificationService service = new NotificationService(gymRepository, memberRepository,
                membershipRepository, notificationLogRepository, walletService, properties, Clock.systemUTC());

        InternalDtos.RecordNotificationRequest request = new InternalDtos.RecordNotificationRequest(
                UUID.randomUUID(), UUID.randomUUID(), null, NotificationType.EXPIRY_7D,
                "gymflow_expiry_7d", null, "key-1", null, null);

        ApiException exception = catchThrowableOfType(() -> service.record(request), ApiException.class);

        assertThat(exception.code()).isEqualTo("PAID_MESSAGING_DISABLED");
        assertThat(exception.status().value()).isEqualTo(503);
        verifyNoInteractions(gymRepository, memberRepository, membershipRepository,
                notificationLogRepository, walletService);
    }

    private static GymFlowProperties properties(boolean paidMessagingEnabled) {
        return new GymFlowProperties(
                "Asia/Kolkata",
                new GymFlowProperties.Jwt("test-secret-key-that-is-long-enough-1", "gymflow",
                        Duration.ofMinutes(30), Duration.ofDays(30)),
                new GymFlowProperties.Internal("internal-key"),
                new GymFlowProperties.Whatsapp("verify", "secret",
                        new BigDecimal("0.85"), new BigDecimal("50.00"), paidMessagingEnabled),
                new GymFlowProperties.Cors(List.of()),
                new GymFlowProperties.Seed(false),
                null);
    }
}

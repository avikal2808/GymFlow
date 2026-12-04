package com.gymflow.backend.service;

import com.gymflow.backend.common.ApiException;
import com.gymflow.backend.common.MoneyUtils;
import com.gymflow.backend.domain.AppUser;
import com.gymflow.backend.domain.Gym;
import com.gymflow.backend.domain.GymTier;
import com.gymflow.backend.domain.MessageWallet;
import com.gymflow.backend.domain.Role;
import com.gymflow.backend.domain.SubscriptionStatus;
import com.gymflow.backend.domain.WalletTransaction;
import com.gymflow.backend.domain.WalletTransactionType;
import com.gymflow.backend.repository.AppUserRepository;
import com.gymflow.backend.repository.GymRepository;
import com.gymflow.backend.repository.MemberRepository;
import com.gymflow.backend.repository.MessageWalletRepository;
import com.gymflow.backend.repository.WalletTransactionRepository;
import com.gymflow.backend.security.SecurityUtils;
import com.gymflow.backend.web.dto.GymDtos;
import com.gymflow.backend.web.dto.InternalDtos;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.util.UUID;

@Service
public class GymService {

    private final GymRepository gymRepository;
    private final AppUserRepository userRepository;
    private final MemberRepository memberRepository;
    private final MessageWalletRepository walletRepository;
    private final WalletTransactionRepository walletTransactionRepository;
    private final PasswordEncoder passwordEncoder;
    private final SubscriptionLifecycleService subscriptionLifecycleService;

    public GymService(GymRepository gymRepository,
                      AppUserRepository userRepository,
                      MemberRepository memberRepository,
                      MessageWalletRepository walletRepository,
                      WalletTransactionRepository walletTransactionRepository,
                      PasswordEncoder passwordEncoder,
                      SubscriptionLifecycleService subscriptionLifecycleService) {
        this.gymRepository = gymRepository;
        this.userRepository = userRepository;
        this.memberRepository = memberRepository;
        this.walletRepository = walletRepository;
        this.walletTransactionRepository = walletTransactionRepository;
        this.passwordEncoder = passwordEncoder;
        this.subscriptionLifecycleService = subscriptionLifecycleService;
    }

    @Transactional(readOnly = true)
    public Gym currentGym() {
        return gymRepository.findById(SecurityUtils.requireGymId())
                .orElseThrow(() -> ApiException.notFound("GYM_NOT_FOUND", "Gym account not found"));
    }

    @Transactional(readOnly = true)
    public Gym requireCurrentWritableGym() {
        Gym gym = currentGym();
        assertWritable(gym);
        return gym;
    }

    public void assertWritable(Gym gym) {
        SubscriptionStatus status = gym.getSubscriptionStatus();
        if (status == SubscriptionStatus.SUSPENDED || status == SubscriptionStatus.CANCELLED) {
            throw ApiException.paymentRequired("SUBSCRIPTION_SUSPENDED",
                    "This gym's GymFlow subscription is suspended. Existing data remains available for export, "
                            + "but changes are paused until the subscription is renewed.");
        }
        if (status == SubscriptionStatus.PAST_DUE && gym.getGraceEndsAt() != null
                && Instant.now().isAfter(gym.getGraceEndsAt())) {
            throw ApiException.paymentRequired("SUBSCRIPTION_GRACE_EXPIRED",
                    "The subscription grace period has ended. Renew the GymFlow subscription to resume changes.");
        }
    }

    @Transactional(readOnly = true)
    public GymDtos.GymResponse profile() {
        return GymDtos.GymResponse.from(currentGym());
    }

    @Transactional
    public GymDtos.GymResponse updateProfile(GymDtos.UpdateGymRequest request) {
        Gym gym = requireCurrentWritableGym();
        gym.setName(request.name().trim());
        gym.setOwnerName(request.ownerName().trim());
        gym.setPhone(trimToNull(request.phone()));
        gym.setEmail(lowerOrNull(request.email()));
        gym.setAddress(trimToNull(request.address()));
        gym.setCity(trimToNull(request.city()));
        gym.setWhatsappNumber(trimToNull(request.whatsappNumber()));
        if (request.whatsappConnected() != null) {
            gym.setWhatsappConnected(request.whatsappConnected());
        }
        gymRepository.save(gym);
        return GymDtos.GymResponse.from(gym);
    }

    @Transactional(readOnly = true)
    public GymDtos.GymUsageResponse usage() {
        Gym gym = currentGym();
        long used = memberRepository.countByGymIdAndArchivedFalse(gym.getId());
        return new GymDtos.GymUsageResponse(
                gym.getId(),
                gym.getTier().name(),
                gym.getActiveMemberLimit(),
                used,
                Math.max(0, gym.getActiveMemberLimit() - used),
                gym.getSubscriptionStatus().name(),
                gym.getTrialEndsAt(),
                gym.getGraceEndsAt(),
                isWritable(gym));
    }

    @Transactional
    public InternalDtos.CreateGymResponse createGym(InternalDtos.CreateGymRequest request) {
        String email = request.email().trim().toLowerCase();
        if (userRepository.existsByEmailIgnoreCase(email)) {
            throw ApiException.conflict("EMAIL_ALREADY_REGISTERED",
                    "An account with this email address already exists");
        }
        GymTier tier = request.tier() == null ? GymTier.STARTER : request.tier();
        Instant now = Instant.now();

        Gym gym = new Gym();
        gym.setName(request.gymName().trim());
        gym.setOwnerName(request.ownerName().trim());
        gym.setPhone(trimToNull(request.phone()));
        gym.setCity(trimToNull(request.city()));
        gym.setEmail(email);
        gym.applyTier(tier);
        gym.setSubscriptionStatus(SubscriptionStatus.TRIAL);
        gym.setTrialEndsAt(now.plus(Duration.ofDays(14)));
        gymRepository.save(gym);

        AppUser owner = new AppUser();
        owner.setGym(gym);
        owner.setName(request.ownerName().trim());
        owner.setEmail(email);
        owner.setPasswordHash(passwordEncoder.encode(request.password()));
        owner.setRole(Role.OWNER);
        owner.setActive(true);
        userRepository.save(owner);

        BigDecimal openingBalance = MoneyUtils.moneyOrZero(request.walletBalance());
        MessageWallet wallet = new MessageWallet(gym.getId(), openingBalance);
        walletRepository.save(wallet);
        if (openingBalance.signum() > 0) {
            walletTransactionRepository.save(walletTransaction(
                    gym.getId(), WalletTransactionType.TOP_UP, openingBalance, openingBalance,
                    "Opening wallet balance", "ONBOARDING", owner.getId()));
        }

        return new InternalDtos.CreateGymResponse(
                gym.getId(), owner.getId(), email, gym.getTier().name(), gym.getActiveMemberLimit(),
                gym.getSubscriptionStatus().name());
    }

    /**
     * Internal service-to-service subscription update. Delegates all status/tier
     * and grace/tier validation to {@link SubscriptionLifecycleService} (the single
     * authoritative lifecycle) and is attributed to {@code SYSTEM}. No subscription
     * state is mutated directly here.
     */
    @Transactional
    public InternalDtos.InternalGymResponse updateSubscription(UUID gymId,
                                                               InternalDtos.UpdateSubscriptionRequest request) {
        Gym gym = subscriptionLifecycleService.applySystemChange(gymId,
                new SubscriptionLifecycleService.Change(
                        request.status(), request.tier(), request.graceEndsAt(), request.reason()));
        BigDecimal walletBalance = walletRepository.findById(gymId)
                .map(MessageWallet::getBalance)
                .orElse(MoneyUtils.ZERO);
        return new InternalDtos.InternalGymResponse(
                gym.getId(), gym.getName(), gym.getOwnerName(), gym.getEmail(), gym.getTier().name(),
                gym.getSubscriptionStatus().name(), gym.getActiveMemberLimit(), gym.getTrialEndsAt(),
                MoneyUtils.moneyOrZero(walletBalance));
    }

    @Transactional(readOnly = true)
    public InternalDtos.InternalGymResponse internalGym(UUID gymId) {
        Gym gym = gymRepository.findById(gymId)
                .orElseThrow(() -> ApiException.notFound("GYM_NOT_FOUND", "Gym account not found"));
        BigDecimal walletBalance = walletRepository.findById(gymId)
                .map(MessageWallet::getBalance)
                .orElse(MoneyUtils.ZERO);
        return new InternalDtos.InternalGymResponse(
                gym.getId(), gym.getName(), gym.getOwnerName(), gym.getEmail(), gym.getTier().name(),
                gym.getSubscriptionStatus().name(), gym.getActiveMemberLimit(), gym.getTrialEndsAt(),
                MoneyUtils.moneyOrZero(walletBalance));
    }

    public boolean isWritable(Gym gym) {
        try {
            assertWritable(gym);
            return true;
        } catch (ApiException ex) {
            return false;
        }
    }

    private WalletTransaction walletTransaction(UUID gymId, WalletTransactionType type, BigDecimal amount,
                                                BigDecimal balanceAfter, String description, String reference,
                                                UUID createdBy) {
        WalletTransaction transaction = new WalletTransaction();
        transaction.setGymId(gymId);
        transaction.setType(type);
        transaction.setAmount(MoneyUtils.money(amount));
        transaction.setBalanceAfter(MoneyUtils.money(balanceAfter));
        transaction.setDescription(description);
        transaction.setReference(reference);
        transaction.setCreatedBy(createdBy);
        return transaction;
    }

    private static String trimToNull(String value) {
        if (value == null) {
            return null;
        }
        String trimmed = value.trim();
        return trimmed.isEmpty() ? null : trimmed;
    }

    private static String lowerOrNull(String value) {
        String trimmed = trimToNull(value);
        return trimmed == null ? null : trimmed.toLowerCase();
    }
}

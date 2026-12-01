package com.gymflow.backend.seed;

import com.gymflow.backend.config.GymFlowProperties;
import com.gymflow.backend.domain.Gender;
import com.gymflow.backend.domain.Gym;
import com.gymflow.backend.domain.GymTier;
import com.gymflow.backend.domain.Member;
import com.gymflow.backend.domain.Membership;
import com.gymflow.backend.domain.MembershipPlan;
import com.gymflow.backend.domain.NotificationType;
import com.gymflow.backend.domain.Payment;
import com.gymflow.backend.domain.PaymentMethod;
import com.gymflow.backend.repository.GymRepository;
import com.gymflow.backend.repository.MemberRepository;
import com.gymflow.backend.repository.MembershipPlanRepository;
import com.gymflow.backend.repository.MembershipRepository;
import com.gymflow.backend.repository.PaymentRepository;
import com.gymflow.backend.service.GymService;
import com.gymflow.backend.service.MembershipDateCalculator;
import com.gymflow.backend.service.NotificationService;
import com.gymflow.backend.web.dto.InternalDtos;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

/**
 * Seeds a realistic demo tenant for the local profile so the frontend team can
 * integrate immediately.
 *
 * <p>Demo owner: {@code owner@gymflow.app} / {@code Password123!}</p>
 */
@Component
@ConditionalOnProperty(prefix = "gymflow.seed", name = "enabled", havingValue = "true")
public class DemoDataSeeder implements ApplicationRunner {

    private static final Logger log = LoggerFactory.getLogger(DemoDataSeeder.class);

    private final GymRepository gymRepository;
    private final MemberRepository memberRepository;
    private final MembershipPlanRepository planRepository;
    private final MembershipRepository membershipRepository;
    private final PaymentRepository paymentRepository;
    private final GymService gymService;
    private final NotificationService notificationService;
    private final MembershipDateCalculator dateCalculator;
    private final GymFlowProperties properties;
    private final Clock clock;

    public DemoDataSeeder(GymRepository gymRepository,
                          MemberRepository memberRepository,
                          MembershipPlanRepository planRepository,
                          MembershipRepository membershipRepository,
                          PaymentRepository paymentRepository,
                          GymService gymService,
                          NotificationService notificationService,
                          MembershipDateCalculator dateCalculator,
                          GymFlowProperties properties,
                          Clock clock) {
        this.gymRepository = gymRepository;
        this.memberRepository = memberRepository;
        this.planRepository = planRepository;
        this.membershipRepository = membershipRepository;
        this.paymentRepository = paymentRepository;
        this.gymService = gymService;
        this.notificationService = notificationService;
        this.dateCalculator = dateCalculator;
        this.properties = properties;
        this.clock = clock;
    }

    @Override
    @Transactional
    public void run(ApplicationArguments args) {
        if (gymRepository.count() > 0) {
            return;
        }

        InternalDtos.CreateGymResponse created = gymService.createGym(new InternalDtos.CreateGymRequest(
                "Iron Pulse Fitness",
                "Avikal Pandey",
                "owner@gymflow.app",
                "Password123!",
                "9876543210",
                "Indore",
                GymTier.PRO,
                new BigDecimal("500.00")));
        Gym gym = gymRepository.findById(created.gymId()).orElseThrow();
        UUID userId = created.userId();
        LocalDate today = LocalDate.now(clock);

        Map<String, MembershipPlan> plans = new LinkedHashMap<>();
        plans.put("Monthly", plan(gym, "Monthly", 1, "1500.00"));
        plans.put("Quarterly", plan(gym, "Quarterly", 3, "4000.00"));
        plans.put("Half-Yearly", plan(gym, "Half-Yearly", 6, "7500.00"));
        plans.put("Yearly", plan(gym, "Yearly", 12, "13000.00"));

        // 1. Active, fully paid, joined recently.
        Member rahul = member(gym, userId, "Rahul Sharma", "9000000001", "rahul@example.com", Gender.MALE,
                today.minusDays(10), false);
        Membership rahulMembership = membership(gym, userId, rahul, plans.get("Monthly"),
                today.minusDays(10), "1500.00");
        payment(gym, userId, rahul, rahulMembership, "1500.00", PaymentMethod.UPI,
                Instant.now(clock).minus(2, ChronoUnit.HOURS), "UPI-4471");

        // 2. Expiring in 3 days, fully paid.
        Member priya = member(gym, userId, "Priya Verma", "9000000002", "priya@example.com", Gender.FEMALE,
                today.minusDays(27), false);
        LocalDate priyaEnd = today.plusDays(3);
        Membership priyaMembership = membership(gym, userId, priya, plans.get("Monthly"),
                startForEnd(priyaEnd, 1), "1500.00");
        payment(gym, userId, priya, priyaMembership, "1500.00", PaymentMethod.CASH,
                Instant.now(clock).minus(3, ChronoUnit.HOURS), null);

        // 3. Expired 10 days ago with a partial payment.
        Member amit = member(gym, userId, "Amit Patel", "9000000003", "amit@example.com", Gender.MALE,
                today.minusDays(100), false);
        LocalDate amitEnd = today.minusDays(10);
        Membership amitMembership = membership(gym, userId, amit, plans.get("Quarterly"),
                startForEnd(amitEnd, 3), "4000.00");
        payment(gym, userId, amit, amitMembership, "2000.00", PaymentMethod.BANK_TRANSFER,
                Instant.now(clock).minus(95, ChronoUnit.DAYS), "NEFT-8891");

        // 4. Annual member, fully paid.
        Member sneha = member(gym, userId, "Sneha Iyer", "9000000004", "sneha@example.com", Gender.FEMALE,
                today.minusDays(60), false);
        Membership snehaMembership = membership(gym, userId, sneha, plans.get("Yearly"),
                today.minusDays(60), "13000.00");
        payment(gym, userId, sneha, snehaMembership, "13000.00", PaymentMethod.UPI,
                Instant.now(clock).minus(60, ChronoUnit.DAYS), "UPI-9021");

        // 5. Expiring in 7 days with a large outstanding balance.
        Member vikram = member(gym, userId, "Vikram Singh", "9000000005", "vikram@example.com", Gender.MALE,
                today.minusDays(20), false);
        LocalDate vikramEnd = today.plusDays(7);
        Membership vikramMembership = membership(gym, userId, vikram, plans.get("Quarterly"),
                startForEnd(vikramEnd, 3), "4000.00");
        payment(gym, userId, vikram, vikramMembership, "1000.00", PaymentMethod.CASH,
                Instant.now(clock).minus(20, ChronoUnit.DAYS), null);

        // 6. Active half-yearly member with no payment yet.
        Member neha = member(gym, userId, "Neha Gupta", "9000000006", null, Gender.FEMALE,
                today.minusDays(20), false);
        membership(gym, userId, neha, plans.get("Half-Yearly"), today.minusDays(20), "7500.00");

        // 7. Member without any plan.
        member(gym, userId, "Karan Mehta", "9000000007", "karan@example.com", Gender.MALE,
                today.minusDays(2), false);

        // 8. Archived member with history.
        Member anjali = member(gym, userId, "Anjali Rao", "9000000008", null, Gender.FEMALE,
                today.minusDays(100), true);
        Membership anjaliMembership = membership(gym, userId, anjali, plans.get("Monthly"),
                today.minusDays(100), "1500.00");
        payment(gym, userId, anjali, anjaliMembership, "1500.00", PaymentMethod.UPI,
                Instant.now(clock).minus(100, ChronoUnit.DAYS), "UPI-3310");

        // 9. Expired but already renewed for a future period (upcoming).
        Member rohan = member(gym, userId, "Rohan Das", "9000000009", "rohan@example.com", Gender.MALE,
                today.minusDays(40), false);
        LocalDate rohanEnd = today.minusDays(1);
        Membership rohanOld = membership(gym, userId, rohan, plans.get("Monthly"),
                startForEnd(rohanEnd, 1), "1500.00");
        payment(gym, userId, rohan, rohanOld, "1500.00", PaymentMethod.CASH,
                Instant.now(clock).minus(40, ChronoUnit.DAYS), null);
        membership(gym, userId, rohan, plans.get("Monthly"), today.plusDays(3), "1500.00");

        // 10. Active and paid today.
        Member pooja = member(gym, userId, "Pooja Nair", "9000000010", "pooja@example.com", Gender.FEMALE,
                today.minusDays(5), false);
        Membership poojaMembership = membership(gym, userId, pooja, plans.get("Monthly"),
                today.minusDays(5), "1500.00");
        payment(gym, userId, pooja, poojaMembership, "1500.00", PaymentMethod.CARD,
                Instant.now(clock).minus(1, ChronoUnit.HOURS), "CARD-7781");

        // Two delivered WhatsApp reminders so the automation screens have data.
        // Skipped when paid messaging is disabled, because NotificationService.record
        // enforces the kill switch and would otherwise crash the seeder.
        if (properties.whatsapp().paidMessagingEnabled()) {
            recordNotification(gym.getId(), priya.getId(), priyaMembership.getId(), NotificationType.EXPIRY_3D,
                    "gymflow_expiry_3d", "wamid.demo.001");
            recordNotification(gym.getId(), vikram.getId(), vikramMembership.getId(), NotificationType.EXPIRY_7D,
                    "gymflow_expiry_7d", "wamid.demo.002");
        } else {
            log.info("Skipping demo WhatsApp notifications: paid messaging is disabled");
        }

        log.info("Demo gym seeded: gymId={} owner=owner@gymflow.app password=Password123! members={}",
                gym.getId(), memberRepository.countByGymIdAndArchivedFalse(gym.getId()));
    }

    private MembershipPlan plan(Gym gym, String name, int months, String price) {
        MembershipPlan plan = new MembershipPlan();
        plan.setGym(gym);
        plan.setName(name);
        plan.setDurationMonths(months);
        plan.setPrice(new BigDecimal(price));
        plan.setDescription(months + " month membership");
        return planRepository.save(plan);
    }

    private Member member(Gym gym, UUID userId, String name, String phone, String email, Gender gender,
                          LocalDate joinDate, boolean archived) {
        Member member = new Member();
        member.setGym(gym);
        member.setName(name);
        member.setPhone(phone);
        member.setEmail(email);
        member.setGender(gender);
        member.setJoinDate(joinDate);
        member.setWhatsappOptIn(true);
        member.setCreatedBy(userId);
        if (archived) {
            member.archive();
        }
        return memberRepository.save(member);
    }

    private Membership membership(Gym gym, UUID userId, Member member, MembershipPlan plan, LocalDate start,
                                  String fee) {
        Membership membership = new Membership();
        membership.setGym(gym);
        membership.setMember(member);
        membership.setPlan(plan);
        membership.setPlanName(plan.getName());
        membership.setDurationMonths(plan.getDurationMonths());
        membership.setStartDate(start);
        membership.setEndDate(dateCalculator.endDate(start, plan.getDurationMonths()));
        membership.setTotalFee(new BigDecimal(fee));
        membership.setCreatedBy(userId);
        return membershipRepository.save(membership);
    }

    private void payment(Gym gym, UUID userId, Member member, Membership membership, String amount,
                         PaymentMethod method, Instant paidAt, String reference) {
        Payment payment = new Payment();
        payment.setGym(gym);
        payment.setMember(member);
        payment.setMembership(membership);
        payment.setAmount(new BigDecimal(amount));
        payment.setMethod(method);
        payment.setPaidAt(paidAt);
        payment.setReference(reference);
        payment.setRecordedBy(userId);
        paymentRepository.save(payment);
    }

    private void recordNotification(UUID gymId, UUID memberId, UUID membershipId, NotificationType type,
                                    String template, String providerMessageId) {
        notificationService.record(new InternalDtos.RecordNotificationRequest(
                gymId, memberId, membershipId, type, template, providerMessageId,
                type.name() + ":" + membershipId + ":seed", null, null));
    }

    private LocalDate startForEnd(LocalDate end, int months) {
        return end.plusDays(1).minusMonths(months);
    }
}

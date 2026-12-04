package com.gymflow.backend;

import com.gymflow.backend.config.RequestIdFilter;
import com.gymflow.backend.domain.AppUser;
import com.gymflow.backend.domain.Gym;
import com.gymflow.backend.domain.GymTier;
import com.gymflow.backend.domain.Member;
import com.gymflow.backend.domain.Membership;
import com.gymflow.backend.domain.MembershipPlan;
import com.gymflow.backend.domain.MessageWallet;
import com.gymflow.backend.domain.Payment;
import com.gymflow.backend.domain.PaymentMethod;
import com.gymflow.backend.domain.Role;
import com.gymflow.backend.domain.SubscriptionStatus;
import com.gymflow.backend.repository.AppUserRepository;
import com.gymflow.backend.repository.GymRepository;
import com.gymflow.backend.repository.MemberRepository;
import com.gymflow.backend.repository.MembershipPlanRepository;
import com.gymflow.backend.repository.MembershipRepository;
import com.gymflow.backend.repository.MessageWalletRepository;
import com.gymflow.backend.repository.PaymentRepository;
import com.gymflow.backend.security.JwtService;
import com.gymflow.backend.security.WebhookSignatureFilter;
import com.gymflow.backend.service.MembershipDateCalculator;
import com.jayway.jsonpath.JsonPath;
import org.junit.jupiter.api.BeforeEach;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.context.WebApplicationContext;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.LocalDate;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;

import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;

/**
 * Shared setup for HTTP integration tests: H2 in PostgreSQL mode, one MockMvc
 * per test, and helpers for creating isolated tenants. Each test rolls back.
 */
@SpringBootTest
@ActiveProfiles("test")
@Transactional
public abstract class IntegrationTestSupport {

    protected static final String INTERNAL_KEY = "test-internal-api-key";
    protected static final String WEBHOOK_SECRET = "test-app-secret";
    protected static final String DEFAULT_PASSWORD = "Password123!";

    private static final AtomicInteger COUNTER = new AtomicInteger(1);

    @Autowired
    protected WebApplicationContext webApplicationContext;
    @Autowired
    protected GymRepository gymRepository;
    @Autowired
    protected AppUserRepository userRepository;
    @Autowired
    protected MemberRepository memberRepository;
    @Autowired
    protected MembershipPlanRepository planRepository;
    @Autowired
    protected MembershipRepository membershipRepository;
    @Autowired
    protected PaymentRepository paymentRepository;
    @Autowired
    protected MessageWalletRepository walletRepository;
    @Autowired
    protected PasswordEncoder passwordEncoder;
    @Autowired
    protected JwtService jwtService;
    @Autowired
    protected MembershipDateCalculator dateCalculator;
    @Autowired
    protected RequestIdFilter requestIdFilter;
    @Autowired
    protected WebhookSignatureFilter webhookSignatureFilter;

    protected MockMvc mockMvc;

    @BeforeEach
    void setUpMockMvc() {
        mockMvc = MockMvcBuilders.webAppContextSetup(webApplicationContext)
                .addFilters(requestIdFilter, webhookSignatureFilter)
                .apply(springSecurity())
                .build();
    }

    protected record Tenant(Gym gym, AppUser user, String token, String password) {
        public String bearer() {
            return "Bearer " + token;
        }
    }

    protected Tenant createTenant(String label) {
        int suffix = COUNTER.getAndIncrement();
        Gym gym = new Gym();
        gym.setName("Test Gym " + label);
        gym.setOwnerName("Owner " + label);
        gym.setPhone(uniquePhone());
        gym.setEmail(uniqueEmail(label));
        gym.setTier(GymTier.PRO);
        gym.setSubscriptionStatus(SubscriptionStatus.ACTIVE);
        gym.setActiveMemberLimit(GymTier.PRO.memberLimit());
        gym.setTrialEndsAt(Instant.now().plusSeconds(86400));
        gymRepository.save(gym);

        AppUser user = new AppUser();
        user.setGym(gym);
        user.setName("Owner " + label);
        user.setEmail(uniqueEmail(label));
        user.setPasswordHash(passwordEncoder.encode(DEFAULT_PASSWORD));
        user.setRole(Role.OWNER);
        user.setActive(true);
        userRepository.save(user);

        walletRepository.save(new MessageWallet(gym.getId(), new BigDecimal("100.00")));

        String token = jwtService.issueAccessToken(user).value();
        return new Tenant(gym, user, token, DEFAULT_PASSWORD);
    }

    protected AppUser createStaff(Tenant tenant, String label) {
        AppUser staff = new AppUser();
        staff.setGym(tenant.gym());
        staff.setName("Staff " + label);
        staff.setEmail(uniqueEmail(label));
        staff.setPasswordHash(passwordEncoder.encode(DEFAULT_PASSWORD));
        staff.setRole(Role.STAFF);
        staff.setActive(true);
        return userRepository.save(staff);
    }

    /**
     * A gym-less platform administrator. It has no gym, so callers must exercise
     * the ordinary JWT chain rather than any tenant-scoped endpoint.
     */
    protected AppUser createSuperAdmin(String label) {
        AppUser admin = new AppUser();
        admin.setName("Super Admin " + label);
        admin.setEmail(uniqueEmail(label));
        admin.setPasswordHash(passwordEncoder.encode(DEFAULT_PASSWORD));
        admin.setRole(Role.SUPER_ADMIN);
        admin.setActive(true);
        return userRepository.save(admin);
    }

    protected Member createMember(Tenant tenant, String name, String phone) {
        Member member = new Member();
        member.setGym(tenant.gym());
        member.setName(name);
        member.setPhone(phone);
        member.setJoinDate(LocalDate.now());
        member.setCreatedBy(tenant.user().getId());
        return memberRepository.save(member);
    }

    protected MembershipPlan createPlan(Tenant tenant, String name, int months, String price) {
        MembershipPlan plan = new MembershipPlan();
        plan.setGym(tenant.gym());
        plan.setName(name);
        plan.setDurationMonths(months);
        plan.setPrice(new BigDecimal(price));
        return planRepository.save(plan);
    }

    protected Membership createMembership(Tenant tenant, Member member, MembershipPlan plan, LocalDate start) {
        Membership membership = new Membership();
        membership.setGym(tenant.gym());
        membership.setMember(member);
        membership.setPlan(plan);
        membership.setPlanName(plan.getName());
        membership.setDurationMonths(plan.getDurationMonths());
        membership.setStartDate(start);
        membership.setEndDate(dateCalculator.endDate(start, plan.getDurationMonths()));
        membership.setTotalFee(plan.getPrice());
        membership.setCreatedBy(tenant.user().getId());
        return membershipRepository.save(membership);
    }

    protected Payment createPayment(Tenant tenant, Member member, Membership membership, String amount,
                                    PaymentMethod method, Instant paidAt) {
        Payment payment = new Payment();
        payment.setGym(tenant.gym());
        payment.setMember(member);
        payment.setMembership(membership);
        payment.setAmount(new BigDecimal(amount));
        payment.setMethod(method);
        payment.setPaidAt(paidAt);
        payment.setRecordedBy(tenant.user().getId());
        return paymentRepository.save(payment);
    }

    protected void setWalletBalance(Tenant tenant, String balance) {
        MessageWallet wallet = walletRepository.findById(tenant.gym().getId()).orElseThrow();
        wallet.setBalance(new BigDecimal(balance));
        walletRepository.save(wallet);
    }

    protected String authHeader(Tenant tenant) {
        return tenant.bearer();
    }

    protected static String uniquePhone() {
        return String.valueOf(7000000000L + COUNTER.getAndIncrement() * 10L);
    }

    protected static String uniqueEmail(String label) {
        return label + "-" + UUID.randomUUID() + "@example.com";
    }

    protected static String responseBody(MvcResult result) {
        MockHttpServletResponse response = result.getResponse();
        response.setCharacterEncoding(StandardCharsets.UTF_8.name());
        try {
            return response.getContentAsString(StandardCharsets.UTF_8);
        } catch (java.io.UnsupportedEncodingException ex) {
            throw new IllegalStateException(ex);
        }
    }

    protected static String jsonValue(MvcResult result, String path) {
        return JsonPath.read(responseBody(result), path);
    }

    protected static MediaType json() {
        return MediaType.APPLICATION_JSON;
    }
}

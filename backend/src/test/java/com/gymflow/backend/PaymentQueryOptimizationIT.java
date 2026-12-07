package com.gymflow.backend;

import com.gymflow.backend.domain.Member;
import com.gymflow.backend.domain.Membership;
import com.gymflow.backend.domain.MembershipPlan;
import com.gymflow.backend.domain.Payment;
import com.gymflow.backend.domain.PaymentMethod;
import com.gymflow.backend.web.dto.PaymentDtos;
import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import org.hibernate.SessionFactory;
import org.hibernate.stat.Statistics;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.test.context.ActiveProfiles;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Stage 1 regression coverage for the payment N+1 fix.
 *
 * <p>Two things are proven here:</p>
 * <ul>
 *   <li><b>Query counts</b> — Hibernate statistics show that the recent-payments
 *       query and the filtered search issue a constant number of SQL statements
 *       no matter how many payments a page returns (the {@code @EntityGraph}
 *       fetches {@code member} + {@code membership} in the same statement).</li>
 *   <li><b>Response parity</b> — the dashboard recent-payments feed and the
 *       payment search keep their exact field values, ordering and paging.</li>
 * </ul>
 */
@SpringBootTest(properties = "spring.jpa.properties.hibernate.generate_statistics=true")
@ActiveProfiles("test")
class PaymentQueryOptimizationIT extends IntegrationTestSupport {

    @Autowired
    private jakarta.persistence.EntityManagerFactory entityManagerFactory;

    @PersistenceContext
    private EntityManager entityManager;

    private Statistics statistics() {
        return entityManagerFactory.unwrap(SessionFactory.class).getStatistics();
    }

    // ---------------------------------------------------------------- query counts

    @Test
    void recentPaymentsQueryCountDoesNotGrowWithRowCount() {
        Tenant tenant = createTenant("qcount-recent");
        MembershipPlan plan = createPlan(tenant, "Monthly", 1, "1500.00");

        seedPayments(tenant, plan, 3, Instant.parse("2025-01-01T10:00:00Z"));
        flushAndClear();
        long withThree = countRecentPaymentStatements(tenant.gym().getId());

        seedPayments(tenant, plan, 6, Instant.parse("2025-02-01T10:00:00Z"));
        flushAndClear();
        long withNine = countRecentPaymentStatements(tenant.gym().getId());

        assertThat(withNine)
                .as("recent-payments statements must not grow linearly with the number of rows")
                .isEqualTo(withThree);
        assertThat(withThree)
                .as("entity graph should fetch member + membership in the single content query")
                .isEqualTo(1L);
    }

    @Test
    void paymentSearchQueryCountDoesNotGrowWithPageSize() {
        Tenant tenant = createTenant("qcount-search");
        MembershipPlan plan = createPlan(tenant, "Monthly", 1, "1500.00");
        seedPayments(tenant, plan, 9, Instant.parse("2025-03-01T10:00:00Z"));

        flushAndClear();
        long smallPage = countSearchStatements(tenant.gym().getId(), 3);

        flushAndClear();
        long largePage = countSearchStatements(tenant.gym().getId(), 9);

        assertThat(largePage)
                .as("search statements must not grow linearly with the page size")
                .isEqualTo(smallPage);
        assertThat(smallPage)
                .as("entity graph keeps the paged search to one count query + one content query")
                .isEqualTo(2L);
    }

    // ------------------------------------------------------------- HTTP parity: dashboard

    @Test
    void dashboardRecentPaymentsParityWithMultipleMembers() throws Exception {
        Tenant tenant = createTenant("parity-recent");
        MembershipPlan plan = createPlan(tenant, "Gold Monthly", 1, "1500.00");

        Member first = createMember(tenant, "First Payer", uniquePhone());
        Membership firstMembership = createMembership(tenant, first, plan, LocalDate.now().minusDays(5));
        createPayment(tenant, first, firstMembership, "500.00", PaymentMethod.UPI,
                Instant.parse("2025-05-01T09:00:00Z"));

        Member second = createMember(tenant, "Second Payer", uniquePhone());
        Membership secondMembership = createMembership(tenant, second, plan, LocalDate.now().minusDays(5));
        createPayment(tenant, second, secondMembership, "1500.00", PaymentMethod.CASH,
                Instant.parse("2025-05-02T09:00:00Z"));
        createPayment(tenant, second, secondMembership, "250.00", PaymentMethod.CARD,
                Instant.parse("2025-05-03T09:00:00Z"));

        mockMvc.perform(get("/api/dashboard/summary").header("Authorization", tenant.bearer()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.recentPayments.length()").value(3))
                // Newest (paidAt desc) first.
                .andExpect(jsonPath("$.recentPayments[0].memberId").value(second.getId().toString()))
                .andExpect(jsonPath("$.recentPayments[0].memberName").value("Second Payer"))
                .andExpect(jsonPath("$.recentPayments[0].planName").value("Gold Monthly"))
                .andExpect(jsonPath("$.recentPayments[0].amount").value(250.00))
                .andExpect(jsonPath("$.recentPayments[0].method").value("CARD"))
                .andExpect(jsonPath("$.recentPayments[2].memberName").value("First Payer"))
                .andExpect(jsonPath("$.recentPayments[2].amount").value(500.00))
                .andExpect(jsonPath("$.recentPayments[2].method").value("UPI"));
    }

    // ----------------------------------------------------------- HTTP parity: search

    @Test
    void paymentSearchReturnsAllFieldsForMultipleMembersAndMemberships() throws Exception {
        Tenant tenant = createTenant("parity-search");
        MembershipPlan gold = createPlan(tenant, "Gold", 1, "1500.00");
        MembershipPlan silver = createPlan(tenant, "Silver", 1, "900.00");

        Member alpha = createMember(tenant, "Alpha", uniquePhone());
        Membership alphaMembership = createMembership(tenant, alpha, gold, LocalDate.now().minusDays(5));
        Payment alphaPayment = createPayment(tenant, alpha, alphaMembership, "1500.00", PaymentMethod.UPI,
                Instant.parse("2025-06-01T09:00:00Z"));

        Member beta = createMember(tenant, "Beta", uniquePhone());
        Membership betaMembership = createMembership(tenant, beta, silver, LocalDate.now().minusDays(5));
        Payment betaPayment = createPayment(tenant, beta, betaMembership, "900.00", PaymentMethod.CASH,
                Instant.parse("2025-06-02T09:00:00Z"));

        mockMvc.perform(get("/api/payments").header("Authorization", tenant.bearer()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalElements").value(2))
                .andExpect(jsonPath("$.content.length()").value(2))
                // Newest first (paidAt desc).
                .andExpect(jsonPath("$.content[0].id").value(betaPayment.getId().toString()))
                .andExpect(jsonPath("$.content[0].memberId").value(beta.getId().toString()))
                .andExpect(jsonPath("$.content[0].memberName").value("Beta"))
                .andExpect(jsonPath("$.content[0].membershipId").value(betaMembership.getId().toString()))
                .andExpect(jsonPath("$.content[0].planName").value("Silver"))
                .andExpect(jsonPath("$.content[0].amount").value(900.00))
                .andExpect(jsonPath("$.content[0].method").value("CASH"))
                .andExpect(jsonPath("$.content[1].id").value(alphaPayment.getId().toString()))
                .andExpect(jsonPath("$.content[1].memberName").value("Alpha"))
                .andExpect(jsonPath("$.content[1].membershipId").value(alphaMembership.getId().toString()))
                .andExpect(jsonPath("$.content[1].planName").value("Gold"))
                .andExpect(jsonPath("$.content[1].amount").value(1500.00))
                .andExpect(jsonPath("$.content[1].method").value("UPI"));
    }

    @Test
    void paymentSearchEmptyResultKeepsShapeAndTotals() throws Exception {
        Tenant tenant = createTenant("parity-empty");
        MembershipPlan plan = createPlan(tenant, "Monthly", 1, "1500.00");
        Member member = createMember(tenant, "Only", uniquePhone());
        Membership membership = createMembership(tenant, member, plan, LocalDate.now().minusDays(5));
        createPayment(tenant, member, membership, "100.00", PaymentMethod.UPI, Instant.now());

        mockMvc.perform(get("/api/payments").param("method", "BANK_TRANSFER")
                        .header("Authorization", tenant.bearer()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalElements").value(0))
                .andExpect(jsonPath("$.totalPages").value(0))
                .andExpect(jsonPath("$.content.length()").value(0));
    }

    @Test
    void paymentSearchPaginatesAndSortsByPaidAtDescending() throws Exception {
        Tenant tenant = createTenant("parity-paging");
        MembershipPlan plan = createPlan(tenant, "Monthly", 1, "1500.00");
        Member member = createMember(tenant, "Pager", uniquePhone());
        Membership membership = createMembership(tenant, member, plan, LocalDate.now().minusDays(5));

        createPayment(tenant, member, membership, "100.00", PaymentMethod.CASH,
                Instant.parse("2025-07-01T09:00:00Z"));
        createPayment(tenant, member, membership, "200.00", PaymentMethod.CASH,
                Instant.parse("2025-07-02T09:00:00Z"));
        createPayment(tenant, member, membership, "300.00", PaymentMethod.CASH,
                Instant.parse("2025-07-03T09:00:00Z"));

        mockMvc.perform(get("/api/payments").param("page", "0").param("size", "2")
                        .header("Authorization", tenant.bearer()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalElements").value(3))
                .andExpect(jsonPath("$.totalPages").value(2))
                .andExpect(jsonPath("$.first").value(true))
                .andExpect(jsonPath("$.last").value(false))
                .andExpect(jsonPath("$.content.length()").value(2))
                .andExpect(jsonPath("$.content[0].amount").value(300.00))
                .andExpect(jsonPath("$.content[1].amount").value(200.00));

        mockMvc.perform(get("/api/payments").param("page", "1").param("size", "2")
                        .header("Authorization", tenant.bearer()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.first").value(false))
                .andExpect(jsonPath("$.last").value(true))
                .andExpect(jsonPath("$.content.length()").value(1))
                .andExpect(jsonPath("$.content[0].amount").value(100.00));
    }

    // --------------------------------------------------------------------- helpers

    private void seedPayments(Tenant tenant, MembershipPlan plan, int count, Instant firstPaidAt) {
        for (int i = 0; i < count; i++) {
            Member member = createMember(tenant, "Member " + i, uniquePhone());
            Membership membership = createMembership(tenant, member, plan, LocalDate.now().minusDays(5));
            createPayment(tenant, member, membership, "100.00", PaymentMethod.CASH,
                    firstPaidAt.plusSeconds(i * 60L));
        }
    }

    private long countRecentPaymentStatements(UUID gymId) {
        Statistics stats = statistics();
        stats.clear();
        List<Payment> payments = paymentRepository.findTop10ByGymIdOrderByPaidAtDesc(gymId);
        for (Payment payment : payments) {
            payment.getMember().getName();
            payment.getMembership().getPlanName();
        }
        return stats.getPrepareStatementCount();
    }

    private long countSearchStatements(UUID gymId, int size) {
        Specification<Payment> specification = (root, query, criteriaBuilder) ->
                criteriaBuilder.equal(root.get("gym").get("id"), gymId);
        Pageable pageable = PageRequest.of(0, size,
                Sort.by(Sort.Order.desc("paidAt"), Sort.Order.desc("createdAt")));

        Statistics stats = statistics();
        stats.clear();
        Page<Payment> page = paymentRepository.findAll(specification, pageable);
        for (Payment payment : page.getContent()) {
            PaymentDtos.PaymentResponse.from(payment);
        }
        return stats.getPrepareStatementCount();
    }

    private void flushAndClear() {
        entityManager.flush();
        entityManager.clear();
    }
}

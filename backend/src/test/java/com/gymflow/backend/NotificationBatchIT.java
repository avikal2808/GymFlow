package com.gymflow.backend;

import com.gymflow.backend.domain.Gym;
import com.gymflow.backend.domain.Member;
import com.gymflow.backend.domain.Membership;
import com.gymflow.backend.domain.MembershipPlan;
import com.gymflow.backend.domain.NotificationLog;
import com.gymflow.backend.domain.NotificationType;
import com.gymflow.backend.domain.SubscriptionStatus;
import com.gymflow.backend.repository.NotificationLogRepository;
import com.jayway.jsonpath.JsonPath;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.web.servlet.MvcResult;

import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.util.Base64;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.hasSize;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Cross-gym reminder batch ({@code GET /api/internal/reminders/eligible/batch}).
 *
 * <p>Every case runs against H2 in PostgreSQL mode through the real HTTP stack
 * and the internal API-key chain. No test sends a WhatsApp message or touches
 * Meta; the batch endpoint is read-only and never charges a wallet.</p>
 */
class NotificationBatchIT extends IntegrationTestSupport {

    @Autowired
    private NotificationLogRepository notificationLogRepository;
    @Autowired
    private Clock clock;

    @Test
    void discoversEligibleGymsAcrossMultipleGymsWithoutHardcodedIds() throws Exception {
        LocalDate end = today().plusDays(7);
        Tenant a = createTenant("batch-a");
        Tenant b = createTenant("batch-b");
        Tenant disconnected = createTenant("batch-off");
        connect(a);
        connect(b);
        Membership ma = memberEnding(a, "A Member", end);
        Membership mb = memberEnding(b, "B Member", end);
        // Eligible membership, but the owner never enabled WhatsApp automation.
        memberEnding(disconnected, "Off Member", end);

        MvcResult result = batch("EXPIRY_7D", 50, null);

        assertThat(read(result, "$.type")).isEqualTo("EXPIRY_7D");
        assertThat(read(result, "$.asOfDate")).isEqualTo(today().toString());
        assertThat(read(result, "$.count")).isEqualTo(2);
        assertThat(read(result, "$.hasNext")).isEqualTo(false);
        assertThat(read(result, "$.nextCursor")).isNull();
        assertThat(itemIds(result)).containsExactlyInAnyOrder(
                ma.getId().toString(), mb.getId().toString());
    }

    @Test
    void subscriptionMatrixControlsGymEligibility() throws Exception {
        LocalDate end = today().plusDays(7);
        Tenant trial = createTenant("sub-trial");
        setSubscription(trial, SubscriptionStatus.TRIAL, null, Instant.now().minus(Duration.ofDays(10)));
        Tenant active = createTenant("sub-active");
        setSubscription(active, SubscriptionStatus.ACTIVE, null, null);
        Tenant pastDueNoGrace = createTenant("sub-pd-null");
        setSubscription(pastDueNoGrace, SubscriptionStatus.PAST_DUE, null, null);
        Tenant pastDueFutureGrace = createTenant("sub-pd-future");
        setSubscription(pastDueFutureGrace, SubscriptionStatus.PAST_DUE,
                Instant.now().plus(Duration.ofDays(3)), null);
        Tenant pastDueExpiredGrace = createTenant("sub-pd-past");
        setSubscription(pastDueExpiredGrace, SubscriptionStatus.PAST_DUE,
                Instant.now().minus(Duration.ofDays(3)), null);
        Tenant suspended = createTenant("sub-suspended");
        setSubscription(suspended, SubscriptionStatus.SUSPENDED, null, null);
        Tenant cancelled = createTenant("sub-cancelled");
        setSubscription(cancelled, SubscriptionStatus.CANCELLED, null, null);

        for (Tenant tenant : List.of(trial, active, pastDueNoGrace, pastDueFutureGrace,
                pastDueExpiredGrace, suspended, cancelled)) {
            connect(tenant);
        }

        Membership trialMembership = memberEnding(trial, "Trial", end);
        Membership activeMembership = memberEnding(active, "Active", end);
        Membership noGraceMembership = memberEnding(pastDueNoGrace, "PdNull", end);
        Membership futureGraceMembership = memberEnding(pastDueFutureGrace, "PdFuture", end);
        Membership expiredGraceMembership = memberEnding(pastDueExpiredGrace, "PdPast", end);
        Membership suspendedMembership = memberEnding(suspended, "Suspended", end);
        Membership cancelledMembership = memberEnding(cancelled, "Cancelled", end);

        MvcResult result = batch("EXPIRY_7D", 50, null);

        assertThat(read(result, "$.count")).isEqualTo(4);
        assertThat(itemIds(result)).containsExactlyInAnyOrder(
                trialMembership.getId().toString(),
                activeMembership.getId().toString(),
                noGraceMembership.getId().toString(),
                futureGraceMembership.getId().toString());
        assertThat(itemIds(result)).doesNotContain(
                expiredGraceMembership.getId().toString(),
                suspendedMembership.getId().toString(),
                cancelledMembership.getId().toString());
    }

    @Test
    void ownerEnabledWhatsappConnectedFlagViaApiControlsInclusion() throws Exception {
        LocalDate end = today().plusDays(7);
        Tenant tenant = createTenant("toggle");
        memberEnding(tenant, "Toggle Member", end);

        // Default is disconnected, so nothing is returned yet.
        assertThat(read(batch("EXPIRY_7D", 50, null), "$.count")).isEqualTo(0);

        mockMvc.perform(put("/api/gym")
                        .header("Authorization", tenant.bearer())
                        .contentType(json())
                        .content("{\"name\":\"" + tenant.gym().getName() + "\","
                                + "\"ownerName\":\"Owner Toggle\",\"whatsappConnected\":true}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.whatsappConnected").value(true));

        MvcResult after = batch("EXPIRY_7D", 50, null);
        assertThat(read(after, "$.count")).isEqualTo(1);
        assertThat(read(after, "$.hasNext")).isEqualTo(false);
    }

    @Test
    void excludesOptedOutArchivedAndCancelledMemberships() throws Exception {
        LocalDate end = today().plusDays(7);
        Tenant tenant = createTenant("filters");
        connect(tenant);
        MembershipPlan plan = createPlan(tenant, "Filters Monthly", 1, "1500.00");

        Membership kept = memberEnding(tenant, "Keep", end);

        Member optedOut = createMember(tenant, "Opted Out", uniquePhone());
        optedOut.setWhatsappOptIn(false);
        memberRepository.save(optedOut);
        membershipEndingOn(tenant, optedOut, plan, end);

        Member archived = createMember(tenant, "Archived", uniquePhone());
        archived.setArchived(true);
        memberRepository.save(archived);
        membershipEndingOn(tenant, archived, plan, end);

        Member cancelledMember = createMember(tenant, "Cancelled", uniquePhone());
        Membership cancelled = membershipEndingOn(tenant, cancelledMember, plan, end);
        cancelled.setCancelledAt(Instant.now());
        membershipRepository.save(cancelled);

        MvcResult result = batch("EXPIRY_7D", 50, null);

        assertThat(read(result, "$.count")).isEqualTo(1);
        assertThat(read(result, "$.items[0].membershipId")).isEqualTo(kept.getId().toString());
    }

    @Test
    void skipsOccurrencesAlreadyLogged() throws Exception {
        LocalDate end = today().plusDays(7);
        Tenant tenant = createTenant("logged");
        connect(tenant);
        Membership membership = memberEnding(tenant, "Logged", end);

        NotificationLog existing = new NotificationLog();
        existing.setGymId(tenant.gym().getId());
        existing.setMemberId(membership.getMember().getId());
        existing.setMembershipId(membership.getId());
        existing.setType(NotificationType.EXPIRY_7D);
        existing.setIdempotencyKey("EXPIRY_7D:" + membership.getId() + ":" + end);
        notificationLogRepository.save(existing);

        assertThat(read(batch("EXPIRY_7D", 50, null), "$.count")).isEqualTo(0);
    }

    @Test
    void cursorPaginatesWithinAndAcrossGymsWithoutDuplicates() throws Exception {
        LocalDate end = today().plusDays(7);
        Tenant a = createTenant("cursor-a");
        Tenant b = createTenant("cursor-b");
        connect(a);
        connect(b);
        Set<String> expected = new HashSet<>();
        for (int i = 0; i < 3; i++) {
            expected.add(memberEnding(a, "A" + i, end).getId().toString());
            expected.add(memberEnding(b, "B" + i, end).getId().toString());
        }

        Set<String> seen = new HashSet<>();
        String cursor = null;
        int pages = 0;
        while (true) {
            MvcResult result = batch("EXPIRY_7D", 2, cursor);
            List<String> ids = itemIds(result);
            assertThat(ids).hasSizeLessThanOrEqualTo(2);
            for (String id : ids) {
                assertThat(seen.add(id)).as("no membership is returned twice").isTrue();
            }
            pages++;
            if (!(Boolean) read(result, "$.hasNext")) {
                assertThat(read(result, "$.nextCursor")).isNull();
                break;
            }
            cursor = (String) read(result, "$.nextCursor");
            assertThat(cursor).isNotBlank();
        }

        assertThat(pages).isEqualTo(3);
        assertThat(seen).isEqualTo(expected);
    }

    @Test
    void exactPageSizeBoundaryReportsHasNextCorrectly() throws Exception {
        LocalDate end = today().plusDays(7);
        Tenant tenant = createTenant("boundary");
        connect(tenant);
        for (int i = 0; i < 3; i++) {
            memberEnding(tenant, "Boundary" + i, end);
        }

        // size == total: the size+1 probe finds nothing more.
        MvcResult exact = batch("EXPIRY_7D", 3, null);
        assertThat(read(exact, "$.count")).isEqualTo(3);
        assertThat(read(exact, "$.hasNext")).isEqualTo(false);
        assertThat(read(exact, "$.nextCursor")).isNull();

        // size < total: the probe finds one more item and reports another page.
        MvcResult partial = batch("EXPIRY_7D", 2, null);
        assertThat(read(partial, "$.count")).isEqualTo(2);
        assertThat(read(partial, "$.hasNext")).isEqualTo(true);
        assertThat((String) read(partial, "$.nextCursor")).isNotBlank();
    }

    @Test
    void emptyResultReturnsOkWithEmptyItems() throws Exception {
        Tenant tenant = createTenant("empty");
        connect(tenant);

        MvcResult result = batch("EXPIRY_7D", 50, null);

        assertThat(read(result, "$.count")).isEqualTo(0);
        assertThat((List<?>) read(result, "$.items")).isEmpty();
        assertThat(read(result, "$.hasNext")).isEqualTo(false);
        assertThat(read(result, "$.nextCursor")).isNull();
    }

    @Test
    void invalidInputsReturnBadRequest() throws Exception {
        mockMvc.perform(get("/api/internal/reminders/eligible/batch")
                        .param("type", "MANUAL")
                        .header("X-Internal-Api-Key", INTERNAL_KEY))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("UNSUPPORTED_REMINDER_TYPE"));

        mockMvc.perform(get("/api/internal/reminders/eligible/batch")
                        .param("size", "0")
                        .header("X-Internal-Api-Key", INTERNAL_KEY))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_PAGE_SIZE"));

        mockMvc.perform(get("/api/internal/reminders/eligible/batch")
                        .param("size", "101")
                        .header("X-Internal-Api-Key", INTERNAL_KEY))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_PAGE_SIZE"));

        mockMvc.perform(get("/api/internal/reminders/eligible/batch")
                        .param("cursor", "@@@not-base64@@@")
                        .header("X-Internal-Api-Key", INTERNAL_KEY))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_CURSOR"));

        mockMvc.perform(get("/api/internal/reminders/eligible/batch")
                        .param("cursor", encode("only-one-part"))
                        .header("X-Internal-Api-Key", INTERNAL_KEY))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_CURSOR"));

        mockMvc.perform(get("/api/internal/reminders/eligible/batch")
                        .param("cursor", encode("not-a-uuid:not-a-uuid"))
                        .header("X-Internal-Api-Key", INTERNAL_KEY))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_CURSOR"));
    }

    @Test
    void singleGymEndpointIsBackwardCompatibleAndIgnoresConnectionFlag() throws Exception {
        LocalDate end = today().plusDays(7);
        Tenant tenant = createTenant("single");
        Membership membership = memberEnding(tenant, "Single", end);
        // whatsappConnected stays at its default (false).

        mockMvc.perform(get("/api/internal/reminders/eligible")
                        .param("gymId", tenant.gym().getId().toString())
                        .param("type", "EXPIRY_7D")
                        .header("X-Internal-Api-Key", INTERNAL_KEY))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$", hasSize(1)))
                .andExpect(jsonPath("$[0].membershipId").value(membership.getId().toString()));

        // The batch endpoint, by contrast, skips the same gym because the owner
        // never enabled WhatsApp automation.
        assertThat(read(batch("EXPIRY_7D", 50, null), "$.count")).isEqualTo(0);
    }

    private MvcResult batch(String type, Integer size, String cursor) throws Exception {
        var request = get("/api/internal/reminders/eligible/batch")
                .header("X-Internal-Api-Key", INTERNAL_KEY);
        if (type != null) {
            request = request.param("type", type);
        }
        if (size != null) {
            request = request.param("size", String.valueOf(size));
        }
        if (cursor != null) {
            request = request.param("cursor", cursor);
        }
        return mockMvc.perform(request).andExpect(status().isOk()).andReturn();
    }

    private static Object read(MvcResult result, String path) {
        return JsonPath.read(responseBody(result), path);
    }

    @SuppressWarnings("unchecked")
    private static List<String> itemIds(MvcResult result) {
        return JsonPath.read(responseBody(result), "$.items[*].membershipId");
    }

    private LocalDate today() {
        return LocalDate.now(clock);
    }

    private void connect(Tenant tenant) {
        Gym gym = gymRepository.findById(tenant.gym().getId()).orElseThrow();
        gym.setWhatsappConnected(true);
        gymRepository.save(gym);
    }

    private void setSubscription(Tenant tenant, SubscriptionStatus status, Instant graceEndsAt,
                                 Instant trialEndsAt) {
        Gym gym = gymRepository.findById(tenant.gym().getId()).orElseThrow();
        gym.setSubscriptionStatus(status);
        gym.setGraceEndsAt(graceEndsAt);
        if (trialEndsAt != null) {
            gym.setTrialEndsAt(trialEndsAt);
        }
        gymRepository.save(gym);
    }

    private Membership memberEnding(Tenant tenant, String name, LocalDate endDate) {
        MembershipPlan plan = createPlan(tenant, name + " Plan", 1, "1500.00");
        Member member = createMember(tenant, name + " Member", uniquePhone());
        return membershipEndingOn(tenant, member, plan, endDate);
    }

    private Membership membershipEndingOn(Tenant tenant, Member member, MembershipPlan plan, LocalDate endDate) {
        Membership membership = new Membership();
        membership.setGym(tenant.gym());
        membership.setMember(member);
        membership.setPlan(plan);
        membership.setPlanName(plan.getName());
        membership.setDurationMonths(plan.getDurationMonths());
        membership.setStartDate(endDate.plusDays(1).minusMonths(plan.getDurationMonths()));
        membership.setEndDate(endDate);
        membership.setTotalFee(plan.getPrice());
        membership.setCreatedBy(tenant.user().getId());
        return membershipRepository.save(membership);
    }

    private static String encode(String raw) {
        return Base64.getUrlEncoder().withoutPadding()
                .encodeToString(raw.getBytes(StandardCharsets.UTF_8));
    }
}

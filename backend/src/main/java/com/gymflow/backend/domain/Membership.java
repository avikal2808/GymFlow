package com.gymflow.backend.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.OneToMany;
import jakarta.persistence.Table;
import jakarta.persistence.Version;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * A concrete membership period for a member. Both {@code startDate} and
 * {@code endDate} are inclusive: a membership ending on 30 November is valid
 * through 23:59 on 30 November.
 *
 * <p>Status (active / expiring / expired / upcoming) is derived from the dates
 * rather than stored, so it can never drift out of sync with the calendar.</p>
 */
@Entity
@Table(name = "memberships")
@Getter
@Setter
@NoArgsConstructor
public class Membership extends BaseEntity {

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "gym_id", nullable = false)
    private Gym gym;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "member_id", nullable = false)
    private Member member;

    /** Null only if the plan was hard-deleted outside normal application flow. */
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "plan_id")
    private MembershipPlan plan;

    /** Snapshot so history is stable if the plan is renamed or archived. */
    @Column(nullable = false, length = 80)
    private String planName;

    @Column(nullable = false)
    private int durationMonths;

    @Column(nullable = false)
    private LocalDate startDate;

    @Column(nullable = false)
    private LocalDate endDate;

    @Column(nullable = false, precision = 12, scale = 2)
    private BigDecimal totalFee = BigDecimal.ZERO;

    @Column(length = 1000)
    private String notes;

    private Instant cancelledAt;

    @Column(length = 500)
    private String cancelledReason;

    @Column(name = "created_by")
    private UUID createdBy;

    /** Read-only view used for balance aggregation queries. */
    @OneToMany(mappedBy = "membership", fetch = FetchType.LAZY)
    private List<Payment> payments = new ArrayList<>();

    @Version
    private long version;

    public boolean isCancelled() {
        return cancelledAt != null;
    }

    public boolean covers(LocalDate date) {
        return !isCancelled() && !date.isBefore(startDate) && !date.isAfter(endDate);
    }
}

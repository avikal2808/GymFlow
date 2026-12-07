package com.gymflow.backend.repository;

import com.gymflow.backend.domain.Gym;
import com.gymflow.backend.domain.SubscriptionStatus;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Query;

import java.util.List;
import java.util.UUID;

public interface GymRepository extends JpaRepository<Gym, UUID>, JpaSpecificationExecutor<Gym> {

    /**
     * Platform-wide subscription counters, one row per billing state that has at
     * least one gym. Consolidates what used to be five separate per-status
     * {@code countBy*} queries into a single {@code GROUP BY}, so the Super Admin
     * dashboard issues one statement instead of five. States with zero gyms are
     * simply absent from the result and the caller fills them in as zero.
     *
     * <p>{@code gyms.subscription_status} is {@code NOT NULL} (and constrained to
     * the {@link SubscriptionStatus} values), so every gym appears in exactly one
     * row and the row totals also sum to the platform-wide gym count.</p>
     */
    @Query("select g.subscriptionStatus as status, count(g) as total from Gym g group by g.subscriptionStatus")
    List<SubscriptionStatusCount> countGroupedBySubscriptionStatus();

    /** Closed projection for {@link #countGroupedBySubscriptionStatus()}. */
    interface SubscriptionStatusCount {

        SubscriptionStatus getStatus();

        long getTotal();
    }
}

package com.gymflow.backend.repository;

import com.gymflow.backend.domain.Gym;
import com.gymflow.backend.domain.SubscriptionStatus;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.UUID;

public interface GymRepository extends JpaRepository<Gym, UUID>, JpaSpecificationExecutor<Gym> {

    /**
     * Every gym whose owner has switched WhatsApp reminder automation on, in
     * database UUID order. This is the first page of the batch reminder scan and
     * is the Phase&nbsp;1 replacement for n8n hardcoding gym ids.
     */
    @Query("""
            select g from Gym g
            where g.whatsappConnected = true
            order by g.id asc
            """)
    List<Gym> findAllWhatsappConnected();

    /**
     * The same connected-gym scan resumed at {@code afterGym} (inclusive), so a
     * batch request that carries a cursor never re-reads earlier gyms.
     *
     * <p>Ordering and the range comparison both run on the raw {@code uuid}
     * column. The application deliberately never sorts or orders UUIDs in Java:
     * {@code java.util.UUID.compareTo} compares signed longs while PostgreSQL
     * compares unsigned bytes, so the two disagree and a Java-side order would
     * corrupt the cursor.</p>
     */
    @Query("""
            select g from Gym g
            where g.whatsappConnected = true and g.id >= :afterGym
            order by g.id asc
            """)
    List<Gym> findWhatsappConnectedFrom(@Param("afterGym") UUID afterGym);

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

package com.gymflow.backend.repository;

import com.gymflow.backend.domain.Payment;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface PaymentRepository extends JpaRepository<Payment, UUID>, JpaSpecificationExecutor<Payment> {

    @Query("select p from Payment p where p.id = :id and p.gym.id = :gymId")
    Optional<Payment> findInGym(@Param("id") UUID id, @Param("gymId") UUID gymId);

    /** Lookup used to recognise a replayed automated payment. */
    Optional<Payment> findByGymIdAndIdempotencyKey(UUID gymId, String idempotencyKey);

    List<Payment> findByGymIdAndMemberIdOrderByPaidAtDesc(UUID gymId, UUID memberId);

    List<Payment> findByGymIdAndMembershipIdOrderByPaidAtDesc(UUID gymId, UUID membershipId);

    /**
     * Recent-payments feed for the dashboard. {@code member} and {@code membership}
     * are fetched in the same query so mapping a page of payments to their DTOs
     * does not trigger one lazy select per row (N+1).
     */
    @EntityGraph(attributePaths = {"member", "membership"})
    List<Payment> findTop10ByGymIdOrderByPaidAtDesc(UUID gymId);

    /**
     * Filtered/sorted payment search. The entity graph eagerly fetches the
     * {@code member} and {@code membership} to-one associations with a join, so
     * the content query stays a single statement regardless of how many rows a
     * page returns; the Specification (dynamic filters) and the derived count
     * query are unchanged.
     */
    @Override
    @EntityGraph(attributePaths = {"member", "membership"})
    Page<Payment> findAll(Specification<Payment> spec, Pageable pageable);

    @Query("""
            select coalesce(sum(p.amount), 0) from Payment p
            where p.membership.id = :membershipId
            """)
    BigDecimal sumByMembershipId(@Param("membershipId") UUID membershipId);

    @Query("""
            select coalesce(sum(p.amount), 0) from Payment p
            where p.gym.id = :gymId and p.paidAt >= :from and p.paidAt < :to
            """)
    BigDecimal sumInPeriod(@Param("gymId") UUID gymId,
                           @Param("from") Instant from,
                           @Param("to") Instant to);

    @Query("""
            select coalesce(sum(p.amount), 0) from Payment p
            where p.gym.id = :gymId
            """)
    BigDecimal sumByGym(@Param("gymId") UUID gymId);
}

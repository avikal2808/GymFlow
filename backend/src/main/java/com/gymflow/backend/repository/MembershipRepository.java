package com.gymflow.backend.repository;

import com.gymflow.backend.domain.Membership;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.LocalDate;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface MembershipRepository extends JpaRepository<Membership, UUID> {

    @Query("select ms from Membership ms where ms.id = :id and ms.gym.id = :gymId")
    Optional<Membership> findInGym(@Param("id") UUID id, @Param("gymId") UUID gymId);

    /**
     * Locks the membership row for the duration of the transaction. Recording a
     * payment is a read-modify-write over this membership's balance, so the lock
     * serialises concurrent payments and prevents overpayment.
     */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select ms from Membership ms where ms.id = :id and ms.gym.id = :gymId")
    Optional<Membership> findInGymForUpdate(@Param("id") UUID id, @Param("gymId") UUID gymId);

    List<Membership> findByGymIdAndMemberIdOrderByStartDateDesc(UUID gymId, UUID memberId);

    List<Membership> findByGymIdAndMemberIdAndCancelledAtIsNullOrderByStartDateDesc(UUID gymId, UUID memberId);

    /** All live (non-cancelled) memberships for a gym, newest expiry first. */
    @Query("""
            select ms from Membership ms join fetch ms.member
            where ms.gym.id = :gymId and ms.cancelledAt is null
            order by ms.endDate desc
            """)
    List<Membership> findLiveByGym(@Param("gymId") UUID gymId);

    Optional<Membership> findFirstByGymIdAndMemberIdAndCancelledAtIsNullOrderByEndDateDesc(
            UUID gymId, UUID memberId);

    /**
     * Live (non-cancelled) memberships for a gym whose inclusive end date is
     * exactly {@code endDate}, ordered by the database's raw membership UUID.
     *
     * <p>This is the reminder batch's candidate set: it touches only the
     * memberships that can expire on the target date instead of loading every
     * live membership. {@code afterMembershipId}, when set, is an exclusive lower
     * bound that resumes a page inside one gym; the comparison and the ordering
     * both run in the database, never in Java (see
     * {@link GymRepository#findWhatsappConnectedFrom} for why).</p>
     */
    @Query("""
            select ms from Membership ms join fetch ms.member
            where ms.gym.id = :gymId and ms.cancelledAt is null and ms.endDate = :endDate
              and (:afterMembershipId is null or ms.id > :afterMembershipId)
            order by ms.id asc
            """)
    List<Membership> findLiveByGymEndingOn(@Param("gymId") UUID gymId,
                                           @Param("endDate") LocalDate endDate,
                                           @Param("afterMembershipId") UUID afterMembershipId);

    /**
     * All live (non-cancelled) memberships for a gym, ordered by the database's
     * raw membership UUID so the payment-reminder scan paginates on the same key
     * as the expiry scan. {@code afterMembershipId} is the same exclusive resume
     * bound as in {@link #findLiveByGymEndingOn}.
     */
    @Query("""
            select ms from Membership ms join fetch ms.member
            where ms.gym.id = :gymId and ms.cancelledAt is null
              and (:afterMembershipId is null or ms.id > :afterMembershipId)
            order by ms.id asc
            """)
    List<Membership> findLiveByGymOrderById(@Param("gymId") UUID gymId,
                                            @Param("afterMembershipId") UUID afterMembershipId);

    @Query("""
            select ms from Membership ms
            where ms.member.id = :memberId and ms.cancelledAt is null
              and ms.startDate <= :date and ms.endDate >= :date
            """)
    Optional<Membership> findCovering(@Param("memberId") UUID memberId, @Param("date") LocalDate date);

    @Query("""
            select ms from Membership ms
            where ms.member.id = :memberId and ms.cancelledAt is null
              and ms.startDate <= :endDate and ms.endDate >= :startDate
            """)
    List<Membership> findOverlapping(@Param("memberId") UUID memberId,
                                     @Param("startDate") LocalDate startDate,
                                     @Param("endDate") LocalDate endDate);

    @Query("""
            select ms.id as membershipId, ms.member.id as memberId,
                   ms.totalFee as totalFee, coalesce(sum(p.amount), 0) as paidAmount
            from Membership ms left join ms.payments p
            where ms.gym.id = :gymId and ms.cancelledAt is null
            group by ms.id, ms.member.id, ms.totalFee
            """)
    List<MembershipBalanceView> findBalanceRows(@Param("gymId") UUID gymId);

    @Query("""
            select ms.id as membershipId, ms.member.id as memberId,
                   ms.totalFee as totalFee, coalesce(sum(p.amount), 0) as paidAmount
            from Membership ms left join ms.payments p
            where ms.gym.id = :gymId and ms.member.id = :memberId and ms.cancelledAt is null
            group by ms.id, ms.member.id, ms.totalFee
            """)
    List<MembershipBalanceView> findBalanceRowsForMember(@Param("gymId") UUID gymId,
                                                         @Param("memberId") UUID memberId);

    /**
     * Balance rows for an explicit set of memberships only. The reminder batch
     * passes its candidate ids here so the aggregation never scans every live
     * membership in the gym.
     */
    @Query("""
            select ms.id as membershipId, ms.member.id as memberId,
                   ms.totalFee as totalFee, coalesce(sum(p.amount), 0) as paidAmount
            from Membership ms left join ms.payments p
            where ms.gym.id = :gymId and ms.id in :membershipIds
            group by ms.id, ms.member.id, ms.totalFee
            """)
    List<MembershipBalanceView> findBalanceRowsForMembershipIds(@Param("gymId") UUID gymId,
                                                                @Param("membershipIds") Collection<UUID> membershipIds);
}

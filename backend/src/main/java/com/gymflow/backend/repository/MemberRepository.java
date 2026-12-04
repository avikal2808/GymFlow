package com.gymflow.backend.repository;

import com.gymflow.backend.domain.Member;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface MemberRepository extends JpaRepository<Member, UUID> {

    @Query("select m from Member m where m.id = :id and m.gym.id = :gymId")
    Optional<Member> findInGym(@Param("id") UUID id, @Param("gymId") UUID gymId);

    /**
     * Locks the member row for the duration of the transaction. Creating or
     * renewing a membership is a read-modify-write over this member's set of
     * memberships, so the lock serialises concurrent writes and keeps the
     * no-overlap rule correct.
     */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select m from Member m where m.id = :id and m.gym.id = :gymId")
    Optional<Member> findInGymForUpdate(@Param("id") UUID id, @Param("gymId") UUID gymId);

    List<Member> findByGymIdOrderByNameAsc(UUID gymId);

    List<Member> findByGymIdAndArchivedFalseOrderByNameAsc(UUID gymId);

    List<Member> findByGymIdAndArchivedTrueOrderByNameAsc(UUID gymId);

    long countByGymIdAndArchivedFalse(UUID gymId);

    long countByGymIdAndArchivedTrue(UUID gymId);

    /** Platform-wide count of non-archived member records (Super Admin dashboard). */
    long countByArchivedFalse();
}

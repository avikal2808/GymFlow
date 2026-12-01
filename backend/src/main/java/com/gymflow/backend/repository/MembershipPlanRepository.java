package com.gymflow.backend.repository;

import com.gymflow.backend.domain.MembershipPlan;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface MembershipPlanRepository extends JpaRepository<MembershipPlan, UUID> {

    List<MembershipPlan> findByGymIdOrderByDurationMonthsAsc(UUID gymId);

    List<MembershipPlan> findByGymIdAndArchivedFalseOrderByDurationMonthsAsc(UUID gymId);

    @Query("select p from MembershipPlan p where p.id = :id and p.gym.id = :gymId")
    Optional<MembershipPlan> findInGym(@Param("id") UUID id, @Param("gymId") UUID gymId);

    @Query("""
            select count(p) > 0 from MembershipPlan p
            where p.gym.id = :gymId and lower(p.name) = lower(:name) and p.archived = false
            """)
    boolean existsActiveName(@Param("gymId") UUID gymId, @Param("name") String name);

    @Query("""
            select p from MembershipPlan p
            where p.gym.id = :gymId and lower(p.name) = lower(:name) and p.archived = false
            """)
    Optional<MembershipPlan> findActiveByName(@Param("gymId") UUID gymId, @Param("name") String name);
}

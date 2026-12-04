package com.gymflow.backend.repository;

import com.gymflow.backend.domain.Gym;
import com.gymflow.backend.domain.SubscriptionStatus;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;

import java.util.UUID;

public interface GymRepository extends JpaRepository<Gym, UUID>, JpaSpecificationExecutor<Gym> {

    /**
     * Platform-wide count of gyms in a given billing state. Used only by the
     * Super Admin dashboard aggregation; gym-scoped code never calls it.
     */
    long countBySubscriptionStatus(SubscriptionStatus subscriptionStatus);
}

package com.gymflow.backend.repository;

import com.gymflow.backend.domain.AppUser;
import com.gymflow.backend.domain.Role;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface AppUserRepository extends JpaRepository<AppUser, UUID> {

    /**
     * Accounts belonging to one gym, used by the Super Admin gym-detail view to
     * list the owners/staff of an explicitly supplied gym id.
     */
    List<AppUser> findByGymIdOrderByNameAsc(UUID gymId);

    /**
     * Email addresses are stored lower-cased, but the query is defensive so
     * mixed-case logins keep working.
     */
    @Query("select u from AppUser u where lower(u.email) = lower(:email)")
    Optional<AppUser> findByEmailIgnoreCase(@Param("email") String email);

    @Query("select count(u) > 0 from AppUser u where lower(u.email) = lower(:email)")
    boolean existsByEmailIgnoreCase(@Param("email") String email);

    /**
     * Left join so gym-less platform administrators (gym_id is NULL) are still
     * loaded; an inner join fetch would return empty for them.
     */
    @Query("select u from AppUser u left join fetch u.gym where u.id = :id")
    Optional<AppUser> findWithGymById(@Param("id") UUID id);

    @Query("select count(u) > 0 from AppUser u where u.role = :role and u.active = true")
    boolean existsByRoleAndActiveTrue(@Param("role") Role role);

    @Query("select count(u) > 0 from AppUser u where u.role = :role")
    boolean existsByRole(@Param("role") Role role);

    /**
     * Role-guarded reactivation used by the emergency recovery procedure. The
     * {@code role = :role} conjunct is what makes it impossible to promote an
     * OWNER/STAFF account: the statement simply updates zero rows for them.
     */
    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("update AppUser u set u.active = true, u.version = u.version + 1 where u.id = :id and u.role = :role")
    int reactivate(@Param("id") UUID id, @Param("role") Role role);

    /**
     * Advances the administrator access-token generation, revoking every admin
     * access token issued before this call. Used by emergency recovery; the
     * {@code role = :role} conjunct keeps it from ever touching an OWNER/STAFF
     * account, mirroring {@link #reactivate}.
     */
    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("update AppUser u set u.adminTokenVersion = u.adminTokenVersion + 1 "
            + "where u.id = :id and u.role = :role")
    int revokeAdminAccessTokens(@Param("id") UUID id, @Param("role") Role role);
}

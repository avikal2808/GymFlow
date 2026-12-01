package com.gymflow.backend.repository;

import com.gymflow.backend.domain.MessageWallet;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Optional;
import java.util.UUID;

public interface MessageWalletRepository extends JpaRepository<MessageWallet, UUID> {

    /**
     * Row-level lock used while charging for a message so concurrent reminder
     * sends cannot overdraw the wallet.
     */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select w from MessageWallet w where w.gymId = :gymId")
    Optional<MessageWallet> findForUpdate(@Param("gymId") UUID gymId);
}

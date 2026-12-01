package com.gymflow.backend.service;

import com.gymflow.backend.common.ApiException;
import com.gymflow.backend.common.MoneyUtils;
import com.gymflow.backend.common.PageResponse;
import com.gymflow.backend.config.GymFlowProperties;
import com.gymflow.backend.domain.MessageWallet;
import com.gymflow.backend.domain.WalletTransaction;
import com.gymflow.backend.domain.WalletTransactionType;
import com.gymflow.backend.repository.GymRepository;
import com.gymflow.backend.repository.MessageWalletRepository;
import com.gymflow.backend.repository.WalletTransactionRepository;
import com.gymflow.backend.security.SecurityUtils;
import com.gymflow.backend.web.dto.WalletDtos;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;

@Service
public class WalletService {

    private final MessageWalletRepository walletRepository;
    private final WalletTransactionRepository transactionRepository;
    private final GymRepository gymRepository;
    private final GymFlowProperties properties;

    public WalletService(MessageWalletRepository walletRepository,
                         WalletTransactionRepository transactionRepository,
                         GymRepository gymRepository,
                         GymFlowProperties properties) {
        this.walletRepository = walletRepository;
        this.transactionRepository = transactionRepository;
        this.gymRepository = gymRepository;
        this.properties = properties;
    }

    @Transactional(readOnly = true)
    public PageResponse<WalletDtos.WalletTransactionResponse> transactions(int page, int size) {
        if (page < 0) {
            throw ApiException.badRequest("INVALID_PAGE", "Page must be zero or greater");
        }
        if (size < 1 || size > 100) {
            throw ApiException.badRequest("INVALID_PAGE_SIZE", "Page size must be between 1 and 100");
        }
        Page<WalletTransaction> result = transactionRepository.findByGymIdOrderByCreatedAtDesc(
                SecurityUtils.requireGymId(), PageRequest.of(page, size));
        return PageResponse.from(result, WalletDtos.WalletTransactionResponse::from);
    }

    @Transactional(readOnly = true)
    public WalletDtos.WalletResponse currentWallet() {
        return walletFor(SecurityUtils.requireGymId());
    }

    @Transactional(readOnly = true)
    public WalletDtos.WalletResponse walletFor(UUID gymId) {
        BigDecimal balance = walletRepository.findById(gymId)
                .map(MessageWallet::getBalance)
                .map(MoneyUtils::moneyOrZero)
                .orElse(MoneyUtils.ZERO);
        BigDecimal threshold = MoneyUtils.moneyOrZero(properties.whatsapp().walletLowBalanceThreshold());
        List<WalletDtos.WalletTransactionResponse> transactions = transactionRepository
                .findTop10ByGymIdOrderByCreatedAtDesc(gymId)
                .stream()
                .map(WalletDtos.WalletTransactionResponse::from)
                .toList();
        return new WalletDtos.WalletResponse(
                gymId,
                balance,
                threshold,
                balance.compareTo(threshold) < 0,
                transactions);
    }

    @Transactional(readOnly = true)
    public BigDecimal balance(UUID gymId) {
        return walletRepository.findById(gymId)
                .map(MessageWallet::getBalance)
                .map(MoneyUtils::moneyOrZero)
                .orElse(MoneyUtils.ZERO);
    }

    @Transactional
    public WalletDtos.WalletResponse topUp(UUID gymId, BigDecimal amount, String description,
                                           String reference, UUID createdBy) {
        if (amount == null || amount.signum() <= 0) {
            throw ApiException.badRequest("INVALID_TOP_UP_AMOUNT", "Top-up amount must be greater than zero");
        }
        if (!gymRepository.existsById(gymId)) {
            throw ApiException.notFound("GYM_NOT_FOUND", "Gym account not found");
        }
        MessageWallet wallet = lockOrCreate(gymId);
        BigDecimal newBalance = MoneyUtils.moneyOrZero(wallet.getBalance().add(MoneyUtils.money(amount)));
        wallet.setBalance(newBalance);
        walletRepository.save(wallet);
        transactionRepository.save(transaction(gymId, WalletTransactionType.TOP_UP, amount, newBalance,
                description == null ? "Wallet top-up" : description, reference, createdBy));
        return walletFor(gymId);
    }

    /**
     * Charges the prepaid wallet for one outbound WhatsApp message. The row lock
     * prevents two concurrent reminder dispatches from overdrawing the wallet.
     */
    @Transactional
    public ChargeResult charge(UUID gymId, BigDecimal amount, String description, String reference) {
        MessageWallet wallet = lockOrCreate(gymId);
        BigDecimal charge = MoneyUtils.moneyOrZero(amount);
        BigDecimal balance = MoneyUtils.moneyOrZero(wallet.getBalance());
        if (charge.signum() == 0) {
            return new ChargeResult(MoneyUtils.ZERO, balance);
        }
        if (balance.compareTo(charge) < 0) {
            throw ApiException.paymentRequired("WALLET_INSUFFICIENT_BALANCE",
                    "The WhatsApp wallet balance is INR " + balance.toPlainString()
                            + " but this message costs INR " + charge.toPlainString()
                            + ". Top up the wallet to resume reminders.");
        }
        BigDecimal newBalance = balance.subtract(charge);
        wallet.setBalance(newBalance);
        walletRepository.save(wallet);
        transactionRepository.save(transaction(gymId, WalletTransactionType.DEDUCTION, charge, newBalance,
                description == null ? "WhatsApp message" : description, reference, null));
        return new ChargeResult(charge, newBalance);
    }

    private MessageWallet lockOrCreate(UUID gymId) {
        return walletRepository.findForUpdate(gymId).orElseGet(() -> {
            MessageWallet wallet = new MessageWallet(gymId, MoneyUtils.ZERO);
            return walletRepository.saveAndFlush(wallet);
        });
    }

    private WalletTransaction transaction(UUID gymId, WalletTransactionType type, BigDecimal amount,
                                          BigDecimal balanceAfter, String description, String reference,
                                          UUID createdBy) {
        WalletTransaction transaction = new WalletTransaction();
        transaction.setGymId(gymId);
        transaction.setType(type);
        transaction.setAmount(MoneyUtils.money(amount));
        transaction.setBalanceAfter(MoneyUtils.money(balanceAfter));
        transaction.setDescription(description);
        transaction.setReference(reference);
        transaction.setCreatedBy(createdBy);
        return transaction;
    }

    public record ChargeResult(BigDecimal charged, BigDecimal balance) {
    }
}

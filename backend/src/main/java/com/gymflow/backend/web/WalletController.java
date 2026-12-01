package com.gymflow.backend.web;

import com.gymflow.backend.common.PageResponse;
import com.gymflow.backend.service.WalletService;
import com.gymflow.backend.web.dto.WalletDtos;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/wallet")
public class WalletController {

    private final WalletService walletService;

    public WalletController(WalletService walletService) {
        this.walletService = walletService;
    }

    @GetMapping
    public WalletDtos.WalletResponse wallet() {
        return walletService.currentWallet();
    }

    @GetMapping("/transactions")
    public PageResponse<WalletDtos.WalletTransactionResponse> transactions(
            @RequestParam(name = "page", defaultValue = "0") int page,
            @RequestParam(name = "size", defaultValue = "20") int size) {
        return walletService.transactions(page, size);
    }
}

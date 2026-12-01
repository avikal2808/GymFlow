package com.gymflow.backend.web;

import com.gymflow.backend.common.PageResponse;
import com.gymflow.backend.domain.PaymentMethod;
import com.gymflow.backend.service.PaymentService;
import com.gymflow.backend.web.dto.PaymentDtos;
import jakarta.validation.Valid;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

@RestController
public class PaymentController {

    private final PaymentService paymentService;

    public PaymentController(PaymentService paymentService) {
        this.paymentService = paymentService;
    }

    @GetMapping("/api/members/{memberId}/payments")
    public List<PaymentDtos.PaymentResponse> memberPayments(@PathVariable UUID memberId) {
        return paymentService.listForMember(memberId);
    }

    @PostMapping("/api/members/{memberId}/payments")
    @ResponseStatus(HttpStatus.CREATED)
    public PaymentDtos.PaymentResponse record(@PathVariable UUID memberId,
                                              @Valid @RequestBody PaymentDtos.CreatePaymentRequest request) {
        return paymentService.record(memberId, request);
    }

    @GetMapping("/api/payments")
    public PageResponse<PaymentDtos.PaymentResponse> search(
            @RequestParam(name = "from", required = false)
            @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
            @RequestParam(name = "to", required = false)
            @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to,
            @RequestParam(name = "method", required = false) PaymentMethod method,
            @RequestParam(name = "memberId", required = false) UUID memberId,
            @RequestParam(name = "page", defaultValue = "0") int page,
            @RequestParam(name = "size", defaultValue = "20") int size) {
        return paymentService.search(from, to, method, memberId, page, size);
    }

    @GetMapping("/api/payments/{paymentId}")
    public PaymentDtos.PaymentResponse get(@PathVariable UUID paymentId) {
        return paymentService.get(paymentId);
    }
}

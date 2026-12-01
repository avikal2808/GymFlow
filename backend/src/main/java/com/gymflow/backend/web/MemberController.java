package com.gymflow.backend.web;

import com.gymflow.backend.common.PageResponse;
import com.gymflow.backend.domain.MemberStatus;
import com.gymflow.backend.security.SecurityUtils;
import com.gymflow.backend.service.MemberPaymentSyncService;
import com.gymflow.backend.service.MemberService;
import com.gymflow.backend.web.dto.MemberDtos;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.util.UUID;

@RestController
@RequestMapping("/api/members")
public class MemberController {

    private final MemberService memberService;
    private final MemberPaymentSyncService memberPaymentSyncService;

    public MemberController(MemberService memberService, MemberPaymentSyncService memberPaymentSyncService) {
        this.memberService = memberService;
        this.memberPaymentSyncService = memberPaymentSyncService;
    }

    @GetMapping
    public PageResponse<MemberDtos.MemberResponse> search(
            @RequestParam(name = "q", required = false) String query,
            @RequestParam(name = "status", required = false) MemberStatus status,
            @RequestParam(name = "archived", defaultValue = "false") Boolean archived,
            @RequestParam(name = "page", defaultValue = "0") int page,
            @RequestParam(name = "size", defaultValue = "20") int size,
            @RequestParam(name = "sort", defaultValue = "name") String sort,
            @RequestParam(name = "direction", defaultValue = "asc") String direction) {
        return memberService.search(query, status, archived, page, size, sort, direction);
    }

    @GetMapping("/{memberId}")
    public MemberDtos.MemberResponse get(@PathVariable UUID memberId) {
        return memberService.get(memberId);
    }

    @GetMapping("/{memberId}/profile")
    public MemberDtos.MemberProfileResponse profile(@PathVariable UUID memberId) {
        return memberService.profile(memberId);
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public MemberDtos.MemberResponse create(@Valid @RequestBody MemberDtos.CreateMemberRequest request) {
        return memberService.create(request);
    }

    @PutMapping("/{memberId}")
    public MemberDtos.MemberResponse update(@PathVariable UUID memberId,
                                            @Valid @RequestBody MemberDtos.UpdateMemberRequest request) {
        return memberService.update(memberId, request);
    }

    /**
     * Records an owner-confirmed payment. The member is matched inside the caller's
     * gym by phone and name; a new member is created when there is no match.
     */
    @PostMapping("/payment-sync")
    public MemberDtos.PaymentSyncResponse paymentSync(@Valid @RequestBody MemberDtos.PaymentSyncRequest request) {
        return memberPaymentSyncService.sync(SecurityUtils.requireGymId(), SecurityUtils.requireUserId(), request);
    }

    @PostMapping("/{memberId}/archive")
    @PreAuthorize("hasRole('OWNER')")
    public MemberDtos.MemberResponse archive(@PathVariable UUID memberId) {
        return memberService.archive(memberId);
    }

    @PostMapping("/{memberId}/restore")
    @PreAuthorize("hasRole('OWNER')")
    public MemberDtos.MemberResponse restore(@PathVariable UUID memberId) {
        return memberService.restore(memberId);
    }
}

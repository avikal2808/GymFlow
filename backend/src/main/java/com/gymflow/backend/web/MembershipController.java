package com.gymflow.backend.web;

import com.gymflow.backend.service.MembershipService;
import com.gymflow.backend.web.dto.MembershipDtos;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.UUID;

@RestController
public class MembershipController {

    private final MembershipService membershipService;

    public MembershipController(MembershipService membershipService) {
        this.membershipService = membershipService;
    }

    @GetMapping("/api/members/{memberId}/memberships")
    public List<MembershipDtos.MembershipResponse> history(@PathVariable UUID memberId) {
        return membershipService.listForMember(memberId);
    }

    @GetMapping("/api/members/{memberId}/memberships/current")
    public MembershipDtos.MembershipResponse current(@PathVariable UUID memberId) {
        return membershipService.current(memberId);
    }

    @GetMapping("/api/members/{memberId}/renewal-quote")
    public MembershipDtos.RenewalQuoteResponse quote(@PathVariable UUID memberId,
                                                    @RequestParam UUID planId) {
        return membershipService.quote(memberId, planId);
    }

    @PostMapping("/api/members/{memberId}/memberships")
    @ResponseStatus(HttpStatus.CREATED)
    public MembershipDtos.MembershipResponse activate(@PathVariable UUID memberId,
                                                      @Valid @RequestBody MembershipDtos.ActivateMembershipRequest request) {
        return membershipService.activate(memberId, request);
    }

    @PostMapping("/api/members/{memberId}/memberships/renew")
    @ResponseStatus(HttpStatus.CREATED)
    public MembershipDtos.MembershipResponse renew(@PathVariable UUID memberId,
                                                   @Valid @RequestBody MembershipDtos.RenewMembershipRequest request) {
        return membershipService.renew(memberId, request);
    }

    @PostMapping("/api/memberships/{membershipId}/cancel")
    @PreAuthorize("hasRole('OWNER')")
    public MembershipDtos.MembershipResponse cancel(@PathVariable UUID membershipId,
                                                    @Valid @RequestBody MembershipDtos.CancelMembershipRequest request) {
        return membershipService.cancel(membershipId, request);
    }
}

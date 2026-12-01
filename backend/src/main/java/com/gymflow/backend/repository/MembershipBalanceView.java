package com.gymflow.backend.repository;

import java.math.BigDecimal;
import java.util.UUID;

/**
 * Aggregated billed/paid amounts for one membership. Used to compute outstanding
 * balances without loading every payment row.
 */
public interface MembershipBalanceView {

    UUID getMembershipId();

    UUID getMemberId();

    BigDecimal getTotalFee();

    BigDecimal getPaidAmount();
}

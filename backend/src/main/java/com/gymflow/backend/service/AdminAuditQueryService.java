package com.gymflow.backend.service;

import com.gymflow.backend.common.PageResponse;
import com.gymflow.backend.domain.AdminAuditLog;
import com.gymflow.backend.repository.AdminAuditLogRepository;
import com.gymflow.backend.web.dto.AdminDtos;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.UUID;

/**
 * Read-only access to the administrative audit trail for the Super Admin API.
 *
 * <p>There is deliberately no create, update or delete operation here: rows are
 * written only by {@link AdminAuditService} (insert-only) and this service only
 * reads them. The repository itself publishes no mutating method.</p>
 */
@Service
public class AdminAuditQueryService {

    private final AdminAuditLogRepository auditLogRepository;
    private final ZoneId zoneId;

    public AdminAuditQueryService(AdminAuditLogRepository auditLogRepository, ZoneId zoneId) {
        this.auditLogRepository = auditLogRepository;
        this.zoneId = zoneId;
    }

    @Transactional(readOnly = true)
    public PageResponse<AdminDtos.AdminAuditEntry> list(Integer page, Integer size, UUID gymId,
                                                        String action, LocalDate from, LocalDate to) {
        Pageable pageable = AdminPagination.pageable(page, size, Sort.by(Sort.Order.desc("createdAt")));
        String actionFilter = (action == null || action.isBlank()) ? null : action.trim();
        // A date range is interpreted in the business timezone: `from` from the
        // start of that day, `to` up to (but excluding) the start of the next day.
        Instant fromInstant = from == null ? null : from.atStartOfDay(zoneId).toInstant();
        Instant toInstant = to == null ? null : to.plusDays(1).atStartOfDay(zoneId).toInstant();
        Page<AdminAuditLog> result = auditLogRepository.search(gymId, actionFilter, fromInstant, toInstant, pageable);
        return PageResponse.from(result, AdminDtos.AdminAuditEntry::from);
    }
}

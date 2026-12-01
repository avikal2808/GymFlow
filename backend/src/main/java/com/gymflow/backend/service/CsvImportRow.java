package com.gymflow.backend.service;

import com.gymflow.backend.domain.Gender;

import java.math.BigDecimal;
import java.time.LocalDate;

/** One fully parsed CSV row, before validation against the tenant's data. */
public record CsvImportRow(
        int rowNumber,
        String name,
        String phone,
        String email,
        Gender gender,
        LocalDate dateOfBirth,
        LocalDate joinDate,
        String address,
        String notes,
        Boolean whatsappOptIn,
        String planName,
        LocalDate planStart,
        BigDecimal totalFee
) {
}

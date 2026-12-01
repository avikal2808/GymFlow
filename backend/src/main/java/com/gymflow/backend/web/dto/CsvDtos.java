package com.gymflow.backend.web.dto;

import java.util.List;

public final class CsvDtos {

    private CsvDtos() {
    }

    public enum RowStatus {
        IMPORTED,
        DUPLICATE,
        INVALID,
        LIMIT_REACHED
    }

    public record ImportRowResult(int rowNumber, String name, String phone, RowStatus status, String message) {
    }

    public record ImportResult(
            int totalRows,
            int imported,
            int skipped,
            int failed,
            List<ImportRowResult> rows
    ) {
    }
}

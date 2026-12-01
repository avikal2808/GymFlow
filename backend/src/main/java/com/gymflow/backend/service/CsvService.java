package com.gymflow.backend.service;

import com.gymflow.backend.common.ApiException;
import com.gymflow.backend.common.PhoneNumbers;
import com.gymflow.backend.domain.Gender;
import com.gymflow.backend.domain.Gym;
import com.gymflow.backend.domain.MemberStatus;
import com.gymflow.backend.security.SecurityUtils;
import com.gymflow.backend.web.dto.CsvDtos;
import com.gymflow.backend.web.dto.MemberDtos;
import org.apache.commons.csv.CSVFormat;
import org.apache.commons.csv.CSVParser;
import org.apache.commons.csv.CSVPrinter;
import org.apache.commons.csv.CSVRecord;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.web.multipart.MultipartFile;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.Reader;
import java.io.StringWriter;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

@Service
public class CsvService {

    private static final int MAX_ROWS = 2000;

    private static final List<String> EXPORT_HEADERS = List.of(
            "Name", "Phone", "Email", "Gender", "DateOfBirth", "JoinDate", "Address", "Notes",
            "WhatsAppOptIn", "Status", "CurrentPlan", "MembershipStart", "MembershipEnd",
            "TotalBilled", "TotalPaid", "OutstandingBalance", "Archived");

    private static final List<String> IMPORT_HEADERS = List.of(
            "name", "phone", "email", "gender", "date_of_birth", "join_date", "address", "notes",
            "whatsapp_opt_in", "plan", "plan_start", "total_fee");

    private static final DateTimeFormatter DMY_SLASH = DateTimeFormatter.ofPattern("d/M/uuuu");
    private static final DateTimeFormatter DMY_DASH = DateTimeFormatter.ofPattern("d-M-uuuu");

    private final MemberService memberService;
    private final CsvRowImporter rowImporter;
    private final GymService gymService;
    private final Clock clock;

    public CsvService(MemberService memberService, CsvRowImporter rowImporter, GymService gymService,
                      Clock clock) {
        this.memberService = memberService;
        this.rowImporter = rowImporter;
        this.gymService = gymService;
        this.clock = clock;
    }

    public byte[] importTemplate() {
        StringWriter writer = new StringWriter();
        try (CSVPrinter printer = new CSVPrinter(writer, CSVFormat.DEFAULT.builder()
                .setHeader(IMPORT_HEADERS.toArray(String[]::new))
                .build())) {
            printer.printRecord("Rahul Sharma", "9876543210", "rahul@example.com", "MALE",
                    "1995-04-12", "2026-11-01", "12 MG Road, Indore", "Morning batch", "true",
                    "Monthly", "2026-11-01", "1500.00");
        } catch (IOException ex) {
            throw new IllegalStateException("Unable to build CSV template", ex);
        }
        return writer.toString().getBytes(StandardCharsets.UTF_8);
    }

    public CsvDtos.ImportResult importCsv(MultipartFile file) {
        Gym gym = gymService.requireCurrentWritableGym();
        if (file == null || file.isEmpty()) {
            throw ApiException.badRequest("EMPTY_FILE", "Upload a CSV file containing members");
        }

        byte[] bytes;
        try {
            bytes = file.getBytes();
        } catch (IOException ex) {
            throw ApiException.badRequest("UNREADABLE_FILE", "The uploaded file could not be read");
        }
        bytes = stripBom(bytes);

        UUID gymId = gym.getId();
        UUID actorId = SecurityUtils.requireUserId();
        LocalDate today = LocalDate.now(clock);

        List<CsvDtos.ImportRowResult> results = new ArrayList<>();
        Set<String> phonesInFile = new HashSet<>();
        int imported = 0;
        int skipped = 0;
        int failed = 0;

        try (Reader reader = new InputStreamReader(new ByteArrayInputStream(bytes), StandardCharsets.UTF_8);
             CSVParser parser = CSVFormat.DEFAULT.builder()
                     .setHeader()
                     .setSkipHeaderRecord(true)
                     .setIgnoreHeaderCase(true)
                     .setTrim(true)
                     .setIgnoreEmptyLines(true)
                     .build()
                     .parse(reader)) {

            Map<String, Integer> columns = columnIndexes(parser.getHeaderNames());
            if (!hasColumn(columns, "name") || !hasColumn(columns, "phone")) {
                throw ApiException.badRequest("INVALID_CSV_HEADER",
                        "The CSV must include at least the 'name' and 'phone' columns");
            }

            // Materialise first so an oversized file is rejected before any row is
            // committed. Import rows use independent transactions.
            List<CSVRecord> records = parser.getRecords();
            if (records.size() > MAX_ROWS) {
                throw ApiException.badRequest("TOO_MANY_ROWS",
                        "A single import may contain at most " + MAX_ROWS + " rows");
            }

            for (CSVRecord record : records) {
                int line = (int) record.getRecordNumber() + 1;
                CsvImportRow row;
                try {
                    row = parseRow(record, columns, line);
                    String normalizedPhone = MemberService.normalizePhone(row.phone());
                    if (!phonesInFile.add(PhoneNumbers.key(normalizedPhone))) {
                        results.add(new CsvDtos.ImportRowResult(line, row.name(), normalizedPhone,
                                CsvDtos.RowStatus.DUPLICATE,
                                "Duplicate phone number within this file"));
                        skipped++;
                        continue;
                    }
                } catch (RuntimeException ex) {
                    String name = cell(record, columns, "name", "member_name", "member");
                    String phone = cell(record, columns, "phone", "mobile", "phone_number");
                    results.add(new CsvDtos.ImportRowResult(line, safe(name), safe(phone),
                            CsvDtos.RowStatus.INVALID, message(ex)));
                    failed++;
                    continue;
                }

                try {
                    CsvRowImporter.Outcome outcome = rowImporter.importRow(gymId, actorId, row, today);
                    results.add(new CsvDtos.ImportRowResult(line, row.name(), row.phone(),
                            outcome.status(), outcome.message()));
                    switch (outcome.status()) {
                        case IMPORTED -> imported++;
                        case INVALID -> failed++;
                        default -> skipped++;
                    }
                } catch (ApiException ex) {
                    results.add(new CsvDtos.ImportRowResult(line, row.name(), row.phone(),
                            CsvDtos.RowStatus.INVALID, ex.getMessage()));
                    failed++;
                } catch (DataIntegrityViolationException ex) {
                    results.add(new CsvDtos.ImportRowResult(line, row.name(), row.phone(),
                            CsvDtos.RowStatus.DUPLICATE,
                            "This phone number is already used by another member"));
                    skipped++;
                }
            }
        } catch (ApiException ex) {
            throw ex;
        } catch (IOException | IllegalArgumentException ex) {
            throw ApiException.badRequest("INVALID_CSV", "The file is not a readable CSV: " + ex.getMessage());
        }

        return new CsvDtos.ImportResult(results.size(), imported, skipped, failed, results);
    }

    public byte[] export(String query, MemberStatus status, Boolean archived) {
        List<MemberDtos.MemberResponse> members = memberService.export(query, status, archived);
        StringWriter writer = new StringWriter();
        try (CSVPrinter printer = new CSVPrinter(writer, CSVFormat.DEFAULT.builder()
                .setHeader(EXPORT_HEADERS.toArray(String[]::new))
                .build())) {
            for (MemberDtos.MemberResponse member : members) {
                printer.printRecord(
                        safe(member.name()),
                        safe(member.phone()),
                        safe(member.email()),
                        member.gender() == null ? "" : member.gender().name(),
                        member.dateOfBirth() == null ? "" : member.dateOfBirth().toString(),
                        member.joinDate() == null ? "" : member.joinDate().toString(),
                        safe(member.address()),
                        safe(member.notes()),
                        member.whatsappOptIn(),
                        member.status().name(),
                        safe(member.currentPlanName()),
                        member.membershipStart() == null ? "" : member.membershipStart().toString(),
                        member.membershipEnd() == null ? "" : member.membershipEnd().toString(),
                        member.totalBilled().toPlainString(),
                        member.totalPaid().toPlainString(),
                        member.outstandingBalance().toPlainString(),
                        member.archived());
            }
        } catch (IOException ex) {
            throw new IllegalStateException("Unable to build CSV export", ex);
        }
        return writer.toString().getBytes(StandardCharsets.UTF_8);
    }

    public String exportFilename() {
        return "gymflow-members-" + LocalDate.now(clock) + ".csv";
    }

    private CsvImportRow parseRow(CSVRecord record, Map<String, Integer> columns, int line) {
        String name = cell(record, columns, "name", "member_name", "member");
        if (name == null || name.isBlank()) {
            throw new IllegalArgumentException("Name is required");
        }
        String phone = cell(record, columns, "phone", "mobile", "phone_number");
        if (phone == null || phone.isBlank()) {
            throw new IllegalArgumentException("Phone number is required");
        }
        MemberService.normalizePhone(phone);

        String email = trimToNull(cell(record, columns, "email", "email_address"));
        if (email != null && !email.matches("^[^@\\s]+@[^@\\s]+\\.[^@\\s]+$")) {
            throw new IllegalArgumentException("Email address is invalid");
        }
        String genderValue = trimToNull(cell(record, columns, "gender", "sex"));
        Gender gender = null;
        if (genderValue != null) {
            try {
                gender = Gender.valueOf(genderValue.toUpperCase(Locale.ROOT));
            } catch (IllegalArgumentException ex) {
                throw new IllegalArgumentException("Gender must be MALE, FEMALE or OTHER");
            }
        }

        LocalDate dateOfBirth = parseDate(cell(record, columns, "date_of_birth", "dob", "birth_date"),
                "date of birth");
        LocalDate joinDate = parseDate(cell(record, columns, "join_date", "joining_date"),
                "joining date");
        LocalDate today = LocalDate.now(clock);
        if (joinDate != null && joinDate.isAfter(today)) {
            throw new IllegalArgumentException("Joining date cannot be in the future");
        }

        Boolean whatsappOptIn = parseBoolean(cell(record, columns, "whatsapp_opt_in", "opt_in", "whatsapp"));
        String planName = trimToNull(cell(record, columns, "plan", "plan_name", "membership_plan"));
        LocalDate planStart = parseDate(cell(record, columns, "plan_start", "membership_start", "start_date"),
                "plan start date");
        BigDecimal totalFee = parseMoney(cell(record, columns, "total_fee", "fee", "amount"));

        if (planName == null && (planStart != null || totalFee != null)) {
            throw new IllegalArgumentException("A plan is required when plan_start or total_fee is supplied");
        }

        return new CsvImportRow(
                line,
                name.trim(),
                phone,
                email,
                gender,
                dateOfBirth,
                joinDate,
                trimToNull(cell(record, columns, "address")),
                trimToNull(cell(record, columns, "notes", "note")),
                whatsappOptIn,
                planName,
                planStart,
                totalFee);
    }

    private static Map<String, Integer> columnIndexes(List<String> headerNames) {
        Map<String, Integer> columns = new HashMap<>();
        for (int i = 0; i < headerNames.size(); i++) {
            String normalized = normalizeHeader(headerNames.get(i));
            if (!normalized.isEmpty()) {
                columns.putIfAbsent(normalized, i);
            }
        }
        return columns;
    }

    private static boolean hasColumn(Map<String, Integer> columns, String name) {
        return columns.containsKey(name);
    }

    private static String cell(CSVRecord record, Map<String, Integer> columns, String... aliases) {
        for (String alias : aliases) {
            Integer index = columns.get(alias);
            if (index != null && index < record.size()) {
                String value = record.get(index);
                if (value != null && !value.isBlank()) {
                    return value.trim();
                }
            }
        }
        return null;
    }

    private static String normalizeHeader(String header) {
        if (header == null) {
            return "";
        }
        return header.replace("\uFEFF", "")
                .trim()
                .toLowerCase(Locale.ROOT)
                .replaceAll("[^a-z0-9]+", "_")
                .replaceAll("^_+|_+$", "");
    }

    private static LocalDate parseDate(String value, String field) {
        if (value == null || value.isBlank()) {
            return null;
        }
        String trimmed = value.trim();
        try {
            return LocalDate.parse(trimmed);
        } catch (DateTimeParseException ignored) {
            // fall through to Indian-style dates
        }
        try {
            return LocalDate.parse(trimmed, DMY_SLASH);
        } catch (DateTimeParseException ignored) {
            // fall through
        }
        try {
            return LocalDate.parse(trimmed, DMY_DASH);
        } catch (DateTimeParseException ex) {
            throw new IllegalArgumentException("Invalid " + field + " '" + value
                    + "'. Use YYYY-MM-DD or DD/MM/YYYY.");
        }
    }

    private static Boolean parseBoolean(String value) {
        if (value == null || value.isBlank()) {
            return null;
        }
        return switch (value.trim().toLowerCase(Locale.ROOT)) {
            case "true", "yes", "y", "1" -> true;
            case "false", "no", "n", "0" -> false;
            default -> throw new IllegalArgumentException("whatsapp_opt_in must be true or false");
        };
    }

    private static BigDecimal parseMoney(String value) {
        if (value == null || value.isBlank()) {
            return null;
        }
        try {
            String cleaned = value.replaceAll("[^0-9.\\-]", "");
            BigDecimal amount = new BigDecimal(cleaned);
            if (amount.signum() < 0) {
                throw new IllegalArgumentException("total_fee cannot be negative");
            }
            return amount;
        } catch (NumberFormatException ex) {
            throw new IllegalArgumentException("Invalid total_fee '" + value + "'");
        }
    }

    private static byte[] stripBom(byte[] bytes) {
        if (bytes.length >= 3 && (bytes[0] & 0xFF) == 0xEF && (bytes[1] & 0xFF) == 0xBB
                && (bytes[2] & 0xFF) == 0xBF) {
            byte[] stripped = new byte[bytes.length - 3];
            System.arraycopy(bytes, 3, stripped, 0, stripped.length);
            return stripped;
        }
        return bytes;
    }

    private static String safe(String value) {
        return value == null ? "" : value;
    }

    private static String message(RuntimeException ex) {
        String message = ex.getMessage();
        return message == null || message.isBlank() ? "Invalid row" : message;
    }

    private static String trimToNull(String value) {
        if (value == null) {
            return null;
        }
        String trimmed = value.trim();
        return trimmed.isEmpty() ? null : trimmed;
    }
}

package com.gymflow.backend.common;

/**
 * Phone number conventions for the Indian market.
 *
 * <p>Numbers are stored as digits; a leading 0 is removed. For duplicate checks
 * the last ten digits are used as the key, so "+91 98765 43210", "098765 43210"
 * and "9876543210" are recognised as the same member.</p>
 */
public final class PhoneNumbers {

    private PhoneNumbers() {
    }

    public static String normalize(String raw) {
        if (raw == null || raw.isBlank()) {
            throw ApiException.badRequest("INVALID_PHONE", "Phone number is required");
        }
        String digits = raw.replaceAll("[^0-9]", "");
        if (digits.length() == 11 && digits.startsWith("0")) {
            digits = digits.substring(1);
        }
        if (digits.length() < 10 || digits.length() > 15) {
            throw ApiException.badRequest("INVALID_PHONE",
                    "Enter a valid phone number with 10 to 15 digits");
        }
        return digits;
    }

    /** Comparison key that treats national and +91 forms as the same number. */
    public static String key(String normalizedDigits) {
        if (normalizedDigits == null) {
            return "";
        }
        String digits = normalizedDigits.replaceAll("[^0-9]", "");
        if (digits.length() == 12 && digits.startsWith("91")) {
            return digits.substring(2);
        }
        if (digits.length() > 10) {
            return digits.substring(digits.length() - 10);
        }
        return digits;
    }
}

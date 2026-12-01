package com.gymflow.backend.domain;

public enum NotificationType {
    EXPIRY_7D,
    EXPIRY_3D,
    EXPIRY_1D,
    PAYMENT_REMINDER,
    WELCOME,
    RENEWAL_CONFIRMATION,
    MANUAL;

    public boolean isExpiryReminder() {
        return this == EXPIRY_7D || this == EXPIRY_3D || this == EXPIRY_1D;
    }
}

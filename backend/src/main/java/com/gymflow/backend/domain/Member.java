package com.gymflow.backend.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import jakarta.persistence.Version;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.time.Instant;
import java.time.LocalDate;
import java.util.UUID;

@Entity
@Table(name = "members")
@Getter
@Setter
@NoArgsConstructor
public class Member extends BaseEntity {

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "gym_id", nullable = false)
    private Gym gym;

    @Column(nullable = false, length = 120)
    private String name;

    /** Normalised to digits only (optionally with leading country code). */
    @Column(nullable = false, length = 20)
    private String phone;

    @Column(length = 160)
    private String email;

    @Enumerated(EnumType.STRING)
    @Column(length = 20)
    private Gender gender;

    private LocalDate dateOfBirth;

    @Column(nullable = false)
    private LocalDate joinDate = LocalDate.now();

    @Column(length = 500)
    private String address;

    @Column(length = 1000)
    private String notes;

    @Column(nullable = false)
    private boolean whatsappOptIn = true;

    @Column(nullable = false)
    private boolean archived = false;

    private Instant archivedAt;

    /** The account that created the member. Nullable for imported/seeded data. */
    @Column(name = "created_by")
    private UUID createdBy;

    @Version
    private long version;

    public void archive() {
        this.archived = true;
        this.archivedAt = Instant.now();
    }

    public void restore() {
        this.archived = false;
        this.archivedAt = null;
    }
}

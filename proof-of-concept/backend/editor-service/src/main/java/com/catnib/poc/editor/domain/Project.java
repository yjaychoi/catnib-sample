package com.catnib.poc.editor.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.PrePersist;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.UUID;
import org.jspecify.annotations.Nullable;

@Entity
@Table(name = "projects")
public class Project {

    @Id private UUID id = UUID.randomUUID();

    @Column(nullable = false)
    private String name;

    @Column(name = "created_at")
    private @Nullable Instant createdAt;

    @SuppressWarnings("NullAway.Init") // JPA requires no-arg constructor
    protected Project() {}

    public Project(String name) {
        this.name = name;
    }

    public UUID getId() {
        return id;
    }

    public String getName() {
        return name;
    }

    public @Nullable Instant getCreatedAt() {
        return createdAt;
    }

    @PrePersist
    void onCreate() {
        if (createdAt == null) {
            createdAt = Instant.now();
        }
    }
}

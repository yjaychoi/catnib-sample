package com.catnib.poc.editor.web.dto;

import com.catnib.poc.editor.domain.Project;
import java.time.Instant;
import java.util.UUID;

/**
 * Response DTO for project data.
 */
public record ProjectResponse(
        UUID id,
        String name,
        Instant createdAt) {
    /**
     * Creates a response from a domain entity.
     */
    public static ProjectResponse fromEntity(Project entity) {
        return new ProjectResponse(
                entity.getId(),
                entity.getName(),
                entity.getCreatedAt());
    }
}

package com.catnib.poc.editor.web.dto;

import com.catnib.poc.editor.domain.Project;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/** Request DTO for creating a project. */
public record ProjectRequest(
        @NotBlank(message = "Project name is required")
                @Size(max = 255, message = "Project name must not exceed 255 characters")
                String name) {
    /** Converts this request to a domain entity. */
    public Project toEntity() {
        return new Project(name);
    }
}

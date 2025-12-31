package com.catnib.poc.editor.domain.project;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.PrePersist;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.UUID;
import org.jspecify.annotations.Nullable;

/**
 * A translation project that organizes translation work for a set of documents.
 *
 * <p>In the CAT (Computer-Assisted Translation) domain, a Project is the top-level container that
 * groups related translation tasks. Translators work within a project context, which typically
 * represents a client engagement or a logical grouping of documents to be translated.
 *
 * <h2>Domain Model Role</h2>
 *
 * <p>Project is the aggregate root for translation work. Future phases will add relationships to:
 *
 * <ul>
 *   <li>Documents - source files imported for translation
 *   <li>Segments - individual translation units extracted from documents
 *   <li>Translation Memories - TMs assigned to provide leverage for this project
 *   <li>Termbases - glossaries for consistent terminology
 * </ul>
 *
 * <h2>Lifecycle</h2>
 *
 * <p>Projects are created when a user starts new translation work and persist until explicitly
 * deleted. The {@code createdAt} timestamp is set automatically on first persist. The {@code
 * createdByUserId} tracks the user who created the project, obtained from the authentication
 * context.
 *
 * @see ProjectRepository
 * @see ProjectSpecifications
 */
@Entity
@Table(name = "projects")
public class Project {

  @Id private UUID id = UUID.randomUUID();

  @Column(nullable = false)
  private String name;

  @Column(name = "created_by_user_id", nullable = false)
  private UUID createdByUserId;

  @Column(name = "updated_by_user_id", nullable = false)
  private UUID updatedByUserId;

  @Column(name = "created_at")
  private @Nullable Instant createdAt;

  @Column(name = "updated_at")
  private @Nullable Instant updatedAt;

  @org.hibernate.annotations.TenantId
  @Column(name = "tenant_id", nullable = false)
  private UUID tenantId;

  @SuppressWarnings("NullAway.Init") // JPA requires no-arg constructor
  protected Project() {}

  @SuppressWarnings("NullAway.Init") // tenantId is set by Hibernate via @TenantId
  public Project(String name, UUID createdByUserId) {
    this.name = name;
    this.createdByUserId = createdByUserId;
    this.updatedByUserId = createdByUserId;
  }

  public UUID getId() {
    return id;
  }

  public String getName() {
    return name;
  }

  public UUID getCreatedByUserId() {
    return createdByUserId;
  }

  public UUID getUpdatedByUserId() {
    return updatedByUserId;
  }

  public @Nullable Instant getCreatedAt() {
    return createdAt;
  }

  public @Nullable Instant getUpdatedAt() {
    return updatedAt;
  }

  public UUID getTenantId() {
    return tenantId;
  }

  @PrePersist
  void onCreate() {
    Instant now = Instant.now();
    if (createdAt == null) {
      createdAt = now;
    }
    if (updatedAt == null) {
      updatedAt = now;
    }
  }

  @jakarta.persistence.PreUpdate
  void onUpdate() {
    updatedAt = Instant.now();
  }
}


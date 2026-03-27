package com.catnib.poc.editor.domain.document;

import com.catnib.poc.platform.jpa.BaseEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.util.Objects;
import java.util.UUID;

/**
 * A source document owned by an editor project.
 *
 * <p>Documents are the editor-owned resource that future workbench and import/export flows will act
 * on directly. P18 introduces the minimal persistence/authz slice required so realtime and
 * authorization can treat documents as first-class editor resources before public document APIs
 * exist.
 *
 * <h2>Domain Model Role</h2>
 *
 * <p>Each document belongs to exactly one editor project via {@code project_id} and is authorized
 * independently from the project container. Project-level inheritance is intentionally out of scope
 * for this slice.
 *
 * <h2>Lifecycle</h2>
 *
 * <p>Documents are created under an existing project, carry the standard tenant/audit/version
 * fields from {@link BaseEntity}, and persist until explicitly deleted.
 *
 * @see DocumentRepository
 * @see DocumentSpecifications
 */
@Entity
@Table(name = "documents")
public class Document extends BaseEntity {

  @Id private UUID id = UUID.randomUUID();

  @Column(name = "project_id", nullable = false)
  private UUID projectId;

  @Column(nullable = false)
  private String name;

  @SuppressWarnings("NullAway.Init")
  protected Document() {}

  public Document(UUID projectId, String name) {
    this(UUID.randomUUID(), projectId, name);
  }

  public static Document withId(UUID id, UUID projectId, String name) {
    return new Document(id, projectId, name);
  }

  public Document(UUID id, UUID projectId, String name) {
    this.id = Objects.requireNonNull(id, "id must not be null");
    this.projectId = Objects.requireNonNull(projectId, "projectId must not be null");
    this.name = validateName(name);
  }

  public UUID getId() {
    return id;
  }

  public UUID getProjectId() {
    return projectId;
  }

  public String getName() {
    return name;
  }

  public void rename(String name) {
    this.name = validateName(name);
  }

  private static String validateName(String name) {
    Objects.requireNonNull(name, "name must not be null");
    if (name.isBlank()) {
      throw new IllegalArgumentException("name must not be blank");
    }
    return name;
  }
}

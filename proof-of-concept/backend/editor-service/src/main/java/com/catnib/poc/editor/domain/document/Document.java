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

  @Column(name = "source_lang", nullable = false)
  private String sourceLang;

  @Column(name = "format_kind", nullable = false)
  private String formatKind;

  @Column(name = "source_package_id", nullable = false)
  private UUID sourcePackageId;

  @SuppressWarnings("NullAway.Init")
  protected Document() {}

  public Document(
      UUID projectId, String name, String sourceLang, String formatKind, UUID sourcePackageId) {
    this(UUID.randomUUID(), projectId, name, sourceLang, formatKind, sourcePackageId);
  }

  public static Document withId(
      UUID id,
      UUID projectId,
      String name,
      String sourceLang,
      String formatKind,
      UUID sourcePackageId) {
    return new Document(id, projectId, name, sourceLang, formatKind, sourcePackageId);
  }

  public Document(
      UUID id,
      UUID projectId,
      String name,
      String sourceLang,
      String formatKind,
      UUID sourcePackageId) {
    this.id = Objects.requireNonNull(id, "id must not be null");
    this.projectId = Objects.requireNonNull(projectId, "projectId must not be null");
    this.name = validateName(name);
    this.sourceLang = validateRequired(sourceLang, "sourceLang");
    this.formatKind = validateRequired(formatKind, "formatKind");
    this.sourcePackageId =
        Objects.requireNonNull(sourcePackageId, "sourcePackageId must not be null");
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

  public String getSourceLang() {
    return sourceLang;
  }

  public String getFormatKind() {
    return formatKind;
  }

  public UUID getSourcePackageId() {
    return sourcePackageId;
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

  private static String validateRequired(String value, String fieldName) {
    Objects.requireNonNull(value, fieldName + " must not be null");
    if (value.isBlank()) {
      throw new IllegalArgumentException(fieldName + " must not be blank");
    }
    return value;
  }
}

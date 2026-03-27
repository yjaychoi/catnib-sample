package com.catnib.poc.editor.domain.project;

import com.catnib.poc.platform.jpa.BaseEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.util.Objects;
import java.util.UUID;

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
public class Project extends BaseEntity {

  @Id private UUID id = UUID.randomUUID();

  @Column(nullable = false)
  private String name;

  @SuppressWarnings("NullAway.Init") // JPA requires no-arg constructor
  protected Project() {}

  public Project(String name) {
    this(UUID.randomUUID(), name);
  }

  public static Project withId(UUID id, String name) {
    return new Project(id, name);
  }

  public Project(UUID id, String name) {
    this.id = Objects.requireNonNull(id, "id must not be null");
    this.name = validateName(name);
  }

  public UUID getId() {
    return id;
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

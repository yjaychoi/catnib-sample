package com.catnib.poc.fixture.domain;

import com.catnib.poc.platform.jpa.BaseEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.util.Objects;
import java.util.UUID;

/** Minimal test entity for descriptor-driven desktop module boot validation. */
@Entity
@Table(name = "fixture_notes")
public class FixtureNote extends BaseEntity {

  @Id private UUID id = UUID.randomUUID();

  @Column(nullable = false)
  private String name;

  @SuppressWarnings("NullAway.Init")
  protected FixtureNote() {}

  public FixtureNote(UUID id, String name) {
    this.id = Objects.requireNonNull(id, "id must not be null");
    this.name = Objects.requireNonNull(name, "name must not be null");
  }

  public UUID getId() {
    return id;
  }

  public String getName() {
    return name;
  }
}

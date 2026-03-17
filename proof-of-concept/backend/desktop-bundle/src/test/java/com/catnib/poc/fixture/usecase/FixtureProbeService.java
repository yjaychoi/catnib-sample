package com.catnib.poc.fixture.usecase;

import com.catnib.poc.fixture.infrastructure.persistence.sqlite.SqliteFixtureNoteRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Minimal transactional service for the descriptor-driven desktop fixture module. */
@Service
public class FixtureProbeService {

  private final SqliteFixtureNoteRepository repository;

  public FixtureProbeService(SqliteFixtureNoteRepository repository) {
    this.repository = repository;
  }

  @Transactional(readOnly = true)
  public long countNotes() {
    return repository.count();
  }
}

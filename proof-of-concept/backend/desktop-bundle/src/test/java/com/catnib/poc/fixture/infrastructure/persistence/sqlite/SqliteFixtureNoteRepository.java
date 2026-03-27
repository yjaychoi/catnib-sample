package com.catnib.poc.fixture.infrastructure.persistence.sqlite;

import com.catnib.poc.fixture.domain.FixtureNote;
import com.catnib.poc.platform.DesktopCondition;
import jakarta.persistence.EntityManager;
import java.util.UUID;
import javax.sql.DataSource;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.context.annotation.Conditional;
import org.springframework.data.jpa.repository.support.SimpleJpaRepository;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

/** SQLite repository used by the descriptor-driven desktop fixture module. */
@Repository
@Conditional(DesktopCondition.class)
public class SqliteFixtureNoteRepository extends SimpleJpaRepository<FixtureNote, UUID> {

  @SuppressWarnings("unused")
  private final JdbcTemplate jdbc;

  public SqliteFixtureNoteRepository(
      @Qualifier("fixtureEntityManager") EntityManager entityManager,
      @Qualifier("fixtureDataSource") DataSource dataSource) {
    super(FixtureNote.class, entityManager);
    this.jdbc = new JdbcTemplate(dataSource);
  }
}

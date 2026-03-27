package com.catnib.poc.editor.infrastructure.persistence.postgresql;

import com.catnib.poc.editor.domain.document.Document;
import com.catnib.poc.editor.domain.document.DocumentRepository;
import com.catnib.poc.platform.SaasCondition;
import jakarta.persistence.EntityManager;
import java.util.UUID;
import javax.sql.DataSource;
import org.springframework.context.annotation.Conditional;
import org.springframework.data.jpa.repository.support.SimpleJpaRepository;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

/** PostgreSQL-specific implementation of {@link DocumentRepository}. */
@Repository
@Conditional(SaasCondition.class)
public class PostgresDocumentRepository extends SimpleJpaRepository<Document, UUID>
    implements DocumentRepository {

  @SuppressWarnings("unused")
  private final JdbcTemplate jdbc;

  public PostgresDocumentRepository(EntityManager em, DataSource dataSource) {
    super(Document.class, em);
    this.jdbc = new JdbcTemplate(dataSource);
  }
}

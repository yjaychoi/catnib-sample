package com.catnib.poc.editor.infrastructure.persistence.sqlite;

import com.catnib.poc.editor.domain.document.Document;
import com.catnib.poc.editor.domain.document.DocumentRepository;
import com.catnib.poc.platform.DesktopCondition;
import jakarta.persistence.EntityManager;
import java.util.UUID;
import javax.sql.DataSource;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.context.annotation.Conditional;
import org.springframework.data.jpa.repository.support.SimpleJpaRepository;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

/** SQLite-specific implementation of {@link DocumentRepository}. */
@Repository
@Conditional(DesktopCondition.class)
@Transactional("editorTransactionManager")
public class SqliteDocumentRepository extends SimpleJpaRepository<Document, UUID>
    implements DocumentRepository {

  @SuppressWarnings("unused")
  private final JdbcTemplate jdbc;

  public SqliteDocumentRepository(
      @Qualifier("editorEntityManager") EntityManager em,
      @Qualifier("editorDataSource") DataSource dataSource) {
    super(Document.class, em);
    this.jdbc = new JdbcTemplate(dataSource);
  }
}

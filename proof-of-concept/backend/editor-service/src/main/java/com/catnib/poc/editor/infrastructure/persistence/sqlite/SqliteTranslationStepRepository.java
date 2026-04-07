package com.catnib.poc.editor.infrastructure.persistence.sqlite;

import com.catnib.poc.editor.domain.translationstep.TranslationStepRepository;
import com.catnib.poc.editor.infrastructure.persistence.common.TranslationStepJdbcRepositorySupport;
import com.catnib.poc.platform.DesktopCondition;
import com.catnib.poc.platform.jpa.SecurityTenantResolver;
import jakarta.persistence.EntityManager;
import java.nio.ByteBuffer;
import java.util.Map;
import java.util.UUID;
import javax.sql.DataSource;
import org.jspecify.annotations.Nullable;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.context.annotation.Conditional;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.ObjectMapper;

/** SQLite-specific implementation of {@link TranslationStepRepository}. */
@Repository
@Conditional(DesktopCondition.class)
@Transactional("editorTransactionManager")
public class SqliteTranslationStepRepository extends TranslationStepJdbcRepositorySupport {

  private final SecurityTenantResolver tenantResolver;

  public SqliteTranslationStepRepository(
      @Qualifier("editorEntityManager") EntityManager entityManager,
      @Qualifier("editorDataSource") DataSource dataSource,
      ObjectMapper objectMapper,
      SecurityTenantResolver tenantResolver) {
    super(entityManager, dataSource, objectMapper);
    this.tenantResolver = tenantResolver;
  }

  @Override
  protected Object uuidParam(UUID value) {
    ByteBuffer buffer = ByteBuffer.allocate(16);
    buffer.putLong(value.getMostSignificantBits());
    buffer.putLong(value.getLeastSignificantBits());
    return buffer.array();
  }

  @Override
  protected UUID requireUuid(Map<String, @Nullable Object> row, String column) {
    Object value = row.get(column);
    if (value instanceof byte[] bytes) {
      ByteBuffer buffer = ByteBuffer.wrap(bytes);
      return new UUID(buffer.getLong(), buffer.getLong());
    }
    throw new IllegalStateException(column + " must not be null");
  }

  @Override
  protected @Nullable UUID nullableUuid(Map<String, @Nullable Object> row, String column) {
    Object value = row.get(column);
    if (value instanceof byte[] bytes) {
      ByteBuffer buffer = ByteBuffer.wrap(bytes);
      return new UUID(buffer.getLong(), buffer.getLong());
    }
    return null;
  }

  @Override
  protected Object currentTenantParam() {
    return uuidParam(tenantResolver.getCurrentTenant());
  }
}

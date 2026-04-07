package com.catnib.poc.editor.infrastructure.persistence.postgresql;

import com.catnib.poc.editor.domain.translationstep.TranslationStepRepository;
import com.catnib.poc.editor.infrastructure.persistence.common.TranslationStepJdbcRepositorySupport;
import com.catnib.poc.platform.SaasCondition;
import jakarta.persistence.EntityManager;
import java.util.Map;
import java.util.UUID;
import javax.sql.DataSource;
import org.jspecify.annotations.Nullable;
import org.springframework.context.annotation.Conditional;
import org.springframework.stereotype.Repository;
import tools.jackson.databind.ObjectMapper;

/** PostgreSQL-specific implementation of {@link TranslationStepRepository}. */
@Repository
@Conditional(SaasCondition.class)
public class PostgresTranslationStepRepository extends TranslationStepJdbcRepositorySupport {

  public PostgresTranslationStepRepository(
      EntityManager entityManager, DataSource dataSource, ObjectMapper objectMapper) {
    super(entityManager, dataSource, objectMapper);
  }

  @Override
  protected Object uuidParam(UUID value) {
    return value;
  }

  @Override
  protected UUID requireUuid(Map<String, @Nullable Object> row, String column) {
    Object value = row.get(column);
    if (value instanceof UUID uuid) {
      return uuid;
    }
    throw new IllegalStateException(column + " must not be null");
  }

  @Override
  protected @Nullable UUID nullableUuid(Map<String, @Nullable Object> row, String column) {
    Object value = row.get(column);
    return value instanceof UUID uuid ? uuid : null;
  }

  @Override
  protected String tenantFilterSql(String alias) {
    return "";
  }

  @Override
  protected Object[] branchStateParams(UUID branchId) {
    return new Object[] {uuidParam(branchId)};
  }

  @Override
  protected Object[] segmentationParams(UUID segmentationId) {
    return new Object[] {uuidParam(segmentationId)};
  }

  @Override
  protected Object[] stepParams(UUID documentId, UUID stepId) {
    return new Object[] {uuidParam(documentId), uuidParam(stepId)};
  }

  @Override
  protected Object[] documentOnlyParams(UUID documentId) {
    return new Object[] {uuidParam(documentId)};
  }

  @Override
  protected Object[] stepIdOnlyParams(UUID stepId) {
    return new Object[] {uuidParam(stepId)};
  }

  @Override
  protected Object currentTenantParam() {
    return true;
  }
}

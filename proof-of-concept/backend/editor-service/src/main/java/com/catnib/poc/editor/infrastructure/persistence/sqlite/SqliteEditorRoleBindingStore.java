package com.catnib.poc.editor.infrastructure.persistence.sqlite;

import com.catnib.poc.editor.usecase.authz.EditorRoleBindingStore;
import com.catnib.poc.platform.DesktopCondition;
import com.catnib.poc.platform.authz.ResourceRole;
import com.catnib.poc.platform.authz.ResourceType;
import com.catnib.poc.platform.authz.RoleBinding;
import com.catnib.poc.platform.authz.RoleBindingMutation;
import com.catnib.poc.platform.authz.RoleBindingQuery;
import java.util.Optional;
import java.util.UUID;
import javax.sql.DataSource;
import org.jspecify.annotations.Nullable;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.context.annotation.Conditional;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

/** SQLite adapter for editor generic `resource_role_bindings` persistence. */
@Repository
@Conditional(DesktopCondition.class)
@Transactional("editorTransactionManager")
public class SqliteEditorRoleBindingStore implements EditorRoleBindingStore {

  private final JdbcTemplate jdbc;

  public SqliteEditorRoleBindingStore(@Qualifier("editorDataSource") DataSource dataSource) {
    this.jdbc = new JdbcTemplate(dataSource);
  }

  @Override
  public Optional<RoleBinding> find(RoleBindingQuery query) {
    String sql =
        """
        SELECT tenant_id, resource_type, resource_id, user_id, role
        FROM resource_role_bindings
        WHERE tenant_id = ?
          AND resource_type = ?
          AND resource_id = ?
          AND user_id = ?
        """;
    return jdbc
        .query(
            sql,
            (rs, rowNum) ->
                new RoleBinding(
                    uuid(rs.getObject("tenant_id")),
                    ResourceType.fromWireValue(rs.getString("resource_type")),
                    uuid(rs.getObject("resource_id")),
                    uuid(rs.getObject("user_id")),
                    ResourceRole.valueOf(rs.getString("role"))),
            query.tenantId(),
            query.resourceType().wireValue(),
            query.resourceId(),
            query.userId())
        .stream()
        .findFirst();
  }

  @Override
  public void upsert(RoleBindingMutation mutation) {
    jdbc.update(
        """
        INSERT INTO resource_role_bindings (tenant_id, resource_type, resource_id, user_id, role)
        VALUES (?, ?, ?, ?, ?)
        ON CONFLICT (tenant_id, resource_type, resource_id, user_id)
        DO UPDATE SET role = excluded.role
        """,
        mutation.tenantId(),
        mutation.resourceType().wireValue(),
        mutation.resourceId(),
        mutation.userId(),
        mutation.role().name());
  }

  @Override
  public void delete(RoleBindingQuery query) {
    jdbc.update(
        """
        DELETE FROM resource_role_bindings
        WHERE tenant_id = ?
          AND resource_type = ?
          AND resource_id = ?
          AND user_id = ?
        """,
        query.tenantId(),
        query.resourceType().wireValue(),
        query.resourceId(),
        query.userId());
  }

  @Override
  public void deleteByResource(UUID tenantId, ResourceType resourceType, UUID resourceId) {
    jdbc.update(
        """
        DELETE FROM resource_role_bindings
        WHERE tenant_id = ?
          AND resource_type = ?
          AND resource_id = ?
        """,
        tenantId,
        resourceType.wireValue(),
        resourceId);
  }

  private static UUID uuid(@Nullable Object value) {
    if (value instanceof UUID uuid) {
      return uuid;
    }
    if (value instanceof byte[] bytes) {
      if (bytes.length != 16) {
        throw new IllegalStateException("Expected 16-byte UUID blob but got " + bytes.length);
      }
      long msb = 0L;
      long lsb = 0L;
      for (int i = 0; i < 8; i++) {
        msb = (msb << 8) | (bytes[i] & 0xFFL);
      }
      for (int i = 8; i < 16; i++) {
        lsb = (lsb << 8) | (bytes[i] & 0xFFL);
      }
      return new UUID(msb, lsb);
    }
    if (value instanceof String str) {
      return UUID.fromString(str);
    }
    throw new IllegalStateException(
        "Expected UUID-compatible value from JDBC row but got: "
            + (value == null ? "null" : value.getClass().getName()));
  }
}

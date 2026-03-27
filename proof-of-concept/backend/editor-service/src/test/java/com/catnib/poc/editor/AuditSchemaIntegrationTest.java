package com.catnib.poc.editor;

import static org.assertj.core.api.Assertions.assertThat;

import com.catnib.poc.platform.test.BaseSpringBootNoKafkaTest;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.test.annotation.DirtiesContext;

@BaseSpringBootNoKafkaTest
@DisplayName("Audit Schema - PostgreSQL Editor")
@DirtiesContext(classMode = DirtiesContext.ClassMode.BEFORE_CLASS)
class AuditSchemaIntegrationTest extends AbstractEditorPostgresTest {

  @Test
  void freshBootstrapUsesCanonicalAuditTimestampContractForProjectsAndDocuments()
      throws SQLException {
    assertAuditTimestampColumn("projects", "created_at");
    assertAuditTimestampColumn("projects", "updated_at");
    assertAuditTimestampColumn("documents", "created_at");
    assertAuditTimestampColumn("documents", "updated_at");
  }

  private void assertAuditTimestampColumn(String tableName, String columnName) throws SQLException {
    try (Connection connection =
            DriverManager.getConnection(
                postgres.getJdbcUrl(), postgres.getUsername(), postgres.getPassword());
        PreparedStatement statement =
            connection.prepareStatement(
                """
                SELECT data_type, is_nullable, column_default
                FROM information_schema.columns
                WHERE table_schema = 'catnib_editor'
                  AND table_name = ?
                  AND column_name = ?
                """)) {
      statement.setString(1, tableName);
      statement.setString(2, columnName);

      try (ResultSet resultSet = statement.executeQuery()) {
        assertThat(resultSet.next()).isTrue();
        assertThat(resultSet.getString("data_type")).isEqualTo("timestamp with time zone");
        assertThat(resultSet.getString("is_nullable")).isEqualTo("NO");
        assertThat(resultSet.getString("column_default")).contains("CURRENT_TIMESTAMP");
      }
    }
  }
}

package com.catnib.poc.tm;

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
@DisplayName("Audit Schema - PostgreSQL TM")
@DirtiesContext(classMode = DirtiesContext.ClassMode.BEFORE_CLASS)
class AuditSchemaIntegrationTest extends AbstractTmPostgresTest {

  @Test
  void freshBootstrapUsesCanonicalAuditTimestampContractForTmTables() throws SQLException {
    assertAuditTimestampColumn("translation_memories", "created_at");
    assertAuditTimestampColumn("translation_memories", "updated_at");
    assertAuditTimestampColumn("translation_units", "created_at");
    assertAuditTimestampColumn("translation_units", "updated_at");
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
                WHERE table_schema = 'catnib_tm'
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

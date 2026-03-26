package com.catnib.poc.desktop.integration;

import static org.assertj.core.api.Assertions.assertThat;

import com.catnib.poc.desktop.test.BaseDesktopIntegrationTest;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import javax.sql.DataSource;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

@BaseDesktopIntegrationTest
@DisplayName("Audit Schema - SQLite Desktop")
@DirtiesContext(classMode = DirtiesContext.ClassMode.BEFORE_CLASS)
class SqliteAuditSchemaIntegrationTest {

  @TempDir
  @SuppressWarnings("NullAway.Init")
  static Path tempDir;

  @DynamicPropertySource
  static void configureProperties(DynamicPropertyRegistry registry) {
    registry.add("catnib.desktop.data-dir", () -> tempDir.toString());
  }

  @Autowired
  @Qualifier("editorDataSource")
  DataSource editorDataSource;

  @Autowired
  @Qualifier("tmDataSource")
  DataSource tmDataSource;

  @Test
  void freshBootstrapUsesCanonicalAuditTimestampContractForDesktopTables() throws SQLException {
    assertAuditTimestampColumn(editorDataSource, "projects", "created_at");
    assertAuditTimestampColumn(editorDataSource, "projects", "updated_at");
    assertAuditTimestampColumn(editorDataSource, "documents", "created_at");
    assertAuditTimestampColumn(editorDataSource, "documents", "updated_at");
    assertAuditTimestampColumn(tmDataSource, "translation_memories", "created_at");
    assertAuditTimestampColumn(tmDataSource, "translation_memories", "updated_at");
    assertAuditTimestampColumn(tmDataSource, "translation_units", "created_at");
    assertAuditTimestampColumn(tmDataSource, "translation_units", "updated_at");
  }

  private void assertAuditTimestampColumn(
      DataSource dataSource, String tableName, String columnName) throws SQLException {
    try (Connection connection = dataSource.getConnection();
        Statement statement = connection.createStatement();
        ResultSet resultSet = statement.executeQuery("PRAGMA table_info(" + tableName + ")")) {
      boolean found = false;
      while (resultSet.next()) {
        if (!columnName.equals(resultSet.getString("name"))) {
          continue;
        }
        found = true;
        assertThat(resultSet.getString("type")).isEqualTo("TIMESTAMP");
        assertThat(resultSet.getInt("notnull")).isEqualTo(1);
        assertThat(resultSet.getString("dflt_value")).isEqualTo("CURRENT_TIMESTAMP");
      }
      assertThat(found).isTrue();
    }
  }
}

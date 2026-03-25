package com.catnib.poc.tm.infrastructure.persistence.regex;

import static org.assertj.core.api.Assertions.assertThat;

import java.sql.SQLException;
import org.junit.jupiter.api.Test;
import org.springframework.dao.InvalidDataAccessResourceUsageException;

class SqliteRegexErrorTranslatorTest {

  @Test
  void translatesSqleanRegexCompilerFailuresOnRegexPaths() throws Exception {
    InvalidDataAccessResourceUsageException exception =
        new InvalidDataAccessResourceUsageException(
            "boom",
            new SQLException(
                "[SQLITE_ERROR] SQL error or missing database (missing terminating ] for character class (offset 5))",
                null,
                1));

    assertThat(SqliteRegexErrorTranslator.translate(exception, true))
        .isEqualTo("missing terminating ] for character class (offset 5)");
  }

  @Test
  void ignoresGenericSqliteErrorsEvenOnRegexPaths() throws Exception {
    InvalidDataAccessResourceUsageException exception =
        new InvalidDataAccessResourceUsageException(
            "boom",
            new SQLException(
                "[SQLITE_ERROR] SQL error or missing database (near \"select\": syntax error)",
                null,
                1));

    assertThat(SqliteRegexErrorTranslator.translate(exception, true)).isNull();
  }

  @Test
  void ignoresRegexLookingFailuresOnNonRegexPaths() throws Exception {
    InvalidDataAccessResourceUsageException exception =
        new InvalidDataAccessResourceUsageException(
            "boom",
            new SQLException(
                "[SQLITE_ERROR] SQL error or missing database (missing terminating ] for character class (offset 5))",
                null,
                1));

    assertThat(SqliteRegexErrorTranslator.translate(exception, false)).isNull();
  }
}

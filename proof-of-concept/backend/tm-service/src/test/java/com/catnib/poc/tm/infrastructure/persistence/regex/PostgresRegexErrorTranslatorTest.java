package com.catnib.poc.tm.infrastructure.persistence.regex;

import static org.assertj.core.api.Assertions.assertThat;

import java.sql.SQLException;
import org.junit.jupiter.api.Test;
import org.springframework.dao.InvalidDataAccessResourceUsageException;

class PostgresRegexErrorTranslatorTest {

  @Test
  void translatesInvalidRegularExpressionSqlState() throws Exception {
    InvalidDataAccessResourceUsageException exception =
        new InvalidDataAccessResourceUsageException(
            "boom",
            new SQLException("invalid regular expression: braces {} not balanced", "2201B"));

    assertThat(PostgresRegexErrorTranslator.translate(exception))
        .isEqualTo("braces {} not balanced");
  }

  @Test
  void ignoresNonRegexSqlStates() throws Exception {
    InvalidDataAccessResourceUsageException exception =
        new InvalidDataAccessResourceUsageException(
            "boom", new SQLException("relation does not exist", "42P01"));

    assertThat(PostgresRegexErrorTranslator.translate(exception)).isNull();
  }
}

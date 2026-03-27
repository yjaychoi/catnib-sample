package com.catnib.poc.platform.validation;

import static org.assertj.core.api.Assertions.assertThat;

import jakarta.validation.ConstraintViolation;
import jakarta.validation.Validation;
import jakarta.validation.Validator;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/**
 * Unit tests for {@link MaxCollectionSizeValidator}.
 *
 * <p>Verifies that the validator correctly enforces maximum collection size limits.
 */
class MaxCollectionSizeValidatorTest {

  private Validator validator;

  @BeforeEach
  void setUp() {
    validator = Validation.buildDefaultValidatorFactory().getValidator();
  }

  @Test
  void validate_collectionAtMaxSize_passesValidation() {
    // Given - collection exactly at max size (10)
    TestCommand command = new TestCommand(createList(10));

    // When
    Set<ConstraintViolation<TestCommand>> violations = validator.validate(command);

    // Then
    assertThat(violations).isEmpty();
  }

  @Test
  void validate_collectionBelowMaxSize_passesValidation() {
    // Given - collection below max size
    TestCommand command = new TestCommand(createList(5));

    // When
    Set<ConstraintViolation<TestCommand>> violations = validator.validate(command);

    // Then
    assertThat(violations).isEmpty();
  }

  @Test
  void validate_collectionExceedsMaxSize_failsValidation() {
    // Given - collection exceeds max size
    TestCommand command = new TestCommand(createList(11));

    // When
    Set<ConstraintViolation<TestCommand>> violations = validator.validate(command);

    // Then
    assertThat(violations).hasSize(1);
    ConstraintViolation<TestCommand> violation = violations.iterator().next();
    assertThat(violation.getMessage()).contains("Collection size exceeds maximum allowed (10)");
  }

  @Test
  void validate_emptyCollection_passesValidation() {
    // Given - empty collection (use @NotEmpty if you want to reject this)
    TestCommand command = new TestCommand(createList(0));

    // When
    Set<ConstraintViolation<TestCommand>> violations = validator.validate(command);

    // Then
    assertThat(violations).isEmpty();
  }

  @Test
  void validate_nullCollection_passesValidation() {
    // Given - null collection (use @NotNull if you want to reject this)
    TestCommand command = new TestCommand(null);

    // When
    Set<ConstraintViolation<TestCommand>> violations = validator.validate(command);

    // Then
    assertThat(violations).isEmpty();
  }

  @Test
  void validate_boundaryValue199_passesValidation() {
    // Given - collection at 199 items (production limit is 200)
    ProductionCommand command = new ProductionCommand(createList(199));

    // When
    Set<ConstraintViolation<ProductionCommand>> violations = validator.validate(command);

    // Then
    assertThat(violations).isEmpty();
  }

  @Test
  void validate_boundaryValue200_passesValidation() {
    // Given - collection at 200 items (production limit)
    ProductionCommand command = new ProductionCommand(createList(200));

    // When
    Set<ConstraintViolation<ProductionCommand>> violations = validator.validate(command);

    // Then
    assertThat(violations).isEmpty();
  }

  @Test
  void validate_boundaryValue201_failsValidation() {
    // Given - collection at 201 items (exceeds production limit)
    ProductionCommand command = new ProductionCommand(createList(201));

    // When
    Set<ConstraintViolation<ProductionCommand>> violations = validator.validate(command);

    // Then
    assertThat(violations).hasSize(1);
    ConstraintViolation<ProductionCommand> violation = violations.iterator().next();
    assertThat(violation.getMessage()).contains("Collection size exceeds maximum allowed (200)");
  }

  // Helper methods

  private List<String> createList(int size) {
    List<String> list = new ArrayList<>(size);
    for (int i = 0; i < size; i++) {
      list.add("item-" + i);
    }
    return list;
  }

  // Test DTOs

  private record TestCommand(@MaxCollectionSize(10) @Nullable List<String> items) {}

  private record ProductionCommand(@MaxCollectionSize(200) List<String> items) {}
}

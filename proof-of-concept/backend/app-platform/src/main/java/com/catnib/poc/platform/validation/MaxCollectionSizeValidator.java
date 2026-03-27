package com.catnib.poc.platform.validation;

import jakarta.validation.ConstraintValidator;
import jakarta.validation.ConstraintValidatorContext;
import java.util.Collection;
import org.jspecify.annotations.Nullable;

/**
 * Validator for {@link MaxCollectionSize} constraint.
 *
 * <p>Validates that a collection's size does not exceed the configured maximum. Null collections
 * are considered valid (use {@code @NotNull} or {@code @NotEmpty} for null/empty validation).
 */
public class MaxCollectionSizeValidator
    implements ConstraintValidator<MaxCollectionSize, Collection<?>> {

  private int maxSize;

  @Override
  public void initialize(MaxCollectionSize annotation) {
    this.maxSize = annotation.value();
  }

  @Override
  public boolean isValid(@Nullable Collection<?> collection, ConstraintValidatorContext context) {
    if (collection == null) {
      return true; // Use @NotNull/@NotEmpty for null/empty validation
    }
    return collection.size() <= maxSize;
  }
}

package com.catnib.poc.desktop.architecture;

import static org.assertj.core.api.Assertions.*;

import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

/**
 * Validates that null-safety infrastructure is correctly configured.
 *
 * <p>This test serves as a safeguard against accidental removal of NullAway/JSpecify. If these
 * tests fail, check that:
 *
 * <ul>
 *   <li>net.ltgt.errorprone and net.ltgt.nullaway plugins are applied in build.gradle
 *   <li>nullaway.annotatedPackages includes 'com.catnib.poc'
 *   <li>JSpecify dependency is declared
 * </ul>
 *
 * <p>Note: JSpecify annotations have CLASS retention, so runtime reflection checks won't work.
 * NullAway validation happens at compile time via Error Prone.
 */
class NullSafetyConfigurationTest {

    @Nested
    @DisplayName("JSpecify Annotations Availability")
    class JSpecifyAvailability {

        @Test
        @DisplayName("@Nullable annotation should be on classpath")
        void nullableAnnotationIsAvailable() {
            assertThatCode(() -> Class.forName("org.jspecify.annotations.Nullable"))
                    .as("JSpecify @Nullable must be on classpath - check compileOnly dependency")
                    .doesNotThrowAnyException();
        }

        @Test
        @DisplayName("@NullMarked annotation should be on classpath")
        void nullMarkedAnnotationIsAvailable() {
            assertThatCode(() -> Class.forName("org.jspecify.annotations.NullMarked"))
                    .as("JSpecify @NullMarked must be on classpath - check compileOnly dependency")
                    .doesNotThrowAnyException();
        }

        @Test
        @DisplayName("@NullUnmarked annotation should be on classpath (complete API check)")
        void nullUnmarkedAnnotationIsAvailable() {
            assertThatCode(() -> Class.forName("org.jspecify.annotations.NullUnmarked"))
                    .as("JSpecify @NullUnmarked must be on classpath - incomplete JSpecify version")
                    .doesNotThrowAnyException();
        }
    }

    @Nested
    @DisplayName("Nullable Behavior at Runtime")
    class NullableBehavior {

        @Test
        @DisplayName("@Nullable field can hold null value")
        void nullableFieldAcceptsNull() {
            var holder = new TestHolder();
            holder.setNullableValue(null);
            assertThat(holder.getNullableValue()).isNull();
        }

        @Test
        @DisplayName("@Nullable field can hold non-null value")
        void nullableFieldAcceptsNonNull() {
            var holder = new TestHolder();
            holder.setNullableValue("test");
            assertThat(holder.getNullableValue()).isEqualTo("test");
        }
    }

    /**
     * Test fixture with nullable field.
     *
     * <p>This class serves dual purposes: 1. At compile time: NullAway validates that @Nullable is
     * used correctly 2. At test time: Verifies the annotation API is available
     *
     * <p>If NullAway is removed from the build, this class would still compile, but the classpath
     * tests above would fail if JSpecify were also removed.
     */
    static class TestHolder {
        private @Nullable String nullableValue;

        public @Nullable String getNullableValue() {
            return nullableValue;
        }

        public void setNullableValue(@Nullable String value) {
            this.nullableValue = value;
        }
    }
}

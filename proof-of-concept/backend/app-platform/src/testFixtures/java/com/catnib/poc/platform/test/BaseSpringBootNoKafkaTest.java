package com.catnib.poc.platform.test;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.core.annotation.AliasFor;
import org.springframework.test.context.TestPropertySource;

/**
 * Explicit SaaS integration-test harness for cases that intentionally bypass Kafka.
 *
 * <p>This annotation keeps the default SaaS integration setup from {@link BaseSpringBootTest} but
 * makes the no-Kafka deviation visible at the test class. It owns the {@code
 * catnib.kafka.enabled=false} property and imports a scoped no-op {@code EventBus}.
 */
@Target(ElementType.TYPE)
@Retention(RetentionPolicy.RUNTIME)
@BaseSpringBootTest
@TestPropertySource(properties = "catnib.kafka.enabled=false")
@Import(NoOpEventBusTestConfiguration.class)
public @interface BaseSpringBootNoKafkaTest {

  /** Alias for {@link BaseSpringBootTest#webEnvironment()}. */
  @AliasFor(annotation = BaseSpringBootTest.class, attribute = "webEnvironment")
  SpringBootTest.WebEnvironment webEnvironment() default SpringBootTest.WebEnvironment.MOCK;

  /** Alias for {@link BaseSpringBootTest#properties()}. */
  @AliasFor(annotation = BaseSpringBootTest.class, attribute = "properties")
  String[] properties() default {};

  /** Alias for {@link BaseSpringBootTest#classes()}. */
  @AliasFor(annotation = BaseSpringBootTest.class, attribute = "classes")
  Class<?>[] classes() default {};
}

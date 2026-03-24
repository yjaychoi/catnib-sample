package com.catnib.poc.common.config;

import static org.assertj.core.api.Assertions.assertThat;

import com.catnib.poc.common.web.ErrorResponse;
import java.lang.reflect.Method;
import java.util.Arrays;
import org.junit.jupiter.api.Test;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.autoconfigure.AutoConfigureBefore;
import org.springframework.boot.jackson.autoconfigure.JacksonAutoConfiguration;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.json.JsonMapper;

class CommonInfrastructureJackson3BootstrapTest {

  private final ApplicationContextRunner contextRunner =
      new ApplicationContextRunner()
          .withConfiguration(AutoConfigurations.of(JacksonAutoConfiguration.class));

  @Test
  void commonInfrastructureNoLongerDeclaresManualObjectMapperBridge() {
    boolean declaresObjectMapperBean =
        Arrays.stream(CommonInfrastructureAutoConfiguration.class.getDeclaredMethods())
            .map(Method::getReturnType)
            .anyMatch(ObjectMapper.class::equals);

    assertThat(declaresObjectMapperBean).isFalse();
    assertThat(
            CommonInfrastructureAutoConfiguration.class.getDeclaredAnnotation(
                AutoConfigureBefore.class))
        .isNull();
  }

  @Test
  void bootProvidesJsonMapperAsSharedObjectMapperBean() {
    contextRunner.run(
        context -> {
          assertThat(context).hasSingleBean(ObjectMapper.class);
          assertThat(context.getBean(ObjectMapper.class)).isInstanceOf(JsonMapper.class);
        });
  }

  @Test
  void bootMapperKeepsIso8601InstantSerialization() {
    contextRunner.run(
        context -> {
          String json =
              context
                  .getBean(ObjectMapper.class)
                  .writeValueAsString(ErrorResponse.NOT_FOUND_EXAMPLE);

          assertThat(json).contains("\"timestamp\":\"2024-01-15T10:30:00Z\"");
        });
  }
}

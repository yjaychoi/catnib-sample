package com.catnib.poc.common.web;

import static org.assertj.core.api.Assertions.assertThat;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.config.BeanPostProcessor;
import org.springframework.core.ParameterNameDiscoverer;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.servlet.mvc.method.annotation.RequestMappingHandlerAdapter;

class WebMvcConfigTest {

  static class TestController {
    void list(@RequestParam int page, @RequestParam int size) {}
  }

  @Test
  void lvtParameterNamesAreDiscovered() throws Exception {
    RequestMappingHandlerAdapter adapter = new RequestMappingHandlerAdapter();
    BeanPostProcessor bpp =
        WebMvcConfig.requestMappingHandlerAdapterParameterNameDiscovererPostProcessor();
    bpp.postProcessAfterInitialization(adapter, "requestMappingHandlerAdapter");

    Field field = RequestMappingHandlerAdapter.class.getDeclaredField("parameterNameDiscoverer");
    field.setAccessible(true);
    ParameterNameDiscoverer discoverer = (ParameterNameDiscoverer) field.get(adapter);

    Method method = TestController.class.getDeclaredMethod("list", int.class, int.class);
    @org.jspecify.annotations.Nullable
    String @org.jspecify.annotations.Nullable [] names = discoverer.getParameterNames(method);
    String[] resolved =
        java.util.Arrays.stream(java.util.Objects.requireNonNull(names, "parameter names"))
            .map(java.util.Objects::requireNonNull)
            .toArray(String[]::new);

    assertThat(resolved).containsExactly("page", "size");
  }
}

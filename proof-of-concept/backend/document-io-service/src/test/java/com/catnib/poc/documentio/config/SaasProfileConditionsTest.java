package com.catnib.poc.documentio.config;

import static org.assertj.core.api.Assertions.assertThat;

import com.catnib.poc.documentio.DocumentIoServiceApplication;
import com.catnib.poc.documentio.usecase.exports.GenerateExportArtifact;
import com.catnib.poc.documentio.usecase.exports.GetExportArtifact;
import com.catnib.poc.documentio.usecase.imports.DeleteSourcePackage;
import com.catnib.poc.documentio.usecase.imports.GetSourcePackageTopology;
import com.catnib.poc.documentio.usecase.imports.ImportSourcePackage;
import com.catnib.poc.platform.event.EventBus;
import com.catnib.poc.platform.event.KafkaEventBus;
import com.catnib.poc.platform.test.BaseSpringBootTest;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest.WebEnvironment;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

/**
 * Verifies that document-io-service keeps the real SaaS {@link KafkaEventBus} wiring by default.
 */
@BaseSpringBootTest(
    classes = DocumentIoServiceApplication.class,
    webEnvironment = WebEnvironment.NONE,
    properties = {
      "catnib.grpc.server-port=0",
      "catnib.datasource.enabled=false",
      "catnib.jpa.enabled=false",
      "catnib.storage.enabled=false",
      "spring.main.lazy-initialization=true"
    })
@DirtiesContext(classMode = DirtiesContext.ClassMode.BEFORE_CLASS)
class SaasProfileConditionsTest {

  @MockitoBean
  @SuppressWarnings("UnusedVariable")
  private ImportSourcePackage importSourcePackage;

  @MockitoBean
  @SuppressWarnings("UnusedVariable")
  private GetSourcePackageTopology getSourcePackageTopology;

  @MockitoBean
  @SuppressWarnings("UnusedVariable")
  private DeleteSourcePackage deleteSourcePackage;

  @MockitoBean
  @SuppressWarnings("UnusedVariable")
  private GenerateExportArtifact generateExportArtifact;

  @MockitoBean
  @SuppressWarnings("UnusedVariable")
  private GetExportArtifact getExportArtifact;

  @Autowired private EventBus eventBus;

  @Test
  void saasProfileUsesKafkaEventBus() {
    assertThat(eventBus).isInstanceOf(KafkaEventBus.class);
  }
}

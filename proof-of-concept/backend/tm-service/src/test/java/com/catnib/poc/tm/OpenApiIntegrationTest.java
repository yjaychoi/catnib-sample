package com.catnib.poc.tm;

import com.catnib.poc.common.test.BaseSpringBootTest;
import com.catnib.poc.common.test.OpenApiProbeTestConfiguration;
import com.catnib.poc.common.test.OpenApiPublicContractAssertions;
import com.catnib.poc.common.test.OpenApiRequestContextProbe;
import com.catnib.poc.tm.usecase.authz.CheckResourceAccess;
import com.catnib.poc.tm.usecase.tm.CreateTranslationMemory;
import com.catnib.poc.tm.usecase.tm.GetTranslationMemory;
import com.catnib.poc.tm.usecase.tm.ListTranslationMemories;
import com.catnib.poc.tm.usecase.tu.CreateTranslationUnits;
import com.catnib.poc.tm.usecase.tu.DeleteTranslationUnits;
import com.catnib.poc.tm.usecase.tu.ListTranslationUnits;
import com.catnib.poc.tm.usecase.tu.SearchMatchingTranslationUnitIndices;
import com.catnib.poc.tm.usecase.tu.UpdateTranslationUnits;
import java.time.Duration;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest.WebEnvironment;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.ApplicationContext;
import org.springframework.context.annotation.Import;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.reactive.server.WebTestClient;

@BaseSpringBootTest(
    classes = TmServiceApplication.class,
    webEnvironment = WebEnvironment.RANDOM_PORT,
    properties = {
      "catnib.grpc.server-port=0",
      "catnib.jpa.enabled=false",
      "catnib.storage.enabled=false",
      "catnib.seed.enabled=false",
      "spring.main.lazy-initialization=true",
      "spring.autoconfigure.exclude="
          + "org.springframework.boot.jdbc.autoconfigure.DataSourceAutoConfiguration,"
          + "org.springframework.boot.orm.jpa.autoconfigure.HibernateJpaAutoConfiguration,"
          + "org.springframework.boot.data.jpa.autoconfigure.JpaRepositoriesAutoConfiguration,"
          + "org.springframework.boot.flyway.autoconfigure.FlywayAutoConfiguration"
    })
@Import(OpenApiProbeTestConfiguration.class)
@DirtiesContext(classMode = DirtiesContext.ClassMode.BEFORE_CLASS)
class OpenApiIntegrationTest {

  @MockitoBean
  @SuppressWarnings("UnusedVariable")
  private CreateTranslationMemory createTranslationMemory;

  @MockitoBean
  @SuppressWarnings("UnusedVariable")
  private GetTranslationMemory getTranslationMemory;

  @MockitoBean
  @SuppressWarnings("UnusedVariable")
  private ListTranslationMemories listTranslationMemories;

  @MockitoBean
  @SuppressWarnings("UnusedVariable")
  private ListTranslationUnits listTranslationUnits;

  @MockitoBean
  @SuppressWarnings("UnusedVariable")
  private SearchMatchingTranslationUnitIndices searchMatchingTranslationUnitIndices;

  @MockitoBean
  @SuppressWarnings("UnusedVariable")
  private CreateTranslationUnits createTranslationUnits;

  @MockitoBean
  @SuppressWarnings("UnusedVariable")
  private UpdateTranslationUnits updateTranslationUnits;

  @MockitoBean
  @SuppressWarnings("UnusedVariable")
  private DeleteTranslationUnits deleteTranslationUnits;

  @MockitoBean
  @SuppressWarnings("UnusedVariable")
  private CheckResourceAccess checkResourceAccess;

  @Autowired private ApplicationContext applicationContext;
  @Autowired private OpenApiRequestContextProbe openApiRequestContextProbe;
  @LocalServerPort private int port;

  private WebTestClient webTestClient;

  @BeforeEach
  void setUp() {
    webTestClient =
        WebTestClient.bindToServer()
            .baseUrl("http://localhost:" + port)
            .responseTimeout(Duration.ofSeconds(20))
            .build();
  }

  @Test
  void openApiContractRemainsPublicAndUnprivileged() {
    OpenApiPublicContractAssertions.assertPublicAndUnprivilegedContract(
        webTestClient, openApiRequestContextProbe, "/tm");
  }

  @Test
  void openApiDoesNotRequireDataSource() {
    OpenApiPublicContractAssertions.assertNoDataSources(applicationContext);
  }
}

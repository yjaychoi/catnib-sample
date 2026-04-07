package com.catnib.poc.documentio;

import static org.assertj.core.api.Assertions.assertThat;

import com.catnib.poc.documentio.okapi.CapturedTextUnit;
import com.catnib.poc.documentio.usecase.exports.GenerateExportArtifact;
import com.catnib.poc.documentio.usecase.exports.GetExportArtifact;
import com.catnib.poc.documentio.usecase.imports.DeleteSourcePackage;
import com.catnib.poc.documentio.usecase.imports.DocumentIoStore;
import com.catnib.poc.documentio.usecase.imports.GetSourcePackageTopology;
import com.catnib.poc.documentio.usecase.imports.ImportSourcePackage;
import com.catnib.poc.platform.security.PrincipalContext;
import com.catnib.poc.platform.test.BaseSpringBootNoKafkaTest;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.test.context.SpringBootTest.WebEnvironment;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

@BaseSpringBootNoKafkaTest(
    classes = DocumentIoServiceApplication.class,
    webEnvironment = WebEnvironment.NONE,
    properties = {
      "catnib.datasource.enabled=true",
      "catnib.storage.enabled=false",
      "spring.main.lazy-initialization=true"
    })
@DirtiesContext(classMode = DirtiesContext.ClassMode.BEFORE_CLASS)
class DocumentIoStoreRlsIntegrationTest extends AbstractDocumentIoPostgresTest {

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

  @Autowired private DocumentIoStore documentIoStore;
  @Autowired private PrincipalContext principalContext;

  @Autowired
  @Qualifier("documentIoJdbcTemplate")
  private JdbcTemplate jdbcTemplate;

  @Test
  void jdbcImportPersistenceSucceedsWithRlsWhenJpaIsDisabled() {
    UUID tenantId = UUID.randomUUID();
    UUID userId = UUID.randomUUID();
    UUID projectId = UUID.randomUUID();
    UUID sourcePackageId = UUID.randomUUID();

    Counts counts =
        principalContext.withPrincipal(
            tenantId,
            userId,
            () -> {
              documentIoStore.persistImportedSourcePackage(
                  sourcePackageId,
                  tenantId,
                  userId,
                  projectId,
                  "proof.docx",
                  "ko-KR",
                  "en-US",
                  "docx",
                  "tenants/" + tenantId + "/projects/" + projectId + "/imports/proof.docx",
                  fingerprint('a'),
                  "translatePowerpointNotes=false",
                  fingerprint('b'),
                  fingerprint('c'),
                  fingerprint('d'),
                  List.of(
                      new CapturedTextUnit(
                          "word/document.xml",
                          "",
                          "tu-1",
                          "paragraph-1",
                          "paragraph",
                          true,
                          1,
                          1,
                          "Hello world",
                          "Hello world",
                          fingerprint('e'),
                          true,
                          Map.of(),
                          List.of())),
                  Map.of());

              Integer packageCount =
                  jdbcTemplate.queryForObject(
                      "SELECT COUNT(*) FROM source_packages WHERE tenant_id = ? AND id = ?",
                      Integer.class,
                      tenantId,
                      sourcePackageId);
              Integer slotCount =
                  jdbcTemplate.queryForObject(
                      """
                      SELECT COUNT(*)
                      FROM reinsertion_slots rs
                      JOIN package_parts pp
                        ON pp.tenant_id = rs.tenant_id
                       AND pp.id = rs.package_part_id
                      WHERE rs.tenant_id = ? AND pp.source_package_id = ?
                      """,
                      Integer.class,
                      tenantId,
                      sourcePackageId);
              return new Counts(
                  Objects.requireNonNull(packageCount), Objects.requireNonNull(slotCount));
            });

    assertThat(counts.packageCount()).isEqualTo(1);
    assertThat(counts.slotCount()).isEqualTo(1);
  }

  private static String fingerprint(char ch) {
    return String.valueOf(ch).repeat(64);
  }

  private record Counts(int packageCount, int slotCount) {}
}

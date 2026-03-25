package com.catnib.poc.tm;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.catnib.poc.common.UserIds;
import com.catnib.poc.common.test.BaseSpringBootTest;
import com.catnib.poc.tm.domain.tm.TranslationMemory;
import com.catnib.poc.tm.domain.tm.TranslationMemoryRepository;
import com.catnib.poc.tm.domain.tu.TranslationUnit;
import com.catnib.poc.tm.domain.tu.TranslationUnitRepository;
import com.catnib.poc.tm.domain.tu.TranslationUnitVariant;
import com.catnib.poc.tm.infrastructure.seed.TmBootstrapCatalog;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.CommandLineRunner;
import org.springframework.boot.test.context.SpringBootTest.WebEnvironment;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

@BaseSpringBootTest(webEnvironment = WebEnvironment.NONE)
@DisplayName("TM Bootstrap Data Integration")
@DirtiesContext(classMode = DirtiesContext.ClassMode.BEFORE_CLASS)
class TmBootstrapDataIntegrationTest extends AbstractTmPostgresTest {

  @Autowired TranslationMemoryRepository translationMemoryRepository;
  @Autowired TranslationUnitRepository translationUnitRepository;

  @Autowired
  @Qualifier("bootstrapTranslationMemories")
  CommandLineRunner bootstrapTranslationMemories;

  @Autowired
  @Qualifier("bootstrapTranslationUnits")
  CommandLineRunner bootstrapTranslationUnits;

  @Autowired PlatformTransactionManager transactionManager;

  private TransactionTemplate transactionTemplate;

  @BeforeEach
  void setUp() throws Exception {
    transactionTemplate = new TransactionTemplate(transactionManager);
    clearBootstrapData();
    bootstrapTranslationMemories.run();
    bootstrapTranslationUnits.run();
  }

  @AfterEach
  void tearDown() {
    clearBootstrapData();
  }

  @Test
  void bootstrapRowsArePresentByDefault() {
    assertThat(translationMemoryRepository.findAll())
        .extracting(TranslationMemory::getId)
        .containsExactlyInAnyOrder(
            TmBootstrapCatalog.PRODUCT_MANUAL_ID, TmBootstrapCatalog.UI_STRINGS_ID);
    assertThat(translationMemoryRepository.findAll())
        .extracting(TranslationMemory::getCreatedByUserId)
        .contains(UserIds.SYSTEM);

    assertThat(translationUnitRepository.findAll())
        .extracting(TranslationUnit::getId)
        .containsExactlyInAnyOrder(
            TmBootstrapCatalog.HELLO_WORLD_ID,
            TmBootstrapCatalog.WELCOME_TO_OUR_APPLICATION_ID,
            TmBootstrapCatalog.PLEASE_ENTER_YOUR_USERNAME_ID);
    assertThat(translationUnitRepository.findAll())
        .extracting(TranslationUnit::getCreatedByUserId)
        .contains(UserIds.SYSTEM);
  }

  @Test
  void repeatedBootstrapInvocationsRemainIdempotent() throws Exception {
    bootstrapTranslationMemories.run();
    bootstrapTranslationUnits.run();
    bootstrapTranslationMemories.run();
    bootstrapTranslationUnits.run();

    assertThat(translationMemoryRepository.findAll()).hasSize(2);
    assertThat(translationUnitRepository.findAll()).hasSize(3);
  }

  @Test
  void legacyCompatibleBootstrapRowsDoNotDuplicateAndChildRowsBindToResolvedParent()
      throws Exception {
    clearBootstrapData();
    TranslationMemory legacyProductManual =
        transactionTemplate.execute(
            status ->
                translationMemoryRepository.save(
                    TranslationMemory.withId(
                        UUID.randomUUID(), "Product Manual", "en-US", List.of("fr", "es"))));

    bootstrapTranslationMemories.run();
    bootstrapTranslationUnits.run();

    assertThat(translationMemoryRepository.findAll()).hasSize(2);
    assertThat(translationMemoryRepository.findAll())
        .extracting(TranslationMemory::getId)
        .containsExactlyInAnyOrder(legacyProductManual.getId(), TmBootstrapCatalog.UI_STRINGS_ID);
    assertThat(translationUnitRepository.findAll())
        .extracting(TranslationUnit::getId)
        .containsExactlyInAnyOrder(
            TmBootstrapCatalog.HELLO_WORLD_ID,
            TmBootstrapCatalog.WELCOME_TO_OUR_APPLICATION_ID,
            TmBootstrapCatalog.PLEASE_ENTER_YOUR_USERNAME_ID);
    assertThat(translationUnitRepository.findAll())
        .extracting(translationUnit -> translationUnit.getTranslationMemory().getId())
        .containsOnly(legacyProductManual.getId());
  }

  @Test
  void ambiguousLegacyTranslationMemoryCompatibilityFailsFast() {
    clearBootstrapData();
    transactionTemplate.executeWithoutResult(
        status -> {
          translationMemoryRepository.save(
              TranslationMemory.withId(
                  UUID.randomUUID(), "Product Manual", "en-US", List.of("es", "fr")));
          translationMemoryRepository.save(
              TranslationMemory.withId(
                  UUID.randomUUID(), "Product Manual", "en-US", List.of("fr", "es")));
        });

    assertThatThrownBy(() -> bootstrapTranslationMemories.run())
        .isInstanceOf(IllegalStateException.class)
        .hasMessageContaining("Ambiguous translation-memory bootstrap compatibility");
  }

  @Test
  void ambiguousLegacyTranslationUnitCompatibilityFailsFast() {
    clearBootstrapData();
    TranslationMemory legacyProductManual =
        transactionTemplate.execute(
            status ->
                translationMemoryRepository.save(
                    TranslationMemory.withId(
                        UUID.randomUUID(), "Product Manual", "en-US", List.of("es", "fr"))));
    transactionTemplate.executeWithoutResult(
        status -> {
          translationUnitRepository.save(
              TranslationUnit.withId(
                  UUID.randomUUID(),
                  legacyProductManual,
                  "en-US",
                  "Hello, World!",
                  List.of(
                      new TranslationUnitVariant("es", "¡Hola, mundo!"),
                      new TranslationUnitVariant("fr", "Bonjour le monde!"))));
          translationUnitRepository.save(
              TranslationUnit.withId(
                  UUID.randomUUID(),
                  legacyProductManual,
                  "en-US",
                  "Hello, World!",
                  List.of(
                      new TranslationUnitVariant("fr", "Bonjour le monde!"),
                      new TranslationUnitVariant("es", "¡Hola, mundo!"))));
        });

    assertThatThrownBy(() -> bootstrapTranslationUnits.run())
        .isInstanceOf(IllegalStateException.class)
        .hasMessageContaining("Ambiguous translation-unit bootstrap compatibility");
  }

  private void clearBootstrapData() {
    transactionTemplate.executeWithoutResult(
        status -> {
          translationUnitRepository.deleteAll();
          translationMemoryRepository.deleteAll();
        });
  }
}

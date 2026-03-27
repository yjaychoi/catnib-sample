package com.catnib.poc.tm;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.catnib.poc.platform.UserIds;
import com.catnib.poc.platform.test.BaseSpringBootNoKafkaTest;
import com.catnib.poc.tm.domain.tm.TranslationMemory;
import com.catnib.poc.tm.domain.tm.TranslationMemoryRepository;
import com.catnib.poc.tm.domain.tu.TranslationUnit;
import com.catnib.poc.tm.domain.tu.TranslationUnitRepository;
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

@BaseSpringBootNoKafkaTest(webEnvironment = WebEnvironment.NONE)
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

  @Autowired
  @Qualifier("tmTransactionManager")
  PlatformTransactionManager aliasedTransactionManager;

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
  void tmTransactionManagerAliasResolvesToPrimaryManager() {
    assertThat(aliasedTransactionManager).isSameAs(transactionManager);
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
  void legacyCompatibleRowsDoNotShadowCanonicalBootstrapRows() throws Exception {
    clearBootstrapData();
    TranslationMemory legacyProductManual =
        transactionTemplate.execute(
            status ->
                translationMemoryRepository.save(
                    TranslationMemory.withId(
                        UUID.randomUUID(), "Product Manual", "en-US", List.of("fr", "es"))));

    bootstrapTranslationMemories.run();
    bootstrapTranslationUnits.run();

    assertThat(translationMemoryRepository.findAll()).hasSize(3);
    assertThat(translationMemoryRepository.findAll())
        .extracting(TranslationMemory::getId)
        .containsExactlyInAnyOrder(
            legacyProductManual.getId(),
            TmBootstrapCatalog.PRODUCT_MANUAL_ID,
            TmBootstrapCatalog.UI_STRINGS_ID);
    assertThat(translationUnitRepository.findAll())
        .extracting(TranslationUnit::getId)
        .containsExactlyInAnyOrder(
            TmBootstrapCatalog.HELLO_WORLD_ID,
            TmBootstrapCatalog.WELCOME_TO_OUR_APPLICATION_ID,
            TmBootstrapCatalog.PLEASE_ENTER_YOUR_USERNAME_ID);
    assertThat(translationUnitRepository.findAll())
        .extracting(translationUnit -> translationUnit.getTranslationMemory().getId())
        .containsOnly(TmBootstrapCatalog.PRODUCT_MANUAL_ID);
  }

  @Test
  void translationUnitsRequireCanonicalBootstrapParent() {
    clearBootstrapData();
    transactionTemplate.executeWithoutResult(
        status ->
            translationMemoryRepository.save(
                TranslationMemory.withId(
                    UUID.randomUUID(), "Product Manual", "en-US", List.of("es", "fr"))));

    assertThatThrownBy(() -> bootstrapTranslationUnits.run())
        .isInstanceOf(IllegalStateException.class)
        .hasMessageContaining("Required translation-memory bootstrap parent is missing")
        .hasMessageContaining(TmBootstrapCatalog.PRODUCT_MANUAL_ID.toString());
  }

  private void clearBootstrapData() {
    transactionTemplate.executeWithoutResult(
        status -> {
          translationUnitRepository.deleteAll();
          translationMemoryRepository.deleteAll();
        });
  }
}

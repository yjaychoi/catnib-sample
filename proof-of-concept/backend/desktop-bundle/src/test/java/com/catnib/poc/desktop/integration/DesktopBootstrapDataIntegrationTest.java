package com.catnib.poc.desktop.integration;

import static org.assertj.core.api.Assertions.assertThat;

import com.catnib.poc.desktop.test.BaseDesktopIntegrationTest;
import com.catnib.poc.editor.domain.project.Project;
import com.catnib.poc.editor.domain.project.ProjectRepository;
import com.catnib.poc.platform.UserIds;
import com.catnib.poc.tm.domain.tm.TranslationMemory;
import com.catnib.poc.tm.domain.tm.TranslationMemoryRepository;
import com.catnib.poc.tm.domain.tu.TranslationUnit;
import com.catnib.poc.tm.domain.tu.TranslationUnitRepository;
import com.catnib.poc.tm.infrastructure.seed.TmBootstrapCatalog;
import java.util.UUID;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.annotation.DirtiesContext;

@BaseDesktopIntegrationTest
@DisplayName("Desktop Bootstrap Data Integration")
@DirtiesContext(classMode = DirtiesContext.ClassMode.BEFORE_CLASS)
class DesktopBootstrapDataIntegrationTest {

  private static final UUID PROJECT_A_ID = UUID.fromString("00000000-0000-0000-0000-000000000101");
  private static final UUID MOBILE_APP_LOCALIZATION_ID =
      UUID.fromString("00000000-0000-0000-0000-000000000102");

  @Autowired ProjectRepository projectRepository;
  @Autowired TranslationMemoryRepository translationMemoryRepository;
  @Autowired TranslationUnitRepository translationUnitRepository;

  @Test
  void bootstrapRowsArePresentByDefault() {
    assertThat(projectRepository.findAll())
        .extracting(Project::getId)
        .containsExactlyInAnyOrder(PROJECT_A_ID, MOBILE_APP_LOCALIZATION_ID);
    assertThat(projectRepository.findAll())
        .extracting(Project::getCreatedByUserId)
        .contains(UserIds.SYSTEM);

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
}

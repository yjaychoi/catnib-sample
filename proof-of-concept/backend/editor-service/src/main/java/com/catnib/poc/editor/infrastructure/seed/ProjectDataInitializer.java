package com.catnib.poc.editor.infrastructure.seed;

import com.catnib.poc.common.TenantIds;
import com.catnib.poc.common.security.PrincipalContext;
import com.catnib.poc.editor.domain.project.Project;
import com.catnib.poc.editor.domain.project.ProjectRepository;
import com.catnib.poc.editor.domain.project.ProjectSpecifications;
import java.sql.SQLException;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.CommandLineRunner;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.NestedExceptionUtils;
import org.springframework.core.annotation.Order;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/** Initializes required project bootstrap data. */
@Configuration
class ProjectDataInitializer {

  private static final Logger log = LoggerFactory.getLogger(ProjectDataInitializer.class);

  static final UUID PROJECT_A_ID = UUID.fromString("00000000-0000-0000-0000-000000000101");
  static final UUID MOBILE_APP_LOCALIZATION_ID =
      UUID.fromString("00000000-0000-0000-0000-000000000102");

  private static final List<SeedProject> DEFAULT_PROJECTS =
      List.of(
          // TODO: Replace this temporary demo placeholder bootstrap data with the real required
          // system bootstrap data.
          new SeedProject(PROJECT_A_ID, "Project A"),
          // TODO: Replace this temporary demo placeholder bootstrap data with the real required
          // system bootstrap data.
          new SeedProject(MOBILE_APP_LOCALIZATION_ID, "Mobile App Localization"));

  @Bean
  @Order(0)
  CommandLineRunner bootstrapProjects(
      ObjectProvider<ProjectRepository> repositoryProvider,
      PrincipalContext principalContext,
      Map<String, PlatformTransactionManager> transactionManagers) {
    return args -> {
      if (transactionManagers.isEmpty()) {
        return;
      }
      ProjectRepository repository = repositoryProvider.getIfAvailable();
      if (repository == null) {
        return;
      }
      TransactionTemplate transactionTemplate =
          new TransactionTemplate(resolveTransactionManager(transactionManagers));
      principalContext.withSystemUserForTenant(
          TenantIds.DEFAULT_TENANT,
          () ->
              DEFAULT_PROJECTS.forEach(
                  seedProject -> seedProject(repository, transactionTemplate, seedProject)));
    };
  }

  private void seedProject(
      ProjectRepository repository,
      TransactionTemplate transactionTemplate,
      SeedProject seedProject) {
    try {
      transactionTemplate.executeWithoutResult(
          status -> {
            if (repository.existsById(seedProject.id())) {
              return;
            }
            if (repository.exists(ProjectSpecifications.nameEquals(seedProject.name()))) {
              log.info(
                  "Skipping deterministic seed insert; legacy project name already exists: {}",
                  seedProject.name());
              return;
            }
            repository.saveAndFlush(Project.withId(seedProject.id(), seedProject.name()));
          });
    } catch (DataIntegrityViolationException e) {
      if (isDeterministicSeedCollision(e, repository, transactionTemplate, seedProject.id())) {
        log.info(
            "Skipping deterministic seed insert after duplicate-key race: {}", seedProject.id());
        return;
      }
      throw e;
    }
  }

  private boolean isDeterministicSeedCollision(
      DataIntegrityViolationException exception,
      ProjectRepository repository,
      TransactionTemplate transactionTemplate,
      UUID seedId) {
    if (!isUniqueConstraintViolation(exception)) {
      return false;
    }
    Boolean exists = transactionTemplate.execute(status -> repository.existsById(seedId));
    return Boolean.TRUE.equals(exists);
  }

  private boolean isUniqueConstraintViolation(DataIntegrityViolationException exception) {
    Throwable rootCause = NestedExceptionUtils.getMostSpecificCause(exception);
    if (rootCause instanceof SQLException sqlException) {
      String sqlState = sqlException.getSQLState();
      if ("23505".equals(sqlState) || "23000".equals(sqlState)) {
        return true;
      }
    }
    String message = rootCause.getMessage();
    if (message == null) {
      return false;
    }
    return message.contains("duplicate key")
        || message.contains("UNIQUE constraint failed")
        || message.contains("unique constraint");
  }

  private PlatformTransactionManager resolveTransactionManager(
      Map<String, PlatformTransactionManager> transactionManagers) {
    if (transactionManagers.containsKey("editorTransactionManager")) {
      return transactionManagers.get("editorTransactionManager");
    }
    if (transactionManagers.containsKey("transactionManager")) {
      return transactionManagers.get("transactionManager");
    }
    if (transactionManagers.size() == 1) {
      return transactionManagers.values().iterator().next();
    }
    throw new IllegalStateException(
        "Unable to resolve transaction manager for ProjectDataInitializer");
  }

  private record SeedProject(UUID id, String name) {}
}

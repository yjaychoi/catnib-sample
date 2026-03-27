package com.catnib.poc.tm.infrastructure.seed;

import com.catnib.poc.platform.TenantIds;
import com.catnib.poc.platform.security.PrincipalContext;
import com.catnib.poc.tm.domain.tm.TranslationMemory;
import com.catnib.poc.tm.domain.tm.TranslationMemoryRepository;
import com.catnib.poc.tm.domain.tu.TranslationUnitRepository;
import com.catnib.poc.tm.infrastructure.seed.TmBootstrapCatalog.BootstrapTranslationUnit;
import java.sql.SQLException;
import java.util.Map;
import java.util.UUID;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.CommandLineRunner;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.NestedExceptionUtils;
import org.springframework.core.annotation.Order;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/** Initializes required translation-unit bootstrap data. */
@Configuration
class TranslationUnitDataInitializer {

  @Bean
  @Order(2) // Run after TM seeder
  CommandLineRunner bootstrapTranslationUnits(
      ObjectProvider<TranslationMemoryRepository> tmRepositoryProvider,
      ObjectProvider<TranslationUnitRepository> tuRepositoryProvider,
      PrincipalContext principalContext,
      Map<String, PlatformTransactionManager> transactionManagers) {
    return args -> {
      if (transactionManagers.isEmpty()) {
        return;
      }
      TranslationMemoryRepository tmRepository = tmRepositoryProvider.getIfAvailable();
      TranslationUnitRepository tuRepository = tuRepositoryProvider.getIfAvailable();
      if (tmRepository == null || tuRepository == null) {
        return;
      }
      TransactionTemplate transactionTemplate =
          new TransactionTemplate(resolveTransactionManager(transactionManagers));
      principalContext.withSystemUserForTenant(
          TenantIds.DEFAULT_TENANT,
          () -> {
            for (BootstrapTranslationUnit definition :
                TmBootstrapCatalog.requiredTranslationUnits()) {
              bootstrapTranslationUnit(tmRepository, tuRepository, transactionTemplate, definition);
            }
          });
    };
  }

  private void bootstrapTranslationUnit(
      TranslationMemoryRepository tmRepository,
      TranslationUnitRepository tuRepository,
      TransactionTemplate transactionTemplate,
      BootstrapTranslationUnit definition) {
    try {
      transactionTemplate.executeWithoutResult(
          status -> {
            TranslationMemory parentTranslationMemory =
                resolveParentTranslationMemory(tmRepository, definition);
            if (tuRepository.existsById(definition.id())) {
              return;
            }
            tuRepository.saveAndFlush(definition.toEntity(parentTranslationMemory));
          });
    } catch (DataIntegrityViolationException exception) {
      if (isDeterministicBootstrapCollision(
          exception, tuRepository, transactionTemplate, definition.id())) {
        return;
      }
      throw exception;
    }
  }

  private TranslationMemory resolveParentTranslationMemory(
      TranslationMemoryRepository repository, BootstrapTranslationUnit definition) {
    return repository
        .findById(definition.translationMemoryId())
        .orElseThrow(
            () ->
                new IllegalStateException(
                    "Required translation-memory bootstrap parent is missing: "
                        + definition.translationMemoryId()));
  }

  private boolean isDeterministicBootstrapCollision(
      DataIntegrityViolationException exception,
      TranslationUnitRepository repository,
      TransactionTemplate transactionTemplate,
      UUID bootstrapId) {
    if (!isUniqueConstraintViolation(exception)) {
      return false;
    }
    Boolean exists = transactionTemplate.execute(status -> repository.existsById(bootstrapId));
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
    if (transactionManagers.containsKey("tmTransactionManager")) {
      return transactionManagers.get("tmTransactionManager");
    }
    if (transactionManagers.containsKey("transactionManager")) {
      return transactionManagers.get("transactionManager");
    }
    if (transactionManagers.size() == 1) {
      return transactionManagers.values().iterator().next();
    }
    throw new IllegalStateException(
        "Unable to resolve transaction manager for TranslationUnitDataInitializer");
  }
}

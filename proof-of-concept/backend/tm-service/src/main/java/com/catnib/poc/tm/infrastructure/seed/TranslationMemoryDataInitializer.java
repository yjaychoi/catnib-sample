package com.catnib.poc.tm.infrastructure.seed;

import com.catnib.poc.common.TenantIds;
import com.catnib.poc.common.security.PrincipalContext;
import com.catnib.poc.tm.domain.tm.TranslationMemory;
import com.catnib.poc.tm.domain.tm.TranslationMemoryRepository;
import com.catnib.poc.tm.infrastructure.seed.TmBootstrapCatalog.BootstrapTranslationMemory;
import java.sql.SQLException;
import java.util.List;
import java.util.Map;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.CommandLineRunner;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.NestedExceptionUtils;
import org.springframework.core.annotation.Order;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/** Initializes required translation-memory bootstrap data. */
@Configuration
class TranslationMemoryDataInitializer {

  @Bean
  @Order(1) // Run before TU seeder
  CommandLineRunner bootstrapTranslationMemories(
      ObjectProvider<TranslationMemoryRepository> repositoryProvider,
      PrincipalContext principalContext,
      Map<String, PlatformTransactionManager> transactionManagers) {
    return args -> {
      if (transactionManagers.isEmpty()) {
        return;
      }
      TranslationMemoryRepository repository = repositoryProvider.getIfAvailable();
      if (repository == null) {
        return;
      }
      TransactionTemplate transactionTemplate =
          new TransactionTemplate(resolveTransactionManager(transactionManagers));
      principalContext.withSystemUserForTenant(
          TenantIds.DEFAULT_TENANT,
          () ->
              TmBootstrapCatalog.requiredTranslationMemories()
                  .forEach(
                      definition ->
                          bootstrapTranslationMemory(repository, transactionTemplate, definition)));
    };
  }

  private void bootstrapTranslationMemory(
      TranslationMemoryRepository repository,
      TransactionTemplate transactionTemplate,
      BootstrapTranslationMemory definition) {
    try {
      transactionTemplate.executeWithoutResult(
          status -> {
            if (repository.existsById(definition.id())) {
              return;
            }
            List<TranslationMemory> compatibilityMatches =
                repository
                    .findAllByNameAndSourceLang(definition.name(), definition.canonicalSourceLang())
                    .stream()
                    .filter(
                        translationMemory ->
                            translationMemory
                                .getTargetLangs()
                                .equals(definition.canonicalTargetLangs()))
                    .toList();
            if (compatibilityMatches.size() > 1) {
              throw new IllegalStateException(
                  "Ambiguous translation-memory bootstrap compatibility for "
                      + definition.id()
                      + ": "
                      + compatibilityMatches.size()
                      + " matches");
            }
            if (!compatibilityMatches.isEmpty()) {
              return;
            }
            repository.saveAndFlush(definition.toEntity());
          });
    } catch (DataIntegrityViolationException exception) {
      if (isDeterministicBootstrapCollision(
          exception, repository, transactionTemplate, definition.id())) {
        return;
      }
      throw exception;
    }
  }

  private boolean isDeterministicBootstrapCollision(
      DataIntegrityViolationException exception,
      TranslationMemoryRepository repository,
      TransactionTemplate transactionTemplate,
      java.util.UUID bootstrapId) {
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
        "Unable to resolve transaction manager for TranslationMemoryDataInitializer");
  }
}

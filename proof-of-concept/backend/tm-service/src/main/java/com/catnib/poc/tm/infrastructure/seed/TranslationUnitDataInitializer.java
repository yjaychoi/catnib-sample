package com.catnib.poc.tm.infrastructure.seed;

import com.catnib.poc.common.TenantIds;
import com.catnib.poc.common.security.PrincipalContext;
import com.catnib.poc.tm.domain.tm.TranslationMemory;
import com.catnib.poc.tm.domain.tm.TranslationMemoryRepository;
import com.catnib.poc.tm.domain.tu.TranslationUnit;
import com.catnib.poc.tm.domain.tu.TranslationUnitRepository;
import com.catnib.poc.tm.domain.tu.TranslationUnitVariant;
import com.catnib.poc.tm.infrastructure.seed.TmBootstrapCatalog.BootstrapTranslationMemory;
import com.catnib.poc.tm.infrastructure.seed.TmBootstrapCatalog.BootstrapTranslationUnit;
import com.catnib.poc.tm.language.LanguageTagCanonicalizer;
import java.sql.SQLException;
import java.util.List;
import java.util.Map;
import java.util.Optional;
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
            List<TranslationUnit> compatibilityMatches =
                tuRepository
                    .findAllByTmIdAndSourceLangAndSourceSeg(
                        parentTranslationMemory.getId(),
                        definition.canonicalSourceLang(),
                        definition.sourceSeg())
                    .stream()
                    .filter(
                        translationUnit ->
                            toCanonicalVariantMap(translationUnit.getVariants())
                                .equals(definition.canonicalVariantMap()))
                    .toList();
            if (compatibilityMatches.size() > 1) {
              throw new IllegalStateException(
                  "Ambiguous translation-unit bootstrap compatibility for "
                      + definition.id()
                      + ": "
                      + compatibilityMatches.size()
                      + " matches");
            }
            if (!compatibilityMatches.isEmpty()) {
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
    Optional<TranslationMemory> deterministicMatch =
        repository.findById(definition.translationMemoryId());
    if (deterministicMatch.isPresent()) {
      return deterministicMatch.orElseThrow();
    }

    BootstrapTranslationMemory parentDefinition =
        TmBootstrapCatalog.requiredTranslationMemory(definition.translationMemoryId());
    List<TranslationMemory> compatibilityMatches =
        repository
            .findAllByNameAndSourceLang(
                parentDefinition.name(), parentDefinition.canonicalSourceLang())
            .stream()
            .filter(
                translationMemory ->
                    translationMemory
                        .getTargetLangs()
                        .equals(parentDefinition.canonicalTargetLangs()))
            .toList();
    if (compatibilityMatches.size() > 1) {
      throw new IllegalStateException(
          "Ambiguous translation-memory bootstrap compatibility for "
              + parentDefinition.id()
              + ": "
              + compatibilityMatches.size()
              + " matches");
    }
    return compatibilityMatches.stream()
        .findFirst()
        .orElseThrow(
            () ->
                new IllegalStateException(
                    "Required translation-memory bootstrap parent is missing: "
                        + parentDefinition.id()));
  }

  private Map<String, String> toCanonicalVariantMap(
      java.util.Collection<TranslationUnitVariant> variants) {
    java.util.LinkedHashMap<String, String> canonicalVariants = new java.util.LinkedHashMap<>();
    for (TranslationUnitVariant variant : variants) {
      String canonicalTargetLang = LanguageTagCanonicalizer.canonicalize(variant.getTargetLang());
      String previous = canonicalVariants.putIfAbsent(canonicalTargetLang, variant.getTargetSeg());
      if (previous != null) {
        throw new IllegalStateException(
            "Duplicate canonical target language encountered in stored translation unit: "
                + canonicalTargetLang);
      }
    }
    return Map.copyOf(canonicalVariants);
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

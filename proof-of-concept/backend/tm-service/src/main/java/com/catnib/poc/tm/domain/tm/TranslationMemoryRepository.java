package com.catnib.poc.tm.domain.tm;

import java.util.Collection;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.repository.NoRepositoryBean;

/**
 * Repository for {@link TranslationMemory} persistence operations.
 *
 * <p>Extends {@link JpaSpecificationExecutor} to support dynamic queries via {@link
 * TranslationMemorySpecifications}.
 *
 * <p>This interface is not directly instantiated by Spring Data. Concrete implementations are
 * provided by database-specific classes in {@code infrastructure/persistence/}.
 *
 * <p><strong>Note:</strong> All queries are automatically filtered by @TenantId. Tenant-scoped
 * existence is not sufficient for final authorization on role-bound resources; use the owning
 * service authz use case for owner/role/bypass enforcement.
 *
 * @see TranslationMemory
 */
@NoRepositoryBean
public interface TranslationMemoryRepository
    extends JpaRepository<TranslationMemory, UUID>, JpaSpecificationExecutor<TranslationMemory> {
  // All standard JpaRepository methods (existsById, findById, etc.) are automatically filtered by
  // @TenantId. Final resource authorization is enforced by the owning service use case layer.

  /**
   * Returns translation memories that exactly match the given name and canonical source language.
   */
  default java.util.List<TranslationMemory> findAllByNameAndSourceLang(
      String name, String sourceLang) {
    return findAll(
        TranslationMemorySpecifications.nameEquals(name)
            .and(TranslationMemorySpecifications.sourceLangEquals(sourceLang)));
  }

  /** Batch-loads target-language collections for the given translation-memory IDs. */
  Map<UUID, Set<String>> findTargetLangsByTmIds(Collection<UUID> tmIds);
}

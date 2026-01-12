package com.catnib.poc.tm.domain.tm;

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
 * <p><strong>Note:</strong> All queries are automatically filtered by @TenantId. Use {@code
 * existsById()} for authorization checks - if the entity exists within the current tenant context,
 * access is allowed.
 *
 * @see TranslationMemory
 */
@NoRepositoryBean
public interface TranslationMemoryRepository
    extends JpaRepository<TranslationMemory, UUID>, JpaSpecificationExecutor<TranslationMemory> {
  // All standard JpaRepository methods (existsById, findById, etc.) are automatically
  // filtered by @TenantId. No custom methods needed for authorization checks.
}

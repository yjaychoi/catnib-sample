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
 * @see TranslationMemory
 */
@NoRepositoryBean
public interface TranslationMemoryRepository
    extends JpaRepository<TranslationMemory, UUID>, JpaSpecificationExecutor<TranslationMemory> {}

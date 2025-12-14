package com.catnib.poc.tm.domain;

import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;

public interface TranslationMemoryRepository
        extends JpaRepository<TranslationMemory, UUID>,
                JpaSpecificationExecutor<TranslationMemory> {}

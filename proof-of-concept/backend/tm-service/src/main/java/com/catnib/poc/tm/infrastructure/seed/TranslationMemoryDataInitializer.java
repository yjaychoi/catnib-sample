package com.catnib.poc.tm.infrastructure.seed;

import com.catnib.poc.common.TenantIds;
import com.catnib.poc.common.rls.TenantContext;
import com.catnib.poc.tm.domain.tm.TranslationMemory;
import com.catnib.poc.tm.domain.tm.TranslationMemoryRepository;
import java.util.List;
import java.util.Set;
import org.springframework.boot.CommandLineRunner;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.annotation.Order;

/** Seeds initial translation memory data for development and testing. */
@Configuration
class TranslationMemoryDataInitializer {

  @Bean
  @Order(1) // Run before TU seeder
  CommandLineRunner seedTms(TranslationMemoryRepository repository) {
    return args -> {
      // Set tenant context for seeding (RLS requires it)
      TenantContext.set(TenantIds.DEFAULT_TENANT);
      try {
        if (repository.count() == 0) {
          repository.saveAll(
              List.of(
                  new TranslationMemory("Product Manual", "en-US", Set.of("es", "fr")),
                  new TranslationMemory("UI Strings", "en-US", Set.of("ja", "ko"))));
        }
      } finally {
        TenantContext.clear();
      }
    };
  }
}

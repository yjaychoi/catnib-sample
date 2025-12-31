package com.catnib.poc.tm.infrastructure.seed;

import com.catnib.poc.common.UserIds;
import com.catnib.poc.tm.domain.tm.TranslationMemory;
import com.catnib.poc.tm.domain.tm.TranslationMemoryRepository;
import java.util.List;
import java.util.Set;
import org.springframework.boot.CommandLineRunner;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/** Seeds initial translation memory data for development and testing. */
@Configuration
class TranslationMemoryDataInitializer {

  @Bean
  CommandLineRunner seedTms(TranslationMemoryRepository repository) {
    return args -> {
      if (repository.count() == 0) {
        repository.saveAll(
            List.of(
                new TranslationMemory(
                    "English -> Spanish/French", "en", Set.of("es", "fr"), UserIds.SYSTEM),
                new TranslationMemory(
                    "English -> Japanese/Korean", "en", Set.of("ja", "ko"), UserIds.SYSTEM)));
      }
    };
  }
}


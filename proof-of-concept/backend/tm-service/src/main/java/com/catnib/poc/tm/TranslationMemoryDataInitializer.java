package com.catnib.poc.tm;

import com.catnib.poc.tm.domain.TranslationMemory;
import com.catnib.poc.tm.domain.TranslationMemoryRepository;
import java.util.List;
import org.springframework.boot.CommandLineRunner;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
class TranslationMemoryDataInitializer {

    @Bean
    CommandLineRunner seedTms(TranslationMemoryRepository repository) {
        return args -> {
            if (repository.count() == 0) {
                repository.saveAll(
                        List.of(
                                new TranslationMemory("English -> Spanish", "en", "es"),
                                new TranslationMemory("English -> French", "en", "fr")));
            }
        };
    }
}

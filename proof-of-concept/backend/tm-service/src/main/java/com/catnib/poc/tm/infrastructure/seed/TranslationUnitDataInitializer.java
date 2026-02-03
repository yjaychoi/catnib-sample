package com.catnib.poc.tm.infrastructure.seed;

import com.catnib.poc.common.TenantIds;
import com.catnib.poc.common.security.PrincipalContext;
import com.catnib.poc.tm.domain.tm.TranslationMemory;
import com.catnib.poc.tm.domain.tm.TranslationMemoryRepository;
import com.catnib.poc.tm.domain.tu.TranslationUnit;
import com.catnib.poc.tm.domain.tu.TranslationUnitRepository;
import com.catnib.poc.tm.domain.tu.TranslationUnitVariant;
import java.util.List;
import java.util.Set;
import org.springframework.boot.CommandLineRunner;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.annotation.Order;

/** Seeds initial translation unit data for development and testing. */
@Configuration
@ConditionalOnProperty(name = "catnib.seed.enabled", havingValue = "true", matchIfMissing = true)
class TranslationUnitDataInitializer {

  @Bean
  @Order(2) // Run after TM seeder
  CommandLineRunner seedTus(
      TranslationMemoryRepository tmRepository,
      TranslationUnitRepository tuRepository,
      PrincipalContext principalContext) {
    return args -> {
      principalContext.withSystemUserForTenant(
          TenantIds.DEFAULT_TENANT,
          () -> {
            if (tuRepository.count() == 0) {
              List<TranslationMemory> tms = tmRepository.findAll();
              if (!tms.isEmpty()) {
                TranslationMemory tm = tms.get(0);

                List<TranslationUnit> units =
                    List.of(
                        new TranslationUnit(
                            tm,
                            "en-US",
                            "Hello, World!",
                            Set.of(
                                new TranslationUnitVariant("es", "¡Hola, mundo!"),
                                new TranslationUnitVariant("fr", "Bonjour le monde!"))),
                        new TranslationUnit(
                            tm,
                            "en-US",
                            "Welcome to our application.",
                            Set.of(
                                new TranslationUnitVariant(
                                    "es", "Bienvenido a nuestra aplicación."),
                                new TranslationUnitVariant(
                                    "fr", "Bienvenue dans notre application."))),
                        new TranslationUnit(
                            tm,
                            "en-US",
                            "Please enter your username.",
                            Set.of(
                                new TranslationUnitVariant(
                                    "es", "Por favor, ingrese su nombre de usuario."),
                                new TranslationUnitVariant(
                                    "fr", "Veuillez entrer votre nom d'utilisateur."))));

                tuRepository.saveAll(units);
              }
            }
          });
    };
  }
}

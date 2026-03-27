package com.catnib.poc.tm;

import static org.assertj.core.api.Assertions.assertThat;

import com.catnib.poc.platform.UserIds;
import com.catnib.poc.platform.test.BaseSpringBootNoKafkaTest;
import com.catnib.poc.tm.domain.tm.TranslationMemory;
import com.catnib.poc.tm.domain.tm.TranslationMemoryRepository;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest.WebEnvironment;
import org.springframework.test.annotation.DirtiesContext;

@BaseSpringBootNoKafkaTest(webEnvironment = WebEnvironment.NONE)
@DirtiesContext(classMode = DirtiesContext.ClassMode.BEFORE_CLASS)
class SeedersSystemUserTest extends AbstractTmPostgresTest {

  @Autowired private TranslationMemoryRepository repository;

  @Test
  void tmSeedersUseSystemUser() {
    List<TranslationMemory> tms = repository.findAll();
    assertThat(tms).isNotEmpty();
    assertThat(tms).extracting(TranslationMemory::getCreatedByUserId).contains(UserIds.SYSTEM);
  }
}

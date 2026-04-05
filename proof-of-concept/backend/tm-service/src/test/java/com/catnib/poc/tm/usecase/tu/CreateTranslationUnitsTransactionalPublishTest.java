package com.catnib.poc.tm.usecase.tu;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.reset;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;

import com.catnib.poc.contracts.events.TranslationUnitCreatedEvent;
import com.catnib.poc.platform.event.EventBus;
import com.catnib.poc.platform.test.BaseSpringBootTest;
import com.catnib.poc.tm.AbstractTmPostgresTest;
import com.catnib.poc.tm.domain.tm.TranslationMemory;
import com.catnib.poc.tm.domain.tm.TranslationMemoryRepository;
import com.catnib.poc.tm.domain.tu.TranslationUnitRepository;
import com.catnib.poc.tm.dto.tu.CreateTranslationUnitsCommand;
import com.catnib.poc.tm.dto.tu.CreateTranslationUnitsCommand.TranslationUnitInput;
import com.catnib.poc.tm.dto.tu.CreateTranslationUnitsCommand.VariantInput;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest.WebEnvironment;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

@BaseSpringBootTest(webEnvironment = WebEnvironment.NONE)
class CreateTranslationUnitsTransactionalPublishTest extends AbstractTmPostgresTest {

  @Autowired private CreateTranslationUnits createTranslationUnits;
  @Autowired private TranslationMemoryRepository tmRepository;
  @Autowired private TranslationUnitRepository tuRepository;
  @Autowired private PlatformTransactionManager transactionManager;

  @SuppressWarnings("UnusedVariable")
  @MockitoBean
  private EventBus eventBus;

  private TransactionTemplate txTemplate;

  @BeforeEach
  void setUp() {
    txTemplate = new TransactionTemplate(transactionManager);
    tuRepository.deleteAll();
    tmRepository.deleteAll();
    reset(eventBus);
  }

  @Test
  void commitPublishesOnlyAfterCommit() {
    TranslationMemory tm = createTranslationMemory();

    txTemplate.executeWithoutResult(
        status -> {
          createTranslationUnits.execute(tm.getId(), createCommand("marker-commit"));
          verifyNoInteractions(eventBus);
        });

    verify(eventBus, times(1)).publish(any(TranslationUnitCreatedEvent.class));
    assertThat(tuRepository.count()).isEqualTo(1);
  }

  @Test
  void rollbackDoesNotPublish() {
    TranslationMemory tm = createTranslationMemory();

    txTemplate.executeWithoutResult(
        status -> {
          createTranslationUnits.execute(tm.getId(), createCommand("marker-rollback"));
          status.setRollbackOnly();
          verifyNoInteractions(eventBus);
        });

    verifyNoInteractions(eventBus);
    assertThat(tuRepository.count()).isZero();
  }

  @Test
  void postCommitPublishFailureDoesNotRollbackCommittedWrite() {
    TranslationMemory tm = createTranslationMemory();
    doThrow(new IllegalStateException("publish failed"))
        .when(eventBus)
        .publish(any(TranslationUnitCreatedEvent.class));

    assertThatCode(
            () ->
                txTemplate.executeWithoutResult(
                    status ->
                        createTranslationUnits.execute(tm.getId(), createCommand("marker-fail"))))
        .doesNotThrowAnyException();

    verify(eventBus, times(1)).publish(any(TranslationUnitCreatedEvent.class));
    assertThat(tuRepository.count()).isEqualTo(1);
  }

  private TranslationMemory createTranslationMemory() {
    return tmRepository.save(new TranslationMemory("TM", "en-US", Set.of("ko-KR")));
  }

  private CreateTranslationUnitsCommand createCommand(String marker) {
    return new CreateTranslationUnitsCommand(
        List.of(
            new TranslationUnitInput(
                "tm_" + marker,
                "en-US",
                marker,
                Set.of(new VariantInput("ko-KR", "variant-" + marker)))));
  }
}

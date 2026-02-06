package com.catnib.poc.desktop.config;

import static org.assertj.core.api.Assertions.assertThat;

import com.catnib.poc.editor.dto.project.CreateProjectCommand;
import com.catnib.poc.editor.usecase.project.CreateProject;
import com.catnib.poc.tm.dto.tm.CreateTranslationMemoryCommand;
import com.catnib.poc.tm.usecase.tm.CreateTranslationMemory;
import java.lang.reflect.Method;
import java.util.Objects;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.transaction.interceptor.TransactionAttribute;
import org.springframework.transaction.interceptor.TransactionAttributeSource;

class DesktopTransactionAttributeSourceConfigTest {

  private final TransactionAttributeSource txAttributeSource =
      new DesktopTransactionAttributeSourceConfig().desktopTransactionAttributeSource();

  @Test
  @DisplayName("should infer tmTransactionManager for TM use cases with unqualified @Transactional")
  void shouldInferTmTransactionManagerForTmUseCase() throws NoSuchMethodException {
    Method method =
        CreateTranslationMemory.class.getMethod("execute", CreateTranslationMemoryCommand.class);

    TransactionAttribute attr =
        txAttributeSource.getTransactionAttribute(method, CreateTranslationMemory.class);

    TransactionAttribute resolvedAttr = Objects.requireNonNull(attr);
    assertThat(resolvedAttr.getQualifier()).isEqualTo("tmTransactionManager");
  }

  @Test
  @DisplayName(
      "should infer editorTransactionManager for editor use cases with unqualified @Transactional")
  void shouldInferEditorTransactionManagerForEditorUseCase() throws NoSuchMethodException {
    Method method = CreateProject.class.getMethod("execute", CreateProjectCommand.class);

    TransactionAttribute attr =
        txAttributeSource.getTransactionAttribute(method, CreateProject.class);

    TransactionAttribute resolvedAttr = Objects.requireNonNull(attr);
    assertThat(resolvedAttr.getQualifier()).isEqualTo("editorTransactionManager");
  }
}

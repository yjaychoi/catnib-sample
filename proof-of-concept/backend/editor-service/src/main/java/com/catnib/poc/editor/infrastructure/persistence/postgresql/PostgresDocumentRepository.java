package com.catnib.poc.editor.infrastructure.persistence.postgresql;

import com.catnib.poc.editor.domain.document.Document;
import com.catnib.poc.editor.domain.document.DocumentRepository;
import com.catnib.poc.platform.SaasCondition;
import jakarta.persistence.EntityManager;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import javax.sql.DataSource;
import org.springframework.context.annotation.Conditional;
import org.springframework.data.jpa.repository.support.SimpleJpaRepository;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import tools.jackson.databind.ObjectMapper;

/** PostgreSQL-specific implementation of {@link DocumentRepository}. */
@Repository
@Conditional(SaasCondition.class)
public class PostgresDocumentRepository extends SimpleJpaRepository<Document, UUID>
    implements DocumentRepository {

  private final JdbcTemplate jdbc;
  private final ObjectMapper objectMapper;

  public PostgresDocumentRepository(
      EntityManager em, DataSource dataSource, ObjectMapper objectMapper) {
    super(Document.class, em);
    this.jdbc = new JdbcTemplate(dataSource);
    this.objectMapper = objectMapper;
  }

  @Override
  public DocumentBootstrapResult bootstrapImportedDocument(
      UUID tenantId, UUID userId, Document document, DocumentBootstrapData bootstrapData) {
    UUID branchId = UUID.randomUUID();
    UUID segmentationId = UUID.randomUUID();

    jdbc.update(
        """
        INSERT INTO text_branches(
          id, tenant_id, document_id, language, branch_kind, active_segmentation_id,
          created_by_user_id, updated_by_user_id
        ) VALUES (?, ?, ?, ?, ?, ?, ?, ?)
        """,
        branchId,
        tenantId,
        document.getId(),
        bootstrapData.sourceLang(),
        "SOURCE",
        segmentationId,
        userId,
        userId);

    jdbc.update(
        """
        INSERT INTO segmentation_versions(
          id, tenant_id, branch_id, language, rule_profile_id, parent_segmentation_id,
          created_by_user_id, updated_by_user_id
        ) VALUES (?, ?, ?, ?, ?, ?, ?, ?)
        """,
        segmentationId,
        tenantId,
        branchId,
        bootstrapData.sourceLang(),
        "import:slot-bootstrap",
        null,
        userId,
        userId);

    int ordinal = 1;
    List<DocumentBootstrapSlot> reinsertionSlots = bootstrapData.reinsertionSlots();
    if (reinsertionSlots.isEmpty()) {
      throw new IllegalStateException(
          "Imported source package topology contained no reinsertion slots");
    }
    for (DocumentBootstrapSlot slot : reinsertionSlots) {
      String sourceText = slot.sourcePlainText();
      int canonicalLength = sourceText.codePointCount(0, sourceText.length());
      jdbc.update(
          """
          INSERT INTO branch_slot_content(
            id, tenant_id, branch_id, reinsertion_slot_id, tokens_json, plain_text_cache,
            created_by_user_id, updated_by_user_id
          ) VALUES (?, ?, ?, ?, ?, ?, ?, ?)
          """,
          UUID.randomUUID(),
          tenantId,
          branchId,
          slot.reinsertionSlotId(),
          tokensJson(slot.reinsertionSlotId(), sourceText, canonicalLength),
          sourceText,
          userId,
          userId);
      jdbc.update(
          """
          INSERT INTO segments(
            id, tenant_id, segmentation_id, ordinal, start_reinsertion_slot_id, start_token_offset,
            end_reinsertion_slot_id, end_token_offset, status, source_text_cache,
            created_by_user_id, updated_by_user_id
          ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
          """,
          UUID.randomUUID(),
          tenantId,
          segmentationId,
          ordinal++,
          slot.reinsertionSlotId(),
          0,
          slot.reinsertionSlotId(),
          canonicalLength,
          "NEW",
          sourceText,
          userId,
          userId);
    }

    return new DocumentBootstrapResult(branchId, segmentationId, reinsertionSlots.size());
  }

  private String tokensJson(UUID slotId, String sourceText, int canonicalLength) {
    try {
      return objectMapper.writeValueAsString(
          List.of(
              Map.of(
                  "id",
                  "tok-" + slotId + "-0",
                  "value",
                  sourceText,
                  "startOffset",
                  0,
                  "endOffset",
                  canonicalLength)));
    } catch (Exception e) {
      throw new IllegalStateException("Failed to serialize branch slot bootstrap tokens", e);
    }
  }
}

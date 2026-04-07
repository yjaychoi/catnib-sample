package com.catnib.poc.documentio.usecase.imports;

import com.catnib.poc.contracts.documentio.GetSourcePackageTopologyResponse;
import com.catnib.poc.contracts.documentio.PackagePartSummary;
import com.catnib.poc.contracts.documentio.ReinsertionSlotSummary;
import com.catnib.poc.documentio.okapi.AnchorKeys;
import com.catnib.poc.documentio.okapi.CapturedTextUnit;
import com.catnib.poc.documentio.okapi.OpenXmlBoundaryEnhancer.SignalState;
import com.catnib.poc.documentio.okapi.SourceInlineTagBinding;
import com.catnib.poc.platform.exception.ResourceNotFoundException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.ObjectMapper;

/** JDBC persistence for IO-owned source-package topology. */
@Service
public class DocumentIoStore {

  private static final String PUBLIC_EVENT = "PUBLIC_EVENT";
  private static final String IMPORT_ENHANCER = "IMPORT_ENHANCER";
  private static final String RESOLVED = "RESOLVED";
  private static final String UNAVAILABLE = "UNAVAILABLE";
  private static final String UNRESOLVED = "UNRESOLVED";

  private final JdbcTemplate jdbcTemplate;
  private final ObjectMapper objectMapper;
  private final DocumentIoJdbcSupport jdbcSupport;

  DocumentIoStore(
      @org.springframework.beans.factory.annotation.Qualifier("documentIoJdbcTemplate")
          JdbcTemplate jdbcTemplate,
      ObjectMapper objectMapper,
      DocumentIoJdbcSupport jdbcSupport) {
    this.jdbcTemplate = jdbcTemplate;
    this.objectMapper = objectMapper;
    this.jdbcSupport = jdbcSupport;
  }

  public record SourcePackageRecord(
      UUID sourcePackageId,
      UUID projectId,
      String documentName,
      String sourceLang,
      @org.jspecify.annotations.Nullable String targetLang,
      String formatKind,
      String sourceBlobKey) {}

  public record RequestedMaterializedSlot(UUID reinsertionSlotId, String targetText) {}

  public record ExportArtifactRecord(
      UUID exportArtifactId,
      @org.jspecify.annotations.Nullable UUID documentId,
      @org.jspecify.annotations.Nullable UUID translationStepId,
      UUID projectId,
      UUID sourcePackageId,
      String targetLang,
      String fileName,
      String blobKey,
      String artifactChecksum,
      long artifactSizeBytes) {}

  @Transactional
  public void persistImportedSourcePackage(
      UUID sourcePackageId,
      UUID tenantId,
      UUID userId,
      UUID projectId,
      String documentName,
      String sourceLang,
      String targetLang,
      String formatKind,
      String sourceBlobKey,
      String skeletonChecksum,
      String filterConfigPayload,
      String filterConfigFingerprint,
      String filterProfileFingerprint,
      String okapiArtifactFingerprint,
      List<CapturedTextUnit> capturedTextUnits,
      Map<String, Map<String, SignalState>> enhancerSignalsByAnchorKey) {
    insertSourcePackage(
        sourcePackageId,
        tenantId,
        userId,
        projectId,
        documentName,
        sourceLang,
        targetLang,
        formatKind,
        sourceBlobKey,
        skeletonChecksum,
        filterConfigPayload,
        filterConfigFingerprint,
        filterProfileFingerprint,
        okapiArtifactFingerprint);

    LinkedHashMap<String, LinkedHashSet<String>> groupPathsBySubdocument = new LinkedHashMap<>();
    LinkedHashMap<String, UUID> partIdsBySubdocument = new LinkedHashMap<>();
    for (CapturedTextUnit textUnit : capturedTextUnits) {
      groupPathsBySubdocument.computeIfAbsent(
          textUnit.subdocumentName(), ignored -> new LinkedHashSet<>());
      String groupPath = normalizeGroupPath(textUnit.groupPath());
      if (!groupPath.isBlank()) {
        groupPathsBySubdocument.get(textUnit.subdocumentName()).add(groupPath);
      }
    }

    int partOrdinal = 1;
    for (Map.Entry<String, LinkedHashSet<String>> entry : groupPathsBySubdocument.entrySet()) {
      UUID partId = UUID.randomUUID();
      partIdsBySubdocument.put(entry.getKey(), partId);
      jdbcTemplate.update(
          """
          INSERT INTO package_parts(
            id, tenant_id, source_package_id, ordinal, name, diagnostic_scope_json,
            created_by_user_id, updated_by_user_id
          ) VALUES (?, ?, ?, ?, ?, ?, ?, ?)
          """,
          jdbcSupport.uuidParam(partId),
          jdbcSupport.uuidParam(tenantId),
          jdbcSupport.uuidParam(sourcePackageId),
          partOrdinal++,
          entry.getKey(),
          toJson(diagnosticScopeJson(entry.getValue())),
          jdbcSupport.uuidParam(userId),
          jdbcSupport.uuidParam(userId));
    }

    for (int i = 0; i < capturedTextUnits.size(); i++) {
      CapturedTextUnit textUnit = capturedTextUnits.get(i);
      UUID slotId = UUID.randomUUID();
      UUID partId = partIdsBySubdocument.get(textUnit.subdocumentName());
      if (partId == null) {
        throw new IllegalStateException(
            "Missing package part for subdocument " + textUnit.subdocumentName());
      }
      String before = i == 0 ? "NONE" : "HARD";
      String after = i == capturedTextUnits.size() - 1 ? "NONE" : "HARD";
      jdbcTemplate.update(
          """
          INSERT INTO reinsertion_slots(
            id, tenant_id, package_part_id, ordinal, boundary_before, boundary_after,
            source_plain_text, source_coded_text, source_fingerprint, fmt_reinsertion_capable,
            created_by_user_id, updated_by_user_id
          ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
          """,
          jdbcSupport.uuidParam(slotId),
          jdbcSupport.uuidParam(tenantId),
          jdbcSupport.uuidParam(partId),
          textUnit.ordinalInSubdocument(),
          before,
          after,
          textUnit.sourcePlainText(),
          textUnit.sourceCodedText(),
          textUnit.sourceFingerprint(),
          textUnit.fmtReinsertionCapable(),
          jdbcSupport.uuidParam(userId),
          jdbcSupport.uuidParam(userId));

      String anchorKey =
          AnchorKeys.from(
              textUnit.subdocumentName(),
              textUnit.tuId(),
              textUnit.parentId(),
              textUnit.parentResourceType(),
              textUnit.referent());
      jdbcTemplate.update(
          """
          INSERT INTO reinsertion_slot_anchors(
            tenant_id, reinsertion_slot_id, source_package_id, anchor_key, subdocument_name, tu_id,
            parent_resource_id, parent_resource_type, is_referent, reference_count,
            ordinal_in_subdocument, created_by_user_id, updated_by_user_id
          ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
          """,
          jdbcSupport.uuidParam(tenantId),
          jdbcSupport.uuidParam(slotId),
          jdbcSupport.uuidParam(sourcePackageId),
          anchorKey,
          textUnit.subdocumentName(),
          textUnit.tuId(),
          textUnit.parentId(),
          textUnit.parentResourceType(),
          textUnit.referent(),
          textUnit.referenceCount(),
          textUnit.ordinalInSubdocument(),
          jdbcSupport.uuidParam(userId),
          jdbcSupport.uuidParam(userId));

      int bindingOrdinal = 1;
      for (SourceInlineTagBinding binding : textUnit.sourceInlineTagBindings()) {
        jdbcTemplate.update(
            """
            INSERT INTO reinsertion_slot_inline_bindings(
              tenant_id, reinsertion_slot_id, binding_ordinal, raw_token, kind, shape,
              semantic_key, semantic_value, source_code_id, created_by_user_id, updated_by_user_id
            ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
            """,
            jdbcSupport.uuidParam(tenantId),
            jdbcSupport.uuidParam(slotId),
            bindingOrdinal++,
            binding.rawToken(),
            binding.kind().name(),
            binding.shape().name(),
            binding.semanticKey(),
            binding.semanticValue(),
            binding.sourceCodeId(),
            jdbcSupport.uuidParam(userId),
            jdbcSupport.uuidParam(userId));
      }

      for (BoundarySignalState signal :
          deriveBoundarySignals(formatKind, textUnit, enhancerSignalsByAnchorKey.get(anchorKey))) {
        jdbcTemplate.update(
            """
            INSERT INTO reinsertion_slot_boundary_signals(
              tenant_id, reinsertion_slot_id, signal_name, resolved_value, provenance, availability,
              created_by_user_id, updated_by_user_id
            ) VALUES (?, ?, ?, ?, ?, ?, ?, ?)
            """,
            jdbcSupport.uuidParam(tenantId),
            jdbcSupport.uuidParam(slotId),
            signal.signalName(),
            signal.resolvedValue(),
            signal.provenance(),
            signal.availability(),
            jdbcSupport.uuidParam(userId),
            jdbcSupport.uuidParam(userId));
      }
    }
  }

  @Transactional(readOnly = true)
  public GetSourcePackageTopologyResponse loadTopology(UUID tenantId, UUID sourcePackageId) {
    List<Map<String, Object>> packages =
        jdbcTemplate.queryForList(
            """
            SELECT id, source_lang, format_kind
            FROM source_packages
            WHERE tenant_id = ? AND id = ?
            """,
            jdbcSupport.uuidParam(tenantId),
            jdbcSupport.uuidParam(sourcePackageId));
    if (packages.isEmpty()) {
      throw new ResourceNotFoundException("Source package not found");
    }
    Map<String, Object> sourcePackageRow = packages.getFirst();

    List<Map<String, Object>> partRows =
        jdbcTemplate.queryForList(
            """
            SELECT id, name, ordinal
            FROM package_parts
            WHERE tenant_id = ? AND source_package_id = ?
            ORDER BY ordinal
            """,
            jdbcSupport.uuidParam(tenantId),
            jdbcSupport.uuidParam(sourcePackageId));

    List<Map<String, Object>> slotRows =
        jdbcTemplate.queryForList(
            """
            SELECT rs.id,
                   rs.package_part_id,
                   rs.ordinal,
                   rs.boundary_before,
                   rs.boundary_after,
                   rs.source_plain_text,
                   rs.source_coded_text,
                   rs.source_fingerprint,
                   rs.fmt_reinsertion_capable,
                   rsa.tu_id AS string_id
            FROM reinsertion_slots rs
            JOIN package_parts pp
              ON pp.tenant_id = rs.tenant_id
             AND pp.id = rs.package_part_id
            JOIN reinsertion_slot_anchors rsa
              ON rsa.tenant_id = rs.tenant_id
             AND rsa.reinsertion_slot_id = rs.id
            WHERE rs.tenant_id = ? AND pp.source_package_id = ?
            ORDER BY pp.ordinal, rs.ordinal
            """,
            jdbcSupport.uuidParam(tenantId),
            jdbcSupport.uuidParam(sourcePackageId));

    Map<UUID, List<ReinsertionSlotSummary>> slotsByPartId = new LinkedHashMap<>();
    for (Map<String, Object> slotRow : slotRows) {
      UUID partId = jdbcSupport.requireUuid(slotRow, "package_part_id");
      slotsByPartId
          .computeIfAbsent(partId, ignored -> new ArrayList<>())
          .add(toSlotSummary(slotRow));
    }

    List<PackagePartSummary> partSummaries = new ArrayList<>(partRows.size());
    for (Map<String, Object> partRow : partRows) {
      UUID partId = jdbcSupport.requireUuid(partRow, "id");
      List<ReinsertionSlotSummary> slots = slotsByPartId.getOrDefault(partId, List.of());
      partSummaries.add(
          PackagePartSummary.newBuilder()
              .setPackagePartId(partId.toString())
              .setName(String.valueOf(partRow.get("name")))
              .setOrdinal(((Number) partRow.get("ordinal")).intValue())
              .setReinsertionSlotCount(slots.size())
              .addAllReinsertionSlots(slots)
              .build());
    }

    return GetSourcePackageTopologyResponse.newBuilder()
        .setSourcePackageId(sourcePackageId.toString())
        .setSourceLang(String.valueOf(sourcePackageRow.get("source_lang")))
        .setFormatKind(String.valueOf(sourcePackageRow.get("format_kind")))
        .addAllPackageParts(partSummaries)
        .build();
  }

  @Transactional
  public String deleteSourcePackage(UUID tenantId, UUID sourcePackageId) {
    List<Map<String, Object>> rows =
        jdbcTemplate.queryForList(
            """
            SELECT source_blob_key
            FROM source_packages
            WHERE tenant_id = ? AND id = ?
            """,
            jdbcSupport.uuidParam(tenantId),
            jdbcSupport.uuidParam(sourcePackageId));
    if (rows.isEmpty()) {
      throw new ResourceNotFoundException("Source package not found");
    }
    String sourceBlobKey = String.valueOf(rows.getFirst().get("source_blob_key"));
    jdbcTemplate.update(
        "DELETE FROM source_packages WHERE tenant_id = ? AND id = ?",
        jdbcSupport.uuidParam(tenantId),
        jdbcSupport.uuidParam(sourcePackageId));
    return sourceBlobKey;
  }

  @Transactional(readOnly = true)
  public SourcePackageRecord requireSourcePackage(UUID tenantId, UUID sourcePackageId) {
    List<Map<String, @Nullable Object>> rows =
        jdbcTemplate.queryForList(
            """
            SELECT id, project_id, name, source_lang, target_lang, format_kind, source_blob_key
            FROM source_packages
            WHERE tenant_id = ? AND id = ?
            """,
            jdbcSupport.uuidParam(tenantId),
            jdbcSupport.uuidParam(sourcePackageId));
    if (rows.isEmpty()) {
      throw new ResourceNotFoundException("Source package not found");
    }
    Map<String, @Nullable Object> row = rows.getFirst();
    return new SourcePackageRecord(
        jdbcSupport.requireUuid(row, "id"),
        jdbcSupport.requireUuid(row, "project_id"),
        requireText(row, "name"),
        requireText(row, "source_lang"),
        nullableText(row, "target_lang"),
        requireText(row, "format_kind"),
        requireText(row, "source_blob_key"));
  }

  @Transactional(readOnly = true)
  public int countReinsertionSlots(UUID tenantId, UUID sourcePackageId) {
    Integer count =
        jdbcTemplate.queryForObject(
            """
            SELECT COUNT(*)
            FROM reinsertion_slots rs
            JOIN package_parts pp
              ON pp.tenant_id = rs.tenant_id
             AND pp.id = rs.package_part_id
            WHERE rs.tenant_id = ? AND pp.source_package_id = ?
            """,
            Integer.class,
            jdbcSupport.uuidParam(tenantId),
            jdbcSupport.uuidParam(sourcePackageId));
    return count == null ? 0 : count;
  }

  @Transactional(readOnly = true)
  public Map<String, com.catnib.poc.documentio.okapi.ApplyTargetStep.ReinsertionBinding>
      loadExportBindings(
          UUID tenantId,
          UUID sourcePackageId,
          List<RequestedMaterializedSlot> requestedMaterializedSlots) {
    if (requestedMaterializedSlots.isEmpty()) {
      return Map.of();
    }

    List<Object> params = new ArrayList<>();
    params.add(jdbcSupport.uuidParam(tenantId));
    params.add(jdbcSupport.uuidParam(sourcePackageId));
    requestedMaterializedSlots.stream()
        .map(RequestedMaterializedSlot::reinsertionSlotId)
        .map(jdbcSupport::uuidParam)
        .forEach(params::add);

    String sql =
        """
        SELECT rs.id AS reinsertion_slot_id,
               rs.source_fingerprint,
               rs.fmt_reinsertion_capable,
               rsa.anchor_key,
               rib.binding_ordinal,
               rib.raw_token,
               rib.kind,
               rib.shape,
               rib.semantic_key,
               rib.semantic_value,
               rib.source_code_id
        FROM reinsertion_slots rs
        JOIN package_parts pp
          ON pp.tenant_id = rs.tenant_id
         AND pp.id = rs.package_part_id
        JOIN reinsertion_slot_anchors rsa
          ON rsa.tenant_id = rs.tenant_id
         AND rsa.reinsertion_slot_id = rs.id
        LEFT JOIN reinsertion_slot_inline_bindings rib
          ON rib.tenant_id = rs.tenant_id
         AND rib.reinsertion_slot_id = rs.id
        WHERE rs.tenant_id = ?
          AND pp.source_package_id = ?
          AND rs.id IN (%s)
        ORDER BY rs.id, rib.binding_ordinal
        """
            .formatted(inClausePlaceholders(requestedMaterializedSlots.size()));

    List<Map<String, @Nullable Object>> rows = jdbcTemplate.queryForList(sql, params.toArray());
    Map<UUID, RequestedMaterializedSlot> requestedBySlotId = new LinkedHashMap<>();
    for (RequestedMaterializedSlot slot : requestedMaterializedSlots) {
      requestedBySlotId.put(slot.reinsertionSlotId(), slot);
    }

    LinkedHashMap<UUID, ExportBindingAccumulator> accumulators = new LinkedHashMap<>();
    for (Map<String, @Nullable Object> row : rows) {
      UUID slotId = jdbcSupport.requireUuid(row, "reinsertion_slot_id");
      RequestedMaterializedSlot requested = requestedBySlotId.get(slotId);
      if (requested == null) {
        continue;
      }
      ExportBindingAccumulator accumulator =
          accumulators.computeIfAbsent(
              slotId,
              ignored ->
                  new ExportBindingAccumulator(
                      requireText(row, "anchor_key"),
                      requireText(row, "source_fingerprint"),
                      requireBoolean(row, "fmt_reinsertion_capable"),
                      new ArrayList<>(),
                      requested.targetText()));

      if (row.get("binding_ordinal") instanceof Number) {
        accumulator
            .sourceInlineTagBindings()
            .add(
                new com.catnib.poc.documentio.okapi.SourceInlineTagBinding(
                    requireText(row, "raw_token"),
                    com.catnib.poc.documentio.okapi.SourceInlineTagBinding.Kind.valueOf(
                        requireText(row, "kind")),
                    com.catnib.poc.documentio.okapi.SourceInlineTagBinding.Shape.valueOf(
                        requireText(row, "shape")),
                    nullableText(row, "semantic_key"),
                    nullableText(row, "semantic_value"),
                    requireInt(row, "source_code_id")));
      }
    }

    Map<String, com.catnib.poc.documentio.okapi.ApplyTargetStep.ReinsertionBinding> bindings =
        new LinkedHashMap<>();
    for (Map.Entry<UUID, RequestedMaterializedSlot> entry : requestedBySlotId.entrySet()) {
      ExportBindingAccumulator accumulator = accumulators.get(entry.getKey());
      if (accumulator == null) {
        throw new ResourceNotFoundException(
            "Reinsertion slot "
                + entry.getKey()
                + " is out of scope for source package "
                + sourcePackageId);
      }
      bindings.put(
          accumulator.anchorKey(),
          new com.catnib.poc.documentio.okapi.ApplyTargetStep.ReinsertionBinding(
              accumulator.targetText(),
              accumulator.sourceFingerprint(),
              List.copyOf(accumulator.sourceInlineTagBindings())));
    }
    return bindings;
  }

  @Transactional
  public void insertExportArtifact(
      UUID exportArtifactId,
      UUID tenantId,
      UUID projectId,
      UUID documentId,
      UUID translationStepId,
      UUID sourcePackageId,
      String targetLang,
      String fileName,
      String blobKey,
      String artifactChecksum,
      long artifactSizeBytes,
      UUID userId) {
    jdbcTemplate.update(
        """
        INSERT INTO export_artifacts(
          id, tenant_id, document_id, translation_step_id, source_package_id, target_lang,
          file_name, blob_key, artifact_checksum, artifact_size_bytes, created_by_user_id,
          updated_by_user_id
        ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
        """,
        jdbcSupport.uuidParam(exportArtifactId),
        jdbcSupport.uuidParam(tenantId),
        jdbcSupport.uuidParam(documentId),
        jdbcSupport.uuidParam(translationStepId),
        jdbcSupport.uuidParam(sourcePackageId),
        targetLang,
        fileName,
        blobKey,
        artifactChecksum,
        artifactSizeBytes,
        jdbcSupport.uuidParam(userId),
        jdbcSupport.uuidParam(userId));
  }

  @Transactional(readOnly = true)
  public ExportArtifactRecord requireExportArtifact(UUID tenantId, UUID exportArtifactId) {
    return queryExportArtifact(
            """
            SELECT ea.id,
                   ea.document_id,
                   ea.translation_step_id,
                   sp.project_id,
                   ea.source_package_id,
                   ea.target_lang,
                   ea.file_name,
                   ea.blob_key,
                   ea.artifact_checksum,
                   ea.artifact_size_bytes
            FROM export_artifacts ea
            JOIN source_packages sp
              ON sp.tenant_id = ea.tenant_id
             AND sp.id = ea.source_package_id
            WHERE ea.tenant_id = ? AND ea.id = ?
            """,
            jdbcSupport.uuidParam(tenantId),
            jdbcSupport.uuidParam(exportArtifactId))
        .orElseThrow(() -> new ResourceNotFoundException("Export artifact not found"));
  }

  @Transactional(readOnly = true)
  public ExportArtifactRecord requireScopedExportArtifact(
      UUID tenantId,
      UUID projectId,
      UUID documentId,
      UUID translationStepId,
      UUID exportArtifactId) {
    return queryExportArtifact(
            """
            SELECT ea.id,
                   ea.document_id,
                   ea.translation_step_id,
                   sp.project_id,
                   ea.source_package_id,
                   ea.target_lang,
                   ea.file_name,
                   ea.blob_key,
                   ea.artifact_checksum,
                   ea.artifact_size_bytes
            FROM export_artifacts ea
            JOIN source_packages sp
              ON sp.tenant_id = ea.tenant_id
             AND sp.id = ea.source_package_id
            WHERE ea.tenant_id = ?
              AND ea.id = ?
              AND sp.project_id = ?
              AND ea.document_id = ?
              AND ea.translation_step_id = ?
            """,
            jdbcSupport.uuidParam(tenantId),
            jdbcSupport.uuidParam(exportArtifactId),
            jdbcSupport.uuidParam(projectId),
            jdbcSupport.uuidParam(documentId),
            jdbcSupport.uuidParam(translationStepId))
        .orElseThrow(() -> new ResourceNotFoundException("Export artifact not found"));
  }

  private void insertSourcePackage(
      UUID sourcePackageId,
      UUID tenantId,
      UUID userId,
      UUID projectId,
      String documentName,
      String sourceLang,
      String targetLang,
      String formatKind,
      String sourceBlobKey,
      String skeletonChecksum,
      String filterConfigPayload,
      String filterConfigFingerprint,
      String filterProfileFingerprint,
      String okapiArtifactFingerprint) {
    jdbcTemplate.update(
        """
        INSERT INTO source_packages(
          id, tenant_id, project_id, name, source_lang, target_lang, format_kind, source_blob_key,
          skeleton_checksum, okapi_version, okapi_artifact_fingerprint, filter_id, filter_config_id,
          filter_config_payload, filter_config_fingerprint, filter_profile_fingerprint,
          created_by_user_id, updated_by_user_id
        ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
        """,
        jdbcSupport.uuidParam(sourcePackageId),
        jdbcSupport.uuidParam(tenantId),
        jdbcSupport.uuidParam(projectId),
        documentName,
        sourceLang,
        targetLang,
        formatKind,
        sourceBlobKey,
        skeletonChecksum,
        com.catnib.poc.documentio.okapi.OkapiRuntimeSupport.OKAPI_VERSION,
        okapiArtifactFingerprint,
        com.catnib.poc.documentio.okapi.OkapiRuntimeSupport.FILTER_ID,
        com.catnib.poc.documentio.okapi.OkapiRuntimeSupport.FILTER_CONFIG_ID,
        filterConfigPayload,
        filterConfigFingerprint,
        filterProfileFingerprint,
        jdbcSupport.uuidParam(userId),
        jdbcSupport.uuidParam(userId));
  }

  private ReinsertionSlotSummary toSlotSummary(Map<String, Object> row) {
    return ReinsertionSlotSummary.newBuilder()
        .setReinsertionSlotId(jdbcSupport.requireUuid(row, "id").toString())
        .setOrdinal(((Number) row.get("ordinal")).intValue())
        .setBoundaryBefore(String.valueOf(row.get("boundary_before")))
        .setBoundaryAfter(String.valueOf(row.get("boundary_after")))
        .setSourcePlainText(String.valueOf(row.get("source_plain_text")))
        .setSourceCodedText(String.valueOf(row.get("source_coded_text")))
        .setSourceFingerprint(String.valueOf(row.get("source_fingerprint")))
        .setFmtReinsertionCapable(Boolean.TRUE.equals(row.get("fmt_reinsertion_capable")))
        .setStringId(String.valueOf(row.get("string_id")))
        .build();
  }

  private List<BoundarySignalState> deriveBoundarySignals(
      String formatKind, CapturedTextUnit textUnit, Map<String, SignalState> enhancerSignals) {
    List<BoundarySignalState> boundarySignals = new ArrayList<>();
    switch (formatKind.toLowerCase(Locale.ROOT)) {
      case "xlsx" -> {
        String sheet = property(textUnit.properties(), "sheetName", "xlsxSheetName", "sheet");
        String cell = property(textUnit.properties(), "cellReference", "xlsxCellReference", "cell");
        boundarySignals.add(publicEventSignal("xlsxSheetName", sheet));
        boundarySignals.add(publicEventSignal("xlsxCellReference", cell));
      }
      case "pptx" -> boundarySignals.add(enhancerSignal(enhancerSignals, "frameContainerKey"));
      case "docx" -> {
        boundarySignals.add(enhancerSignal(enhancerSignals, "docxCellScopeKey"));
        boundarySignals.add(enhancerSignal(enhancerSignals, "docxJoinScopeKey"));
      }
      default -> {}
    }
    return List.copyOf(boundarySignals);
  }

  private BoundarySignalState publicEventSignal(String signalName, String value) {
    if (value != null && !value.isBlank()) {
      return new BoundarySignalState(signalName, value, PUBLIC_EVENT, RESOLVED);
    }
    return new BoundarySignalState(signalName, null, PUBLIC_EVENT, UNAVAILABLE);
  }

  private BoundarySignalState enhancerSignal(Map<String, SignalState> signals, String signalName) {
    SignalState signal = signals == null ? null : signals.get(signalName);
    if (signal == null) {
      return new BoundarySignalState(signalName, null, IMPORT_ENHANCER, UNRESOLVED);
    }
    return new BoundarySignalState(
        signalName, signal.value(), signal.provenance(), signal.availability());
  }

  private String property(Map<String, String> properties, String... keys) {
    for (String key : keys) {
      String value = properties.get(key);
      if (value != null && !value.isBlank()) {
        return value;
      }
    }
    return null;
  }

  private Map<String, Object> diagnosticScopeJson(LinkedHashSet<String> groupPaths) {
    if (groupPaths.isEmpty()) {
      return Map.of();
    }
    List<String> ordered = List.copyOf(groupPaths);
    Map<String, Object> json = new LinkedHashMap<>();
    json.put("groupPath", ordered.getFirst());
    json.put("groupPaths", ordered);
    return json;
  }

  private String normalizeGroupPath(String groupPath) {
    return groupPath == null ? "" : groupPath.trim();
  }

  private String toJson(@org.jspecify.annotations.Nullable Object value) {
    if (value == null) {
      return null;
    }
    try {
      return objectMapper.writeValueAsString(value);
    } catch (Exception e) {
      throw new IllegalStateException("Failed to serialize source-package topology metadata", e);
    }
  }

  private record BoundarySignalState(
      String signalName, String resolvedValue, String provenance, String availability) {}

  private record ExportBindingAccumulator(
      String anchorKey,
      String sourceFingerprint,
      boolean fmtReinsertionCapable,
      List<com.catnib.poc.documentio.okapi.SourceInlineTagBinding> sourceInlineTagBindings,
      String targetText) {}

  private Optional<ExportArtifactRecord> queryExportArtifact(String sql, Object... params) {
    List<Map<String, @Nullable Object>> rows = jdbcTemplate.queryForList(sql, params);
    if (rows.isEmpty()) {
      return Optional.empty();
    }
    Map<String, @Nullable Object> row = rows.getFirst();
    return Optional.of(
        new ExportArtifactRecord(
            jdbcSupport.requireUuid(row, "id"),
            nullableUuid(row, "document_id"),
            nullableUuid(row, "translation_step_id"),
            jdbcSupport.requireUuid(row, "project_id"),
            jdbcSupport.requireUuid(row, "source_package_id"),
            requireText(row, "target_lang"),
            requireText(row, "file_name"),
            requireText(row, "blob_key"),
            requireText(row, "artifact_checksum"),
            requireLong(row, "artifact_size_bytes")));
  }

  private @org.jspecify.annotations.Nullable UUID nullableUuid(
      Map<String, @Nullable Object> row, String column) {
    Object value = row.get(column);
    if (value == null) {
      return null;
    }
    if (jdbcSupport.isSqlite()) {
      return com.catnib.poc.platform.jdbc.RowValueExtractor.requireUuidFromBytes(row, column);
    }
    return com.catnib.poc.platform.jdbc.RowValueExtractor.requireUuid(row, column);
  }

  private String requireText(Map<String, @Nullable Object> row, String column) {
    Object value = row.get(column);
    if (!(value instanceof String text)) {
      throw new IllegalStateException(column + " must not be null");
    }
    return text;
  }

  private @org.jspecify.annotations.Nullable String nullableText(
      Map<String, @Nullable Object> row, String column) {
    Object value = row.get(column);
    return value instanceof String text ? text : null;
  }

  private boolean requireBoolean(Map<String, @Nullable Object> row, String column) {
    Object value = row.get(column);
    if (value instanceof Boolean bool) {
      return bool;
    }
    if (value instanceof Number number) {
      return number.intValue() != 0;
    }
    throw new IllegalStateException(column + " must not be null");
  }

  private int requireInt(Map<String, @Nullable Object> row, String column) {
    Object value = row.get(column);
    if (value instanceof Number number) {
      return number.intValue();
    }
    throw new IllegalStateException(column + " must not be null");
  }

  private long requireLong(Map<String, @Nullable Object> row, String column) {
    Object value = row.get(column);
    if (value instanceof Number number) {
      return number.longValue();
    }
    throw new IllegalStateException(column + " must not be null");
  }

  private String inClausePlaceholders(int count) {
    return String.join(",", java.util.Collections.nCopies(count, "?"));
  }
}

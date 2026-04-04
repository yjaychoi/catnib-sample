package com.catnib.poc.editor.domain.document;

import com.catnib.poc.platform.jpa.BaseEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Objects;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import tools.jackson.databind.json.JsonMapper;

/** Segmentation-owned metadata for one document-editor segment row. */
@Entity
@Table(name = "segment_annotations")
public class SegmentAnnotation extends BaseEntity {

  private static final JsonMapper JSON_MAPPER = JsonMapper.builder().build();

  @Id private UUID id = UUID.randomUUID();

  @Column(name = "segment_id", nullable = false)
  private UUID segmentId;

  @Column private @Nullable String scene;

  @Column private @Nullable String speaker;

  @Column private @Nullable String listener;

  @Column private @Nullable String politeness;

  @Column private @Nullable String period;

  @Column(name = "labels_json", nullable = false)
  private String labelsJson = "[]";

  @SuppressWarnings("NullAway.Init")
  protected SegmentAnnotation() {}

  public SegmentAnnotation(
      UUID segmentId,
      @Nullable String scene,
      @Nullable String speaker,
      @Nullable String listener,
      @Nullable String politeness,
      @Nullable String period,
      List<String> labels) {
    this.segmentId = Objects.requireNonNull(segmentId, "segmentId must not be null");
    update(scene, speaker, listener, politeness, period, labels);
  }

  public UUID getId() {
    return id;
  }

  public UUID getSegmentId() {
    return segmentId;
  }

  public @Nullable String getScene() {
    return scene;
  }

  public @Nullable String getSpeaker() {
    return speaker;
  }

  public @Nullable String getListener() {
    return listener;
  }

  public @Nullable String getPoliteness() {
    return politeness;
  }

  public @Nullable String getPeriod() {
    return period;
  }

  public List<String> getLabels() {
    try {
      return List.copyOf(
          JSON_MAPPER.readValue(
              labelsJson,
              JSON_MAPPER.getTypeFactory().constructCollectionType(List.class, String.class)));
    } catch (Exception e) {
      throw new IllegalStateException("Failed to deserialize segment annotation labels", e);
    }
  }

  public void update(
      @Nullable String scene,
      @Nullable String speaker,
      @Nullable String listener,
      @Nullable String politeness,
      @Nullable String period,
      List<String> labels) {
    this.scene = normalizeNullable(scene);
    this.speaker = normalizeNullable(speaker);
    this.listener = normalizeNullable(listener);
    this.politeness = normalizeNullable(politeness);
    this.period = normalizeNullable(period);
    this.labelsJson = serializeLabels(labels);
  }

  private static @Nullable String normalizeNullable(@Nullable String value) {
    if (value == null) {
      return null;
    }
    String normalized = value.trim();
    return normalized.isEmpty() ? null : normalized;
  }

  private static String serializeLabels(List<String> labels) {
    Objects.requireNonNull(labels, "labels must not be null");
    LinkedHashSet<String> normalized = new LinkedHashSet<>();
    for (String label : labels) {
      String trimmed = Objects.requireNonNull(label, "label must not be null").trim();
      if (!trimmed.isEmpty()) {
        normalized.add(trimmed);
      }
    }
    try {
      return JSON_MAPPER.writeValueAsString(List.copyOf(normalized));
    } catch (Exception e) {
      throw new IllegalStateException("Failed to serialize segment annotation labels", e);
    }
  }
}

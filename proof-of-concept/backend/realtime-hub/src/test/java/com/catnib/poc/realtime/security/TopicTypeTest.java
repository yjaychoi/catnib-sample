package com.catnib.poc.realtime.security;

import static org.assertj.core.api.Assertions.assertThat;

import com.catnib.poc.common.event.ResourceTypes;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.Test;

/**
 * Unit tests for {@link TopicType} topic parsing and UUID validation.
 *
 * <p>Verifies that:
 *
 * <ul>
 *   <li>Valid UUID topics parse correctly
 *   <li>Invalid UUID topics are rejected (not parsed)
 *   <li>Topic types map to correct resource types
 * </ul>
 */
class TopicTypeTest {

  @Test
  void parse_validTranslationMemoryTopic_returnsTopicInfo() {
    // Given
    UUID tmId = UUID.randomUUID();
    String destination = "/topic/tm/" + tmId;

    // When
    Optional<TopicType.TopicInfo> result = TopicType.parse(destination);

    // Then
    assertThat(result).isPresent();
    assertThat(result.get().type()).isEqualTo(TopicType.TRANSLATION_MEMORY);
    assertThat(result.get().resourceId()).isEqualTo(tmId.toString());
  }

  @Test
  void parse_validDocumentTopic_returnsTopicInfo() {
    // Given
    UUID documentId = UUID.randomUUID();
    String destination = "/topic/document/" + documentId;

    // When
    Optional<TopicType.TopicInfo> result = TopicType.parse(destination);

    // Then
    assertThat(result).isPresent();
    assertThat(result.get().type()).isEqualTo(TopicType.DOCUMENT);
    assertThat(result.get().resourceId()).isEqualTo(documentId.toString());
  }

  @Test
  void parse_validProjectTopic_returnsTopicInfo() {
    UUID projectId = UUID.randomUUID();
    String destination = "/topic/project/" + projectId;

    Optional<TopicType.TopicInfo> result = TopicType.parse(destination);

    assertThat(result).isPresent();
    assertThat(result.get().type()).isEqualTo(TopicType.PROJECT);
    assertThat(result.get().resourceId()).isEqualTo(projectId.toString());
  }

  @Test
  void parse_invalidUuidFormat_returnsEmpty() {
    // Given - various invalid UUID formats
    String[] invalidDestinations = {
      "/topic/tm/not-a-uuid",
      "/topic/tm/123",
      "/topic/tm/invalid-uuid-format",
      "/topic/tm/00000000-0000-0000-0000", // incomplete UUID
      "/topic/document/malformed"
    };

    // When/Then
    for (String destination : invalidDestinations) {
      Optional<TopicType.TopicInfo> result = TopicType.parse(destination);
      assertThat(result).as("Should reject invalid UUID: %s", destination).isEmpty();
    }
  }

  @Test
  void parse_emptyResourceId_returnsEmpty() {
    // Given
    String destination = "/topic/tm/";

    // When
    Optional<TopicType.TopicInfo> result = TopicType.parse(destination);

    // Then
    assertThat(result).isEmpty();
  }

  @Test
  void parse_nestedPath_returnsEmpty() {
    // Given - resource ID cannot contain slashes
    UUID tmId = UUID.randomUUID();
    String destination = "/topic/tm/" + tmId + "/nested";

    // When
    Optional<TopicType.TopicInfo> result = TopicType.parse(destination);

    // Then
    assertThat(result).isEmpty();
  }

  @Test
  void parse_unknownTopicType_returnsEmpty() {
    // Given
    UUID id = UUID.randomUUID();
    String destination = "/topic/unknown/" + id;

    // When
    Optional<TopicType.TopicInfo> result = TopicType.parse(destination);

    // Then
    assertThat(result).isEmpty();
  }

  @Test
  @SuppressWarnings("NullAway")
  void parse_nullDestination_returnsEmpty() {
    // When
    Optional<TopicType.TopicInfo> result = TopicType.parse(null);

    // Then
    assertThat(result).isEmpty();
  }

  @Test
  void parse_missingTopicPrefix_returnsEmpty() {
    // Given
    UUID tmId = UUID.randomUUID();
    String destination = "/tm/" + tmId;

    // When
    Optional<TopicType.TopicInfo> result = TopicType.parse(destination);

    // Then
    assertThat(result).isEmpty();
  }

  @Test
  void topicType_resourceTypeMappings_areCorrect() {
    // Verify that each TopicType maps to the correct ResourceType
    assertThat(TopicType.TRANSLATION_MEMORY.resourceType())
        .isEqualTo(ResourceTypes.TRANSLATION_MEMORY);
    assertThat(TopicType.PROJECT.resourceType()).isEqualTo(ResourceTypes.PROJECT);
    assertThat(TopicType.DOCUMENT.resourceType()).isEqualTo(ResourceTypes.DOCUMENT);
  }

  @Test
  void topicType_pathPrefixMappings_areCorrect() {
    // Verify that each TopicType has the expected path prefix
    assertThat(TopicType.TRANSLATION_MEMORY.pathPrefix()).isEqualTo("tm");
    assertThat(TopicType.PROJECT.pathPrefix()).isEqualTo("project");
    assertThat(TopicType.DOCUMENT.pathPrefix()).isEqualTo("document");
  }
}

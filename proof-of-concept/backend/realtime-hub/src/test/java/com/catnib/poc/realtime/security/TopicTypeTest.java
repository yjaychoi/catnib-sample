package com.catnib.poc.realtime.security;

import static org.assertj.core.api.Assertions.assertThat;

import com.catnib.poc.common.event.ResourceTypes;
import org.junit.jupiter.api.Test;

/** Unit tests for {@link TopicType} metadata. */
class TopicTypeTest {

  @Test
  void topicType_resourceTypeMappings_areCorrect() {
    assertThat(TopicType.TRANSLATION_MEMORY.resourceType())
        .isEqualTo(ResourceTypes.TRANSLATION_MEMORY);
    assertThat(TopicType.PROJECT.resourceType()).isEqualTo(ResourceTypes.PROJECT);
    assertThat(TopicType.DOCUMENT.resourceType()).isEqualTo(ResourceTypes.DOCUMENT);
  }

  @Test
  void topicType_pathPrefixMappings_areCorrect() {
    assertThat(TopicType.TRANSLATION_MEMORY.pathPrefix()).isEqualTo("tm");
    assertThat(TopicType.PROJECT.pathPrefix()).isEqualTo("project");
    assertThat(TopicType.DOCUMENT.pathPrefix()).isEqualTo("document");
  }
}

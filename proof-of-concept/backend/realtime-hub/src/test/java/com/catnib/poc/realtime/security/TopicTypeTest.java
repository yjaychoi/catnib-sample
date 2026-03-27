package com.catnib.poc.realtime.security;

import static org.assertj.core.api.Assertions.assertThat;

import com.catnib.poc.platform.authz.ResourceType;
import org.junit.jupiter.api.Test;

/** Unit tests for {@link TopicType} metadata. */
class TopicTypeTest {

  @Test
  void topicType_resourceTypeMappings_areCorrect() {
    assertThat(TopicType.TRANSLATION_MEMORY.resourceType())
        .isEqualTo(ResourceType.TRANSLATION_MEMORY);
    assertThat(TopicType.PROJECT.resourceType()).isEqualTo(ResourceType.PROJECT);
    assertThat(TopicType.DOCUMENT.resourceType()).isEqualTo(ResourceType.DOCUMENT);
  }

  @Test
  void topicType_pathPrefixMappings_areCorrect() {
    assertThat(TopicType.TRANSLATION_MEMORY.pathPrefix()).isEqualTo("tm");
    assertThat(TopicType.PROJECT.pathPrefix()).isEqualTo("project");
    assertThat(TopicType.DOCUMENT.pathPrefix()).isEqualTo("document");
  }
}

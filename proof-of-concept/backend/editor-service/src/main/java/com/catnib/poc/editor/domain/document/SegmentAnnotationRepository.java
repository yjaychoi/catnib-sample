package com.catnib.poc.editor.domain.document;

import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.repository.NoRepositoryBean;

/** Repository for {@link SegmentAnnotation} persistence operations. */
@NoRepositoryBean
public interface SegmentAnnotationRepository extends JpaRepository<SegmentAnnotation, UUID> {

  /** Finds the annotation row for a segment when one exists. */
  Optional<SegmentAnnotation> findBySegmentId(UUID segmentId);
}

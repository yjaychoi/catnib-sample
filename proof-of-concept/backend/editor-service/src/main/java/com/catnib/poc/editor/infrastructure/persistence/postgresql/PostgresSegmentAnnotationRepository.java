package com.catnib.poc.editor.infrastructure.persistence.postgresql;

import com.catnib.poc.editor.domain.document.SegmentAnnotation;
import com.catnib.poc.editor.domain.document.SegmentAnnotationRepository;
import com.catnib.poc.platform.SaasCondition;
import jakarta.persistence.EntityManager;
import jakarta.persistence.TypedQuery;
import java.util.List;
import java.util.UUID;
import javax.sql.DataSource;
import org.springframework.context.annotation.Conditional;
import org.springframework.data.jpa.repository.support.SimpleJpaRepository;
import org.springframework.stereotype.Repository;

/** PostgreSQL-specific implementation of {@link SegmentAnnotationRepository}. */
@Repository
@Conditional(SaasCondition.class)
public class PostgresSegmentAnnotationRepository
    extends SimpleJpaRepository<SegmentAnnotation, UUID> implements SegmentAnnotationRepository {

  private final EntityManager entityManager;

  @SuppressWarnings("unused")
  private final DataSource dataSource;

  public PostgresSegmentAnnotationRepository(EntityManager em, DataSource dataSource) {
    super(SegmentAnnotation.class, em);
    this.entityManager = em;
    this.dataSource = dataSource;
  }

  @Override
  public java.util.Optional<SegmentAnnotation> findBySegmentId(UUID segmentId) {
    TypedQuery<SegmentAnnotation> query =
        entityManager
            .createQuery(
                "select annotation from SegmentAnnotation annotation where annotation.segmentId = :segmentId",
                SegmentAnnotation.class)
            .setParameter("segmentId", segmentId);
    List<SegmentAnnotation> results = query.getResultList();
    return results.stream().findFirst();
  }
}

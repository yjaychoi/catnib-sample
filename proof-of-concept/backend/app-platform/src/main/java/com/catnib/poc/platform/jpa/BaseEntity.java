package com.catnib.poc.platform.jpa;

import jakarta.persistence.Column;
import jakarta.persistence.EntityListeners;
import jakarta.persistence.MappedSuperclass;
import jakarta.persistence.Version;
import java.time.Instant;
import java.util.UUID;
import org.hibernate.annotations.TenantId;
import org.springframework.data.annotation.CreatedBy;
import org.springframework.data.annotation.CreatedDate;
import org.springframework.data.annotation.LastModifiedBy;
import org.springframework.data.annotation.LastModifiedDate;
import org.springframework.data.jpa.domain.support.AuditingEntityListener;

/**
 * Base entity for all domain objects, providing standard audit fields and multi-tenancy support.
 *
 * <p>Includes:
 *
 * <ul>
 *   <li>Multi-tenancy via {@link TenantId}
 *   <li>Audit timestamps via {@link CreatedDate} and {@link LastModifiedDate}
 *   <li>Audit user IDs via {@link CreatedBy} and {@link LastModifiedBy}
 *   <li>Optimistic locking via {@link Version}
 * </ul>
 */
@MappedSuperclass
@EntityListeners(AuditingEntityListener.class)
public abstract class BaseEntity {

  @CreatedDate
  @Column(name = "created_at", nullable = false, updatable = false)
  private Instant createdAt;

  @LastModifiedDate
  @Column(name = "updated_at", nullable = false)
  private Instant updatedAt;

  @CreatedBy
  @Column(name = "created_by_user_id", nullable = false, updatable = false)
  private UUID createdByUserId;

  @LastModifiedBy
  @Column(name = "updated_by_user_id", nullable = false)
  private UUID updatedByUserId;

  @TenantId
  @Column(name = "tenant_id", nullable = false)
  private UUID tenantId;

  @Version
  @Column(name = "version", nullable = false)
  private Long version;

  // No-arg constructor for JPA
  @SuppressWarnings("NullAway.Init")
  protected BaseEntity() {}

  public Instant getCreatedAt() {
    return createdAt;
  }

  public Instant getUpdatedAt() {
    return updatedAt;
  }

  public UUID getCreatedByUserId() {
    return createdByUserId;
  }

  public UUID getUpdatedByUserId() {
    return updatedByUserId;
  }

  public UUID getTenantId() {
    return tenantId;
  }

  public Long getVersion() {
    return version;
  }
}

package com.catnib.poc.tm.domain.authz;

import com.catnib.poc.platform.authz.ResourceRole;
import com.catnib.poc.platform.authz.ResourceType;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.IdClass;
import jakarta.persistence.Table;
import java.util.UUID;

/** JPA view of TM-owned {@code resource_role_bindings} rows for authorization predicates. */
@Entity
@Table(name = "resource_role_bindings")
@IdClass(TranslationMemoryRoleBindingId.class)
public class TranslationMemoryRoleBindingRecord {

  @Id
  @Column(name = "tenant_id", nullable = false)
  private UUID tenantId;

  @Id
  @Enumerated(EnumType.STRING)
  @Column(name = "resource_type", nullable = false)
  private ResourceType resourceType;

  @Id
  @Column(name = "resource_id", nullable = false)
  private UUID resourceId;

  @Id
  @Column(name = "user_id", nullable = false)
  private UUID userId;

  @Enumerated(EnumType.STRING)
  @Column(name = "role", nullable = false)
  private ResourceRole role;

  @SuppressWarnings("NullAway.Init")
  protected TranslationMemoryRoleBindingRecord() {}
}

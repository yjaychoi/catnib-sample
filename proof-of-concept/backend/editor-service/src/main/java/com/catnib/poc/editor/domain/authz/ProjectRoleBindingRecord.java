package com.catnib.poc.editor.domain.authz;

import com.catnib.poc.common.authz.ResourceRole;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.IdClass;
import jakarta.persistence.Table;
import java.util.UUID;

/** JPA view of editor-owned {@code resource_role_bindings} rows for authorization predicates. */
@Entity
@Table(name = "resource_role_bindings")
@IdClass(ProjectRoleBindingId.class)
public class ProjectRoleBindingRecord {

  @Id
  @Column(name = "tenant_id", nullable = false)
  private UUID tenantId;

  @Id
  @Column(name = "resource_type", nullable = false)
  private String resourceType;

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
  protected ProjectRoleBindingRecord() {}
}

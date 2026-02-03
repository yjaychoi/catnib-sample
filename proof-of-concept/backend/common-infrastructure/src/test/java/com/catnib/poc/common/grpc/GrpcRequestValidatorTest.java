package com.catnib.poc.common.grpc;

import static org.assertj.core.api.Assertions.assertThatThrownBy;

import io.grpc.Status;
import io.grpc.StatusRuntimeException;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class GrpcRequestValidatorTest {

  @Test
  void throwsWhenTenantMismatch() {
    UUID contextTenant = UUID.randomUUID();
    UUID contextUser = UUID.randomUUID();

    assertThatThrownBy(
            () ->
                GrpcRequestValidator.validateContextMatchesRequest(
                    contextTenant,
                    contextUser,
                    UUID.randomUUID().toString(),
                    contextUser.toString()))
        .isInstanceOf(StatusRuntimeException.class)
        .hasMessageContaining(Status.INVALID_ARGUMENT.getCode().name());
  }

  @Test
  void throwsWhenUserMismatch() {
    UUID contextTenant = UUID.randomUUID();
    UUID contextUser = UUID.randomUUID();

    assertThatThrownBy(
            () ->
                GrpcRequestValidator.validateContextMatchesRequest(
                    contextTenant,
                    contextUser,
                    contextTenant.toString(),
                    UUID.randomUUID().toString()))
        .isInstanceOf(StatusRuntimeException.class)
        .hasMessageContaining(Status.INVALID_ARGUMENT.getCode().name());
  }

  @Test
  void throwsOnInvalidUuid() {
    UUID contextTenant = UUID.randomUUID();
    UUID contextUser = UUID.randomUUID();

    assertThatThrownBy(
            () ->
                GrpcRequestValidator.validateContextMatchesRequest(
                    contextTenant, contextUser, "not-a-uuid", contextUser.toString()))
        .isInstanceOf(StatusRuntimeException.class)
        .hasMessageContaining("Invalid UUID");
  }
}

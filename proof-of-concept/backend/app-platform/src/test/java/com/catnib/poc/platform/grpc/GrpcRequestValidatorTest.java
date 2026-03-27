package com.catnib.poc.platform.grpc;

import static org.assertj.core.api.Assertions.assertThat;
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
        .satisfies(
            ex -> {
              StatusRuntimeException statusException = (StatusRuntimeException) ex;
              assertThat(statusException.getStatus().getCode())
                  .isEqualTo(Status.INVALID_ARGUMENT.getCode());
              assertThat(statusException.getStatus().getDescription())
                  .isEqualTo(GrpcAuthorizationStatusDescriptions.INVALID_REQUEST_CONTEXT_MISMATCH);
            });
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
        .satisfies(
            ex -> {
              StatusRuntimeException statusException = (StatusRuntimeException) ex;
              assertThat(statusException.getStatus().getCode())
                  .isEqualTo(Status.INVALID_ARGUMENT.getCode());
              assertThat(statusException.getStatus().getDescription())
                  .isEqualTo(GrpcAuthorizationStatusDescriptions.INVALID_REQUEST_CONTEXT_MISMATCH);
            });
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
        .satisfies(
            ex -> {
              StatusRuntimeException statusException = (StatusRuntimeException) ex;
              assertThat(statusException.getStatus().getCode())
                  .isEqualTo(Status.INVALID_ARGUMENT.getCode());
              assertThat(statusException.getStatus().getDescription())
                  .isEqualTo(GrpcAuthorizationStatusDescriptions.INVALID_REQUEST_IDENTIFIERS)
                  .doesNotContain("not-a-uuid");
            });
  }
}

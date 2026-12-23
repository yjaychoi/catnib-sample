package com.catnib.poc.editor.infrastructure.grpc;

import com.catnib.poc.contracts.documentio.DeleteSourcePackageRequest;
import com.catnib.poc.contracts.documentio.DeleteSourcePackageResponse;
import com.catnib.poc.contracts.documentio.DocumentIoServiceGrpc;
import com.catnib.poc.contracts.documentio.DocumentIoServiceGrpc.DocumentIoServiceBlockingStub;
import com.catnib.poc.contracts.documentio.GenerateExportArtifactRequest;
import com.catnib.poc.contracts.documentio.GenerateExportArtifactResponse;
import com.catnib.poc.contracts.documentio.GetExportArtifactRequest;
import com.catnib.poc.contracts.documentio.GetExportArtifactResponse;
import com.catnib.poc.contracts.documentio.GetSourcePackageTopologyRequest;
import com.catnib.poc.contracts.documentio.GetSourcePackageTopologyResponse;
import com.catnib.poc.contracts.documentio.ImportSourcePackageRequest;
import com.catnib.poc.contracts.documentio.ImportSourcePackageResponse;
import com.catnib.poc.platform.ProfileNames;
import com.catnib.poc.platform.exception.PublicBadRequestException;
import com.catnib.poc.platform.exception.ResourceNotFoundException;
import com.catnib.poc.platform.grpc.GrpcIngressChannelFactory;
import com.catnib.poc.platform.grpc.GrpcProperties;
import com.catnib.poc.platform.grpc.GrpcUpstreamRegistryProperties;
import com.catnib.poc.platform.grpc.InProcessServerNameProvider;
import com.catnib.poc.platform.grpc.TenantPropagatingClientInterceptor;
import io.grpc.ManagedChannel;
import io.grpc.Status;
import io.grpc.StatusRuntimeException;
import io.grpc.inprocess.InProcessChannelBuilder;
import jakarta.annotation.PreDestroy;
import java.util.concurrent.Executor;
import java.util.concurrent.TimeUnit;
import java.util.function.Function;
import java.util.function.Supplier;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.env.Environment;

/**
 * gRPC client configuration for editor-to-document-io orchestration.
 *
 * <p>Desktop profile uses in-process transport; SaaS profile routes through ingress endpoints.
 */
@Configuration
@EnableConfigurationProperties({GrpcProperties.class, GrpcUpstreamRegistryProperties.class})
public class DocumentIoGrpcClient {

  private static final Logger log = LoggerFactory.getLogger(DocumentIoGrpcClient.class);

  private final ManagedChannel channel;
  private final GrpcProperties properties;

  public DocumentIoGrpcClient(
      Environment environment,
      GrpcProperties properties,
      GrpcUpstreamRegistryProperties upstreamRegistryProperties,
      InProcessServerNameProvider nameProvider,
      @Qualifier("grpcExecutor") ObjectProvider<Executor> grpcExecutorProvider,
      TenantPropagatingClientInterceptor tenantInterceptor,
      GrpcIngressChannelFactory ingressChannelFactory) {
    this.properties = properties;
    this.channel =
        createChannel(
            environment,
            nameProvider,
            grpcExecutorProvider,
            tenantInterceptor,
            ingressChannelFactory,
            upstreamRegistryProperties);
  }

  private ManagedChannel createChannel(
      Environment environment,
      InProcessServerNameProvider nameProvider,
      ObjectProvider<Executor> grpcExecutorProvider,
      TenantPropagatingClientInterceptor tenantInterceptor,
      GrpcIngressChannelFactory ingressChannelFactory,
      GrpcUpstreamRegistryProperties upstreamRegistryProperties) {
    if (environment.matchesProfiles(ProfileNames.DESKTOP)) {
      Executor grpcExecutor = grpcExecutorProvider.getIfAvailable();
      if (grpcExecutor == null) {
        throw new IllegalStateException("grpcExecutor bean required for desktop profile");
      }
      log.info("Creating in-process gRPC channel to document-io service");
      return InProcessChannelBuilder.forName(nameProvider.getDocumentIoServerName())
          .executor(grpcExecutor)
          .intercept(tenantInterceptor)
          .build();
    }

    return ingressChannelFactory.createChannel(
        "document-io-service",
        upstreamRegistryProperties.resolve("documentio", 50055, 50056),
        tenantInterceptor);
  }

  @Bean
  public Function<ImportSourcePackageRequest, ImportSourcePackageResponse> importSourcePackage() {
    DocumentIoServiceBlockingStub stub = DocumentIoServiceGrpc.newBlockingStub(channel);
    return request ->
        translatingErrors(
            () ->
                stub.withDeadlineAfter(
                        properties.getDeadlineDefault().toMillis(), TimeUnit.MILLISECONDS)
                    .importSourcePackage(request));
  }

  @Bean
  public Function<GetSourcePackageTopologyRequest, GetSourcePackageTopologyResponse>
      getSourcePackageTopology() {
    DocumentIoServiceBlockingStub stub = DocumentIoServiceGrpc.newBlockingStub(channel);
    return request ->
        translatingErrors(
            () ->
                stub.withDeadlineAfter(
                        properties.getDeadlineDefault().toMillis(), TimeUnit.MILLISECONDS)
                    .getSourcePackageTopology(request));
  }

  @Bean
  public Function<DeleteSourcePackageRequest, DeleteSourcePackageResponse> deleteSourcePackage() {
    DocumentIoServiceBlockingStub stub = DocumentIoServiceGrpc.newBlockingStub(channel);
    return request ->
        translatingErrors(
            () ->
                stub.withDeadlineAfter(
                        properties.getDeadlineDefault().toMillis(), TimeUnit.MILLISECONDS)
                    .deleteSourcePackage(request));
  }

  @Bean
  public Function<GenerateExportArtifactRequest, GenerateExportArtifactResponse>
      generateExportArtifact() {
    DocumentIoServiceBlockingStub stub = DocumentIoServiceGrpc.newBlockingStub(channel);
    return request ->
        translatingErrors(
            () ->
                stub.withDeadlineAfter(
                        properties.getDeadlineDefault().toMillis(), TimeUnit.MILLISECONDS)
                    .generateExportArtifact(request));
  }

  @Bean
  public Function<GetExportArtifactRequest, GetExportArtifactResponse> getExportArtifact() {
    DocumentIoServiceBlockingStub stub = DocumentIoServiceGrpc.newBlockingStub(channel);
    return request ->
        translatingErrors(
            () ->
                stub.withDeadlineAfter(
                        properties.getDeadlineDefault().toMillis(), TimeUnit.MILLISECONDS)
                    .getExportArtifact(request));
  }

  /** Restores the public exceptions that document-io reports as gRPC statuses. */
  static <T> T translatingErrors(Supplier<T> call) {
    try {
      return call.get();
    } catch (StatusRuntimeException e) {
      String description = e.getStatus().getDescription();
      if (description != null) {
        if (e.getStatus().getCode() == Status.Code.INVALID_ARGUMENT) {
          throw new PublicBadRequestException(description, e);
        }
        if (e.getStatus().getCode() == Status.Code.NOT_FOUND) {
          throw new ResourceNotFoundException(description);
        }
      }
      throw e;
    }
  }

  @PreDestroy
  public void shutdown() {
    log.info("Shutting down gRPC channel to document-io service");
    channel.shutdown();
    try {
      long timeoutSeconds = properties.getShutdownTimeout().toSeconds();
      if (!channel.awaitTermination(timeoutSeconds, TimeUnit.SECONDS)) {
        log.warn("gRPC channel did not terminate gracefully, forcing shutdown");
        channel.shutdownNow();
        channel.awaitTermination(timeoutSeconds, TimeUnit.SECONDS);
      }
    } catch (InterruptedException e) {
      log.warn("Interrupted while waiting for gRPC channel shutdown", e);
      channel.shutdownNow();
      Thread.currentThread().interrupt();
    }
  }
}

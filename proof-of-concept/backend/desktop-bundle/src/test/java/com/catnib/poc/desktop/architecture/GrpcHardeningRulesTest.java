package com.catnib.poc.desktop.architecture;

import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.classes;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;

import com.tngtech.archunit.core.domain.JavaClasses;
import com.tngtech.archunit.core.importer.ClassFileImporter;
import com.tngtech.archunit.core.importer.ImportOption;
import io.grpc.ManagedChannelBuilder;
import io.grpc.inprocess.InProcessServerBuilder;
import java.net.URL;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

/**
 * ArchUnit tests enforcing gRPC hardening patterns.
 *
 * <p>These tests ensure that developers adding new gRPC clients or servers follow the established
 * patterns for production hardening:
 *
 * <ul>
 *   <li>gRPC client classes must inject {@code GrpcProperties} for deadline configuration
 *   <li>gRPC server runners must inject {@code GrpcProperties} for shutdown timeout configuration
 *   <li>Network channels must be created through the shared ingress channel factory seam
 *   <li>In-process runners must not use production {@code directExecutor()} fallback
 * </ul>
 *
 * <p>This serves as a guardrail to prevent regressions when new gRPC APIs are added.
 *
 * @see com.catnib.poc.platform.grpc.GrpcProperties
 */
class GrpcHardeningRulesTest {

  private static JavaClasses importedClasses;

  @BeforeAll
  static void setUp() {
    List<URL> urls = new ArrayList<>();

    Class<?>[] anchorClasses = {
      com.catnib.poc.platform.ProfileNames.class,
      com.catnib.poc.editor.EditorServiceApplication.class,
      com.catnib.poc.documentio.DocumentIoServiceApplication.class,
      com.catnib.poc.tm.TmServiceApplication.class,
      com.catnib.poc.realtime.RealtimeHubApplication.class,
      com.catnib.poc.desktop.DesktopBundleApplication.class
    };

    for (Class<?> anchor : anchorClasses) {
      URL location = anchor.getProtectionDomain().getCodeSource().getLocation();
      if (location != null && !urls.contains(location)) {
        urls.add(location);
      }
    }

    importedClasses =
        new ClassFileImporter()
            .withImportOption(ImportOption.Predefined.DO_NOT_INCLUDE_TESTS)
            .importUrls(urls);
  }

  /**
   * Ensures gRPC client configuration classes have access to deadline configuration.
   *
   * <p>Any class that creates a gRPC stub (by depending on the contracts module's gRPC stubs)
   * should also depend on GrpcProperties to configure deadlines.
   */
  @Test
  void grpc_client_classes_should_depend_on_grpc_properties() {
    classes()
        .that()
        .haveSimpleNameEndingWith("GrpcClient")
        .should()
        .dependOnClassesThat()
        .haveFullyQualifiedName("com.catnib.poc.platform.grpc.GrpcProperties")
        .because("gRPC clients must use GrpcProperties for deadline configuration")
        .check(importedClasses);
  }

  /**
   * Ensures gRPC server runner classes have access to shutdown timeout configuration.
   *
   * <p>Classes that start gRPC servers must use configurable shutdown timeouts.
   */
  @Test
  void grpc_server_runners_should_depend_on_grpc_properties() {
    classes()
        .that()
        .haveSimpleNameEndingWith("GrpcServerRunner")
        .should()
        .dependOnClassesThat()
        .haveFullyQualifiedName("com.catnib.poc.platform.grpc.GrpcProperties")
        .because("gRPC server runners must use GrpcProperties for shutdown timeout configuration")
        .check(importedClasses);
  }

  /**
   * Ensures gRPC infrastructure is centralized in infrastructure.grpc packages.
   *
   * <p>This prevents ad-hoc gRPC channel creation scattered across the codebase.
   */
  @Test
  void grpc_channel_builders_should_only_be_used_in_grpc_packages() {
    noClasses()
        .that()
        .resideOutsideOfPackages("..infrastructure.grpc..", "..platform.grpc..")
        .should()
        .dependOnClassesThat()
        .haveFullyQualifiedName("io.grpc.ManagedChannelBuilder")
        .orShould()
        .dependOnClassesThat()
        .haveFullyQualifiedName("io.grpc.inprocess.InProcessChannelBuilder")
        .because("gRPC channel creation should be centralized in infrastructure.grpc packages")
        .check(importedClasses);
  }

  @Test
  void managed_channel_for_address_should_only_be_called_from_ingress_channel_factory() {
    noClasses()
        .that()
        .doNotHaveFullyQualifiedName("com.catnib.poc.platform.grpc.GrpcIngressChannelFactory")
        .should()
        .callMethod(ManagedChannelBuilder.class, "forAddress", String.class, int.class)
        .because(
            "network gRPC channels must be created via GrpcIngressChannelFactory to enforce routing policy")
        .check(importedClasses);
  }

  @Test
  void in_process_runners_should_not_use_direct_executor() {
    noClasses()
        .that()
        .haveSimpleNameEndingWith("InProcessGrpcServerRunner")
        .should()
        .callMethod(InProcessServerBuilder.class, "directExecutor")
        .because("desktop in-process gRPC must use the bounded grpcExecutor")
        .check(importedClasses);
  }

  @Test
  void grpc_runners_and_clients_should_not_use_value_annotations() {
    noClasses()
        .that()
        .haveSimpleNameEndingWith("GrpcClient")
        .or()
        .haveSimpleNameEndingWith("GrpcServerRunner")
        .should()
        .dependOnClassesThat()
        .haveFullyQualifiedName("org.springframework.beans.factory.annotation.Value")
        .because("gRPC transport wiring should use typed ConfigurationProperties")
        .check(importedClasses);
  }

  /**
   * Ensures gRPC server builders are only used in infrastructure.grpc packages.
   *
   * <p>This prevents ad-hoc gRPC server creation without proper hardening.
   */
  @Test
  void grpc_server_builders_should_only_be_used_in_grpc_packages() {
    noClasses()
        .that()
        .resideOutsideOfPackage("..infrastructure.grpc..")
        .should()
        .dependOnClassesThat()
        .haveFullyQualifiedName("io.grpc.ServerBuilder")
        .orShould()
        .dependOnClassesThat()
        .haveFullyQualifiedName("io.grpc.inprocess.InProcessServerBuilder")
        .because("gRPC server creation should be centralized in infrastructure.grpc packages")
        .check(importedClasses);
  }
}

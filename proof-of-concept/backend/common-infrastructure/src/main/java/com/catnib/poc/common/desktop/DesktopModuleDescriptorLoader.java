package com.catnib.poc.common.desktop;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.context.annotation.ImportCandidates;

/** Loads and validates desktop module descriptors from Boot auto-configuration imports. */
public final class DesktopModuleDescriptorLoader {

  private DesktopModuleDescriptorLoader() {}

  public static List<DesktopModuleDescriptor> load(ClassLoader classLoader) {
    List<DesktopModuleDescriptor> descriptors = new ArrayList<>();
    for (String candidateName : ImportCandidates.load(AutoConfiguration.class, classLoader)) {
      Class<?> candidateClass = loadClass(candidateName, classLoader);
      DesktopModule desktopModule = candidateClass.getAnnotation(DesktopModule.class);
      if (desktopModule == null) {
        continue;
      }
      descriptors.add(toDescriptor(candidateClass, desktopModule));
    }
    return validateDescriptors(descriptors);
  }

  private static Class<?> loadClass(String candidateName, ClassLoader classLoader) {
    try {
      return Class.forName(candidateName, false, classLoader);
    } catch (ClassNotFoundException e) {
      throw new IllegalStateException(
          "Failed to load desktop module candidate " + candidateName, e);
    }
  }

  private static DesktopModuleDescriptor toDescriptor(
      Class<?> configurationClass, DesktopModule desktopModule) {
    String moduleId = requireNonBlank(desktopModule.moduleId(), "moduleId", configurationClass);
    List<DesktopPersistenceSliceDescriptor> slices = new ArrayList<>();
    for (DesktopPersistenceSlice slice : desktopModule.persistenceSlices()) {
      slices.add(toSliceDescriptor(moduleId, slice, configurationClass));
    }
    return new DesktopModuleDescriptor(
        moduleId,
        configurationClass,
        immutableOrdered(
            desktopModule.componentScanBasePackages(),
            "componentScanBasePackages",
            configurationClass),
        List.of(desktopModule.excludedApplicationClasses()),
        List.copyOf(slices));
  }

  private static DesktopPersistenceSliceDescriptor toSliceDescriptor(
      String moduleId, DesktopPersistenceSlice slice, Class<?> configurationClass) {
    String beanPrefix = requireNonBlank(slice.beanPrefix(), "beanPrefix", configurationClass);
    String contextId = requireNonBlank(slice.contextId(), "contextId", configurationClass);
    List<String> repositoryBasePackages =
        immutableOrdered(
            slice.repositoryBasePackages(), "repositoryBasePackages", configurationClass);
    List<String> entityBasePackages =
        immutableOrdered(slice.entityBasePackages(), "entityBasePackages", configurationClass);
    List<String> transactionalPackagePrefixes =
        immutableOrdered(
            slice.transactionalPackagePrefixes(),
            "transactionalPackagePrefixes",
            configurationClass);
    String defaultSqliteDbFile =
        requireNonBlank(slice.defaultSqliteDbFile(), "defaultSqliteDbFile", configurationClass);
    List<String> flywayLocations =
        immutableOrdered(slice.flywayLocations(), "flywayLocations", configurationClass);
    String flywayHistoryTable =
        slice.flywayHistoryTable().isBlank()
            ? "flyway_schema_history_" + beanPrefix
            : slice.flywayHistoryTable().trim();
    return new DesktopPersistenceSliceDescriptor(
        moduleId,
        beanPrefix,
        contextId,
        repositoryBasePackages,
        entityBasePackages,
        transactionalPackagePrefixes,
        defaultSqliteDbFile,
        flywayLocations,
        flywayHistoryTable,
        slice.loadSqleanRegex(),
        slice.filterFtsVirtualTables());
  }

  static List<DesktopModuleDescriptor> validateDescriptors(
      List<DesktopModuleDescriptor> descriptors) {
    ensureUnique(
        descriptors.stream().map(DesktopModuleDescriptor::moduleId).toList(), "desktop moduleId");
    List<DesktopPersistenceSliceDescriptor> slices =
        descriptors.stream()
            .flatMap(descriptor -> descriptor.persistenceSlices().stream())
            .toList();
    ensureUnique(
        slices.stream().map(DesktopPersistenceSliceDescriptor::beanPrefix).toList(),
        "desktop beanPrefix");
    ensureUnique(
        slices.stream().map(DesktopPersistenceSliceDescriptor::contextId).toList(),
        "desktop contextId");
    ensureNoPackageOverlap(
        slices,
        DesktopPersistenceSliceDescriptor::repositoryBasePackages,
        "repository base package");
    ensureNoPackageOverlap(
        slices, DesktopPersistenceSliceDescriptor::entityBasePackages, "entity base package");
    ensureNoPackageOverlap(
        slices,
        DesktopPersistenceSliceDescriptor::transactionalPackagePrefixes,
        "transactional package prefix");
    return descriptors.stream()
        .sorted(Comparator.comparing(DesktopModuleDescriptor::moduleId))
        .toList();
  }

  private static void ensureUnique(List<String> values, String label) {
    Map<String, Integer> counts = new LinkedHashMap<>();
    for (String value : values) {
      counts.merge(value, 1, Integer::sum);
    }
    List<String> duplicates =
        counts.entrySet().stream()
            .filter(entry -> entry.getValue() > 1)
            .map(Map.Entry::getKey)
            .sorted()
            .toList();
    if (!duplicates.isEmpty()) {
      throw new IllegalStateException("Duplicate " + label + " values: " + duplicates);
    }
  }

  private static void ensureNoPackageOverlap(
      List<DesktopPersistenceSliceDescriptor> slices,
      java.util.function.Function<DesktopPersistenceSliceDescriptor, List<String>>
          packagesExtractor,
      String label) {
    List<OwnerPackage> ownerPackages = new ArrayList<>();
    for (DesktopPersistenceSliceDescriptor slice : slices) {
      for (String packageName : packagesExtractor.apply(slice)) {
        ownerPackages.add(new OwnerPackage(slice.moduleId(), slice.beanPrefix(), packageName));
      }
    }
    ownerPackages.sort(Comparator.comparing(OwnerPackage::packageName));
    for (int i = 0; i < ownerPackages.size(); i++) {
      OwnerPackage left = ownerPackages.get(i);
      for (int j = i + 1; j < ownerPackages.size(); j++) {
        OwnerPackage right = ownerPackages.get(j);
        if (!packagesOverlap(left.packageName(), right.packageName())) {
          continue;
        }
        throw new IllegalStateException(
            "Overlapping "
                + label
                + " declarations: "
                + left.moduleId()
                + "/"
                + left.beanPrefix()
                + " -> "
                + left.packageName()
                + " overlaps "
                + right.moduleId()
                + "/"
                + right.beanPrefix()
                + " -> "
                + right.packageName());
      }
    }
  }

  private static boolean packagesOverlap(String left, String right) {
    return left.equals(right) || left.startsWith(right + ".") || right.startsWith(left + ".");
  }

  private static String requireNonBlank(
      String value, String fieldName, Class<?> configurationClass) {
    String normalized = Objects.requireNonNull(value, fieldName).trim();
    if (normalized.isEmpty()) {
      throw new IllegalStateException(
          configurationClass.getName() + " declares blank desktop " + fieldName);
    }
    return normalized;
  }

  private static List<String> immutableOrdered(String[] values) {
    LinkedHashSet<String> normalized = new LinkedHashSet<>();
    for (String value : values) {
      String trimmed = value.trim();
      if (!trimmed.isEmpty()) {
        normalized.add(trimmed);
      }
    }
    return List.copyOf(normalized);
  }

  private static List<String> immutableOrdered(
      String[] values, String fieldName, Class<?> configurationClass) {
    List<String> normalized = immutableOrdered(values);
    if (normalized.isEmpty()) {
      throw new IllegalStateException(
          configurationClass.getName() + " declares empty desktop " + fieldName);
    }
    return normalized;
  }

  private record OwnerPackage(String moduleId, String beanPrefix, String packageName) {}
}

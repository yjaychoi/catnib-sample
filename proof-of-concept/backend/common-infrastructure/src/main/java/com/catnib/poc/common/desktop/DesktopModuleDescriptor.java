package com.catnib.poc.common.desktop;

import java.util.List;

/** Runtime descriptor for one desktop module declared through {@link DesktopModule}. */
public record DesktopModuleDescriptor(
    String moduleId,
    Class<?> configurationClass,
    List<String> componentScanBasePackages,
    List<Class<?>> excludedApplicationClasses,
    List<DesktopPersistenceSliceDescriptor> persistenceSlices) {}

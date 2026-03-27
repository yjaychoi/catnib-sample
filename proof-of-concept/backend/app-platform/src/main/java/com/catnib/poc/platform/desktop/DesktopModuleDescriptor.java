package com.catnib.poc.platform.desktop;

import java.util.List;

/** Runtime descriptor for one desktop module declared through {@link DesktopModule}. */
public record DesktopModuleDescriptor(
    String moduleId,
    Class<?> configurationClass,
    List<DesktopPersistenceSliceDescriptor> persistenceSlices) {}

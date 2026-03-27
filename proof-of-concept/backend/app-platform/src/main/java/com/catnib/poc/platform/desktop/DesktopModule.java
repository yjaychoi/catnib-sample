package com.catnib.poc.platform.desktop;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/** Declares a service-owned desktop module that participates in the desktop bundle. */
@Target(ElementType.TYPE)
@Retention(RetentionPolicy.RUNTIME)
public @interface DesktopModule {

  /** Stable module ID used for validation and diagnostics. */
  String moduleId();

  /** Explicit service-owned persistence slices. Empty means stateless module. */
  DesktopPersistenceSlice[] persistenceSlices() default {};
}

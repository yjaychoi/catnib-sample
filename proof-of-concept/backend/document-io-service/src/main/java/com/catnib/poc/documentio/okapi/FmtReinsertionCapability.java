package com.catnib.poc.documentio.okapi;

import java.lang.reflect.Method;
import net.sf.okapi.common.ISkeleton;

final class FmtReinsertionCapability {

  private static final String BLOCK_SKELETON_CLASS_NAME =
      "net.sf.okapi.filters.openxml.BlockSkeleton";
  private static final Class<?> BLOCK_SKELETON_CLASS = loadClass(BLOCK_SKELETON_CLASS_NAME);

  private FmtReinsertionCapability() {}

  static boolean isFmtReinsertionCapable(ISkeleton skeleton) {
    if (skeleton == null
        || BLOCK_SKELETON_CLASS == null
        || !BLOCK_SKELETON_CLASS.isInstance(skeleton)) {
      return false;
    }
    try {
      invokeDeclaredNoArg(skeleton, "block");
      invokeDeclaredNoArg(skeleton, "baseRunPropertiesPairWithDetectedRunFonts");
      invokeDeclaredNoArg(skeleton, "leadingCodes");
      return true;
    } catch (ReflectiveOperationException ex) {
      return false;
    }
  }

  private static void invokeDeclaredNoArg(Object target, String methodName)
      throws ReflectiveOperationException {
    Method method = target.getClass().getDeclaredMethod(methodName);
    method.setAccessible(true);
    method.invoke(target);
  }

  private static Class<?> loadClass(String className) {
    try {
      return Thread.currentThread().getContextClassLoader().loadClass(className);
    } catch (ClassNotFoundException e) {
      return null;
    }
  }
}

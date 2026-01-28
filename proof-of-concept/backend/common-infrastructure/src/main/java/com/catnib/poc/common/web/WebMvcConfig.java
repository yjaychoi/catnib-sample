package com.catnib.poc.common.web;

import java.io.IOException;
import java.io.InputStream;
import java.lang.reflect.Constructor;
import java.lang.reflect.Executable;
import java.lang.reflect.Method;
import java.util.Arrays;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import org.jspecify.annotations.Nullable;
import org.springframework.asm.ClassReader;
import org.springframework.asm.ClassVisitor;
import org.springframework.asm.Label;
import org.springframework.asm.MethodVisitor;
import org.springframework.asm.Opcodes;
import org.springframework.asm.Type;
import org.springframework.beans.factory.config.BeanPostProcessor;
import org.springframework.boot.autoconfigure.condition.ConditionalOnClass;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.ParameterNameDiscoverer;
import org.springframework.core.PrioritizedParameterNameDiscoverer;
import org.springframework.core.StandardReflectionParameterNameDiscoverer;
import org.springframework.web.servlet.mvc.method.annotation.RequestMappingHandlerAdapter;

/**
 * Web MVC configuration for parameter name discovery.
 *
 * <p>Restores local-variable-table parameter name discovery to avoid relying on the {@code
 * -parameters} compiler flag while keeping controller signatures unchanged.
 */
@Configuration
@ConditionalOnClass(RequestMappingHandlerAdapter.class)
public class WebMvcConfig {

  @Bean
  static BeanPostProcessor requestMappingHandlerAdapterParameterNameDiscovererPostProcessor() {
    return new BeanPostProcessor() {
      @Override
      public Object postProcessAfterInitialization(Object bean, String beanName) {
        if (bean instanceof RequestMappingHandlerAdapter adapter) {
          PrioritizedParameterNameDiscoverer discoverer = new PrioritizedParameterNameDiscoverer();
          discoverer.addDiscoverer(new LvtParameterNameDiscoverer());
          discoverer.addDiscoverer(new StandardReflectionParameterNameDiscoverer());
          addKotlinDiscovererIfPresent(discoverer);
          adapter.setParameterNameDiscoverer(discoverer);
        }
        return bean;
      }
    };
  }

  private static void addKotlinDiscovererIfPresent(PrioritizedParameterNameDiscoverer discoverer) {
    try {
      Class<?> clazz =
          Class.forName("org.springframework.core.KotlinReflectionParameterNameDiscoverer");
      Object instance = clazz.getDeclaredConstructor().newInstance();
      discoverer.addDiscoverer((ParameterNameDiscoverer) instance);
    } catch (Throwable ignored) {
      // Kotlin not on the classpath.
    }
  }

  /** Parameter name discoverer that reads debug local variable tables (LVT). */
  private static final class LvtParameterNameDiscoverer implements ParameterNameDiscoverer {

    private final Map<Executable, String @Nullable []> parameterNamesCache =
        new ConcurrentHashMap<>();

    @Override
    @Nullable
    public String @Nullable [] getParameterNames(Method method) {
      return parameterNamesCache.computeIfAbsent(method, this::lookupParameterNames);
    }

    @Override
    @Nullable
    public String @Nullable [] getParameterNames(Constructor<?> constructor) {
      return parameterNamesCache.computeIfAbsent(constructor, this::lookupParameterNames);
    }

    @Nullable
    private String @Nullable [] lookupParameterNames(Executable executable) {
      Class<?> declaringClass = executable.getDeclaringClass();
      String resourcePath = declaringClass.getName().replace('.', '/') + ".class";
      ClassLoader loader = declaringClass.getClassLoader();
      InputStream inputStream =
          loader != null
              ? loader.getResourceAsStream(resourcePath)
              : ClassLoader.getSystemResourceAsStream(resourcePath);
      if (inputStream == null) {
        return null;
      }

      try (InputStream in = inputStream) {
        ClassReader reader = new ClassReader(in);
        String methodName = executable instanceof Method ? executable.getName() : "<init>";
        String methodDescriptor =
            executable instanceof Method method
                ? Type.getMethodDescriptor(method)
                : Type.getConstructorDescriptor((Constructor<?>) executable);
        LocalVariableTableVisitor visitor =
            new LocalVariableTableVisitor(methodName, methodDescriptor, executable);
        reader.accept(visitor, ClassReader.SKIP_FRAMES);
        return visitor.getParameterNames();
      } catch (IOException ex) {
        return null;
      }
    }

    private static final class LocalVariableTableVisitor extends ClassVisitor {
      private final String targetName;
      private final String targetDescriptor;
      private final int parameterCount;
      private final int[] lvtIndexToParameterIndex;
      @Nullable private String @Nullable [] parameterNames;

      LocalVariableTableVisitor(String targetName, String targetDescriptor, Executable executable) {
        super(Opcodes.ASM9);
        this.targetName = targetName;
        this.targetDescriptor = targetDescriptor;
        Type[] argumentTypes = Type.getArgumentTypes(targetDescriptor);
        this.parameterCount = argumentTypes.length;
        this.lvtIndexToParameterIndex = buildIndexMap(executable, argumentTypes);
      }

      @Override
      public @Nullable MethodVisitor visitMethod(
          int access, String name, String descriptor, String signature, String[] exceptions) {
        if (!this.targetName.equals(name) || !this.targetDescriptor.equals(descriptor)) {
          return null;
        }
        String[] names = new String[this.parameterCount];
        this.parameterNames = names;
        return new MethodVisitor(Opcodes.ASM9) {
          @Override
          public void visitLocalVariable(
              String name, String desc, String signature, Label start, Label end, int index) {
            int paramIndex =
                index < lvtIndexToParameterIndex.length ? lvtIndexToParameterIndex[index] : -1;
            if (paramIndex >= 0 && names[paramIndex] == null) {
              names[paramIndex] = name;
            }
          }
        };
      }

      @Nullable String @Nullable [] getParameterNames() {
        if (parameterNames == null) {
          return null;
        }
        for (String name : parameterNames) {
          if (name == null) {
            return null;
          }
        }
        return Arrays.copyOf(parameterNames, parameterNames.length);
      }

      private static int[] buildIndexMap(Executable executable, Type[] argumentTypes) {
        int paramCount = argumentTypes.length;
        int[] map = new int[computeMaxLvtIndex(executable, argumentTypes)];
        Arrays.fill(map, -1);
        boolean isStatic =
            executable instanceof Method method
                && (method.getModifiers() & java.lang.reflect.Modifier.STATIC) != 0;
        int lvtIndex = isStatic ? 0 : 1;
        for (int paramIndex = 0; paramIndex < paramCount; paramIndex++) {
          if (lvtIndex < map.length) {
            map[lvtIndex] = paramIndex;
          }
          lvtIndex += argumentTypes[paramIndex].getSize();
        }
        return map;
      }

      private static int computeMaxLvtIndex(Executable executable, Type[] argumentTypes) {
        boolean isStatic =
            executable instanceof Method method
                && (method.getModifiers() & java.lang.reflect.Modifier.STATIC) != 0;
        int index = isStatic ? 0 : 1;
        for (Type type : argumentTypes) {
          index += type.getSize();
        }
        return Math.max(index, 1);
      }
    }
  }
}

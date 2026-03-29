package com.catnib.poc.desktop.architecture;

import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.classes;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.methods;

import com.catnib.poc.platform.web.RestPublicError;
import com.tngtech.archunit.core.domain.JavaClass;
import com.tngtech.archunit.core.domain.JavaMethod;
import com.tngtech.archunit.core.domain.JavaParameter;
import com.tngtech.archunit.core.importer.ImportOption;
import com.tngtech.archunit.junit.AnalyzeClasses;
import com.tngtech.archunit.junit.ArchTest;
import com.tngtech.archunit.lang.ArchCondition;
import com.tngtech.archunit.lang.ArchRule;
import com.tngtech.archunit.lang.ConditionEvents;
import com.tngtech.archunit.lang.SimpleConditionEvent;
import java.lang.annotation.Annotation;
import java.lang.reflect.Constructor;
import java.lang.reflect.RecordComponent;
import java.util.LinkedHashSet;
import java.util.Set;
import org.jspecify.annotations.Nullable;
import org.springframework.web.bind.annotation.ControllerAdvice;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.ResponseStatus;

@AnalyzeClasses(
    packages = "com.catnib.poc",
    importOptions = {ImportOption.DoNotIncludeTests.class})
public class ExceptionArchitectureTest {

  private static final String[] INTERNAL_AUTHZ_DTO_PACKAGES = {
    "..editor.dto.authz..", "..tm.dto.authz.."
  };
  private static final String SWAGGER_ANNOTATION_PACKAGE = "io.swagger.v3.oas.annotations";
  private static final String VALIDATION_ANNOTATION_PACKAGE = "jakarta.validation";

  @ArchTest
  public static final ArchRule rest_public_error_annotations_must_only_be_used_on_throwables =
      classes()
          .that()
          .areAnnotatedWith(RestPublicError.class)
          .should()
          .beAssignableTo(Throwable.class)
          .because(
              "@RestPublicError declares a REST exception contract and must only annotate Throwable types.");

  @ArchTest
  public static final ArchRule
      rest_public_error_annotations_must_not_live_in_internal_infrastructure_packages =
          classes()
              .that()
              .areAnnotatedWith(RestPublicError.class)
              .should(beOutsideInternalInfrastructurePackages())
              .because(
                  "Cache and storage infrastructure exceptions must stay internal and must not join the"
                      + " public REST error contract.");

  @ArchTest
  public static final ArchRule
      exception_handlers_must_only_handle_annotated_public_exceptions_or_standard_framework_exceptions =
          methods()
              .that()
              .areAnnotatedWith(ExceptionHandler.class)
              .and()
              .areDeclaredInClassesThat()
              .areAnnotatedWith(ControllerAdvice.class)
              .should(onlyHandleAnnotatedPublicExceptionsOrStandardExceptions())
              .because(
                  "Custom exceptions handled by @ControllerAdvice must declare @RestPublicError so the"
                      + " REST contract stays explicit.");

  @ArchTest
  public static final ArchRule response_status_exceptions_must_also_declare_rest_public_error =
      classes()
          .that()
          .areAnnotatedWith(ResponseStatus.class)
          .and()
          .areAssignableTo(Throwable.class)
          .should()
          .beAnnotatedWith(RestPublicError.class)
          .because(
              "Any custom exception that returns HTTP status directly is part of the public REST"
                  + " contract and must declare @RestPublicError.")
          .allowEmptyShould(true);

  @ArchTest
  public static final ArchRule unannotated_custom_exceptions_must_not_define_legacy_error_code =
      classes()
          .that()
          .resideInAPackage("com.catnib.poc..")
          .and()
          .areAssignableTo(Throwable.class)
          .and()
          .areNotAnnotatedWith(RestPublicError.class)
          .should(notHaveFieldNamed("ERROR_CODE"))
          .because(
              "ERROR_CODE fields were replaced by @RestPublicError and must not remain on"
                  + " unannotated exceptions.");

  @ArchTest
  public static final ArchRule internal_authz_dtos_must_not_use_openapi_or_validation_annotations =
      classes()
          .that()
          .resideInAnyPackage(INTERNAL_AUTHZ_DTO_PACKAGES)
          .should(avoidApiSurfaceAnnotations())
          .because(
              "Internal editor/tm authz DTOs are not REST request/response models and must not"
                  + " carry Swagger/OpenAPI or jakarta.validation annotations.");

  private static ArchCondition<JavaMethod>
      onlyHandleAnnotatedPublicExceptionsOrStandardExceptions() {
    return new ArchCondition<>(
        "only handle annotated project exceptions or standard framework exceptions") {
      @Override
      public void check(JavaMethod method, ConditionEvents events) {
        for (Class<?> exceptionType : handledExceptionTypes(method)) {
          if (isProjectOwnedThrowable(exceptionType)
              && findRestPublicError(exceptionType) == null) {
            String message =
                String.format(
                    "Method %s handles custom exception %s without @RestPublicError",
                    method.getFullName(), exceptionType.getName());
            events.add(new SimpleConditionEvent(method, false, message));
          }
        }
      }
    };
  }

  private static Set<Class<?>> handledExceptionTypes(JavaMethod method) {
    Set<Class<?>> handledTypes = new LinkedHashSet<>();
    for (JavaParameter parameter : method.getParameters()) {
      JavaClass type = parameter.getRawType();
      if (type.isAssignableTo(Throwable.class)) {
        handledTypes.add(type.reflect());
      }
    }

    ExceptionHandler exceptionHandler = method.reflect().getAnnotation(ExceptionHandler.class);
    if (exceptionHandler != null) {
      for (Class<? extends Throwable> handledType : exceptionHandler.value()) {
        handledTypes.add(handledType);
      }
    }
    return handledTypes;
  }

  private static boolean isProjectOwnedThrowable(Class<?> type) {
    return type.getPackageName().startsWith("com.catnib.poc")
        && Throwable.class.isAssignableFrom(type);
  }

  private static ArchCondition<JavaClass> notHaveFieldNamed(String fieldName) {
    return new ArchCondition<>("not have field named " + fieldName) {
      @Override
      public void check(JavaClass javaClass, ConditionEvents events) {
        boolean hasField =
            javaClass.getAllFields().stream().anyMatch(field -> field.getName().equals(fieldName));
        String message =
            String.format("Class %s defines legacy field %s", javaClass.getName(), fieldName);
        events.add(new SimpleConditionEvent(javaClass, !hasField, message));
      }
    };
  }

  private static ArchCondition<JavaClass> beOutsideInternalInfrastructurePackages() {
    return new ArchCondition<>("reside outside internal infrastructure exception packages") {
      @Override
      public void check(JavaClass javaClass, ConditionEvents events) {
        boolean isInternalInfrastructurePackage =
            javaClass.getPackageName().startsWith("com.catnib.poc.platform.cache.exception")
                || javaClass
                    .getPackageName()
                    .startsWith("com.catnib.poc.platform.storage.exception");
        String message =
            String.format(
                "Class %s resides in internal infrastructure package %s",
                javaClass.getName(), javaClass.getPackageName());
        events.add(new SimpleConditionEvent(javaClass, !isInternalInfrastructurePackage, message));
      }
    };
  }

  private static ArchCondition<JavaClass> avoidApiSurfaceAnnotations() {
    return new ArchCondition<>("avoid Swagger/OpenAPI and jakarta.validation annotations") {
      @Override
      public void check(JavaClass javaClass, ConditionEvents events) {
        Class<?> reflectedClass = javaClass.reflect();
        checkForbiddenAnnotations(javaClass, events, "class", reflectedClass.getAnnotations());

        for (java.lang.reflect.Field field : reflectedClass.getDeclaredFields()) {
          checkForbiddenAnnotations(
              javaClass, events, "field " + field.getName(), field.getAnnotations());
        }

        for (Constructor<?> constructor : reflectedClass.getDeclaredConstructors()) {
          var parameters = constructor.getParameters();
          var parameterAnnotations = constructor.getParameterAnnotations();
          for (int i = 0; i < parameters.length; i++) {
            checkForbiddenAnnotations(
                javaClass,
                events,
                "constructor parameter " + parameters[i].getName(),
                parameterAnnotations[i]);
          }
        }

        if (reflectedClass.isRecord()) {
          for (RecordComponent component : reflectedClass.getRecordComponents()) {
            checkForbiddenAnnotations(
                javaClass,
                events,
                "record component " + component.getName(),
                component.getAnnotations());
            checkForbiddenAnnotations(
                javaClass,
                events,
                "record accessor " + component.getAccessor().getName(),
                component.getAccessor().getAnnotations());
          }
        }
      }
    };
  }

  private static void checkForbiddenAnnotations(
      JavaClass javaClass, ConditionEvents events, String location, Annotation[] annotations) {
    for (Annotation annotation : annotations) {
      if (isForbiddenApiSurfaceAnnotation(annotation.annotationType())) {
        String message =
            String.format(
                "Class %s declares forbidden annotation %s on %s",
                javaClass.getName(), annotation.annotationType().getName(), location);
        events.add(new SimpleConditionEvent(javaClass, false, message));
      }
    }
  }

  private static boolean isForbiddenApiSurfaceAnnotation(
      Class<? extends Annotation> annotationType) {
    String packageName = annotationType.getPackageName();
    return packageName.startsWith(SWAGGER_ANNOTATION_PACKAGE)
        || packageName.startsWith(VALIDATION_ANNOTATION_PACKAGE);
  }

  private static @Nullable RestPublicError findRestPublicError(Class<?> type) {
    Class<?> current = type;
    while (current != null) {
      RestPublicError annotation = current.getAnnotation(RestPublicError.class);
      if (annotation != null) {
        return annotation;
      }
      current = current.getSuperclass();
    }
    return null;
  }
}

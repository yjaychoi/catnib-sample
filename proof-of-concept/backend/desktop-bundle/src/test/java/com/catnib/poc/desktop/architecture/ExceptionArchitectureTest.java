package com.catnib.poc.desktop.architecture;

import static com.tngtech.archunit.lang.conditions.ArchConditions.have;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.classes;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.methods;

import com.tngtech.archunit.base.DescribedPredicate;
import com.tngtech.archunit.core.domain.JavaClass;
import com.tngtech.archunit.core.domain.JavaField;
import com.tngtech.archunit.core.domain.JavaMethod;
import com.tngtech.archunit.core.domain.JavaParameter;
import com.tngtech.archunit.core.importer.ImportOption;
import com.tngtech.archunit.junit.AnalyzeClasses;
import com.tngtech.archunit.junit.ArchTest;
import com.tngtech.archunit.lang.ArchCondition;
import com.tngtech.archunit.lang.ArchRule;
import com.tngtech.archunit.lang.ConditionEvents;
import com.tngtech.archunit.lang.SimpleConditionEvent;
import org.springframework.web.bind.annotation.ControllerAdvice;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.ResponseStatus;

@AnalyzeClasses(
    packages = "com.catnib.poc",
    importOptions = {ImportOption.DoNotIncludeTests.class})
public class ExceptionArchitectureTest {

  private static final String PUBLIC_EXCEPTION_PACKAGE = "com.catnib.poc.platform.exception";

  @ArchTest
  public static final ArchRule public_exceptions_must_have_error_code =
      classes()
          .that()
          .resideInAPackage(PUBLIC_EXCEPTION_PACKAGE)
          .and()
          .areAssignableTo(Exception.class)
          .should(have(haveFieldNamed("ERROR_CODE")))
          .because(
              "Exceptions in the Public API package must define an ERROR_CODE to be picked up by the"
                  + " documentation scanner.")
          .allowEmptyShould(true);

  @ArchTest
  public static final ArchRule exception_handlers_must_only_handle_public_exceptions =
      methods()
          .that()
          .areAnnotatedWith(ExceptionHandler.class)
          .and()
          .areDeclaredInClassesThat()
          .areAnnotatedWith(ControllerAdvice.class)
          .should(onlyHandlePublicExceptionsOrStandardJavaExceptions())
          .because(
              "Global exception handlers should not bypass the Public API contract by handling"
                  + " internal exceptions directly. Internal exceptions should bubble up as 500s or"
                  + " be wrapped in a public exception.")
          .allowEmptyShould(true);

  @ArchTest
  public static final ArchRule response_status_exceptions_must_be_public =
      classes()
          .that()
          .areAnnotatedWith(ResponseStatus.class)
          .and()
          .areAssignableTo(Throwable.class)
          .should(beInPackage(PUBLIC_EXCEPTION_PACKAGE))
          .because(
              "Exceptions annotated with @ResponseStatus return HTTP responses directly and thus are"
                  + " part of the Public API. They must reside in the public exception package.")
          .allowEmptyShould(true);

  @ArchTest
  public static final ArchRule exceptions_with_error_code_must_be_in_public_exception_package =
      classes()
          .that()
          .areAssignableTo(Exception.class)
          .or()
          .areAssignableTo(RuntimeException.class)
          .and(haveFieldNamed("ERROR_CODE"))
          .should(beInPackage(PUBLIC_EXCEPTION_PACKAGE))
          .because(
              "Exceptions with an ERROR_CODE are part of the Public API contract and must be"
                  + " centrally located in "
                  + PUBLIC_EXCEPTION_PACKAGE
                  + " to ensure they are properly documented in the OpenAPI specification.");

  private static ArchCondition<JavaMethod> onlyHandlePublicExceptionsOrStandardJavaExceptions() {
    return new ArchCondition<>("only handle public exceptions or standard Java/Spring exceptions") {
      @Override
      public void check(JavaMethod method, ConditionEvents events) {
        for (JavaParameter parameter : method.getParameters()) {
          JavaClass type = parameter.getRawType();
          // If the parameter is a custom exception (in com.catnib.poc...), it MUST be in the public
          // package
          if (type.getPackageName().startsWith("com.catnib.poc")
              && type.isAssignableTo(Throwable.class)) {
            boolean isPublic = type.getPackageName().equals(PUBLIC_EXCEPTION_PACKAGE);
            String message =
                String.format(
                    "Method %s handles internal exception %s. Custom exceptions handled by"
                        + " @ControllerAdvice must be in %s",
                    method.getFullName(), type.getName(), PUBLIC_EXCEPTION_PACKAGE);
            events.add(new SimpleConditionEvent(method, isPublic, message));
          }
        }
      }
    };
  }

  private static ArchCondition<JavaClass> beInPackage(String packageName) {
    return new ArchCondition<>("be in package " + packageName) {
      @Override
      public void check(JavaClass javaClass, ConditionEvents events) {
        boolean matches = javaClass.getPackageName().equals(packageName);
        String message =
            String.format(
                "Class %s is in package %s, but should be in %s",
                javaClass.getName(), javaClass.getPackageName(), packageName);
        events.add(new SimpleConditionEvent(javaClass, matches, message));
      }
    };
  }

  private static DescribedPredicate<JavaClass> haveFieldNamed(String fieldName) {
    return new DescribedPredicate<>("have field named " + fieldName) {
      @Override
      public boolean test(JavaClass javaClass) {
        for (JavaField field : javaClass.getAllFields()) {
          if (field.getName().equals(fieldName)) {
            return true;
          }
        }
        return false;
      }
    };
  }
}

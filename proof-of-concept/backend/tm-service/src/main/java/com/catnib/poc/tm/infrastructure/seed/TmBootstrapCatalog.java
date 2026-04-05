package com.catnib.poc.tm.infrastructure.seed;

import com.catnib.poc.tm.domain.tm.TranslationMemory;
import com.catnib.poc.tm.domain.tu.TranslationUnit;
import com.catnib.poc.tm.domain.tu.TranslationUnitVariant;
import com.catnib.poc.tm.language.LanguageTagCanonicalizer;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** Catalog of required TM bootstrap data carried temporarily by placeholder content. */
public final class TmBootstrapCatalog {

  public static final UUID PRODUCT_MANUAL_ID =
      UUID.fromString("00000000-0000-0000-0000-000000000201");
  public static final UUID UI_STRINGS_ID = UUID.fromString("00000000-0000-0000-0000-000000000202");

  public static final UUID HELLO_WORLD_ID = UUID.fromString("00000000-0000-0000-0000-000000000301");
  public static final UUID WELCOME_TO_OUR_APPLICATION_ID =
      UUID.fromString("00000000-0000-0000-0000-000000000302");
  public static final UUID PLEASE_ENTER_YOUR_USERNAME_ID =
      UUID.fromString("00000000-0000-0000-0000-000000000303");

  private static final List<BootstrapTranslationMemory> REQUIRED_TRANSLATION_MEMORIES =
      List.of(
          // TODO: Replace this temporary demo placeholder bootstrap data with the real required
          // system bootstrap data.
          new BootstrapTranslationMemory(
              PRODUCT_MANUAL_ID, "Product Manual", "en-US", List.of("es", "fr")),
          // TODO: Replace this temporary demo placeholder bootstrap data with the real required
          // system bootstrap data.
          new BootstrapTranslationMemory(
              UI_STRINGS_ID, "UI Strings", "en-US", List.of("ja", "ko")));

  private static final List<BootstrapTranslationUnit> REQUIRED_TRANSLATION_UNITS =
      List.of(
          // TODO: Replace this temporary demo placeholder bootstrap data with the real required
          // system bootstrap data.
          new BootstrapTranslationUnit(
              HELLO_WORLD_ID,
              PRODUCT_MANUAL_ID,
              "tm_hello_world",
              "en-US",
              "Hello, World!",
              List.of(
                  new BootstrapVariant("es", "¡Hola, mundo!"),
                  new BootstrapVariant("fr", "Bonjour le monde!"))),
          // TODO: Replace this temporary demo placeholder bootstrap data with the real required
          // system bootstrap data.
          new BootstrapTranslationUnit(
              WELCOME_TO_OUR_APPLICATION_ID,
              PRODUCT_MANUAL_ID,
              "tm_welcome_to_our_application",
              "en-US",
              "Welcome to our application.",
              List.of(
                  new BootstrapVariant("es", "Bienvenido a nuestra aplicación."),
                  new BootstrapVariant("fr", "Bienvenue dans notre application."))),
          // TODO: Replace this temporary demo placeholder bootstrap data with the real required
          // system bootstrap data.
          new BootstrapTranslationUnit(
              PLEASE_ENTER_YOUR_USERNAME_ID,
              PRODUCT_MANUAL_ID,
              "tm_please_enter_your_username",
              "en-US",
              "Please enter your username.",
              List.of(
                  new BootstrapVariant("es", "Por favor, ingrese su nombre de usuario."),
                  new BootstrapVariant("fr", "Veuillez entrer votre nom d'utilisateur."))));

  private TmBootstrapCatalog() {}

  public static List<BootstrapTranslationMemory> requiredTranslationMemories() {
    return REQUIRED_TRANSLATION_MEMORIES;
  }

  public static List<BootstrapTranslationUnit> requiredTranslationUnits() {
    return REQUIRED_TRANSLATION_UNITS;
  }

  public static BootstrapTranslationMemory requiredTranslationMemory(UUID id) {
    return REQUIRED_TRANSLATION_MEMORIES.stream()
        .filter(definition -> definition.id().equals(id))
        .findFirst()
        .orElseThrow(() -> new IllegalArgumentException("Unknown TM bootstrap definition: " + id));
  }

  public record BootstrapTranslationMemory(
      UUID id, String name, String sourceLang, List<String> targetLangs) {

    TranslationMemory toEntity() {
      return TranslationMemory.withId(id, name, sourceLang, targetLangs);
    }

    String canonicalSourceLang() {
      return LanguageTagCanonicalizer.canonicalize(sourceLang);
    }

    java.util.Set<String> canonicalTargetLangs() {
      return LanguageTagCanonicalizer.canonicalizeAll(targetLangs);
    }
  }

  public record BootstrapTranslationUnit(
      UUID id,
      UUID translationMemoryId,
      String stringId,
      String sourceLang,
      String sourceSeg,
      List<BootstrapVariant> variants) {

    TranslationUnit toEntity(TranslationMemory translationMemory) {
      return TranslationUnit.withId(
          id,
          translationMemory,
          stringId,
          sourceLang,
          sourceSeg,
          variants.stream().map(BootstrapVariant::toVariant).toList());
    }

    String canonicalSourceLang() {
      return LanguageTagCanonicalizer.canonicalize(sourceLang);
    }

    Map<String, String> canonicalVariantMap() {
      LinkedHashMap<String, String> canonicalVariants = new LinkedHashMap<>();
      for (BootstrapVariant variant : variants) {
        String canonicalTargetLang = LanguageTagCanonicalizer.canonicalize(variant.targetLang());
        String previous = canonicalVariants.putIfAbsent(canonicalTargetLang, variant.targetSeg());
        if (previous != null) {
          throw new IllegalArgumentException(
              "Duplicate canonical target language in TM bootstrap catalog: "
                  + canonicalTargetLang);
        }
      }
      return Map.copyOf(canonicalVariants);
    }
  }

  public record BootstrapVariant(String targetLang, String targetSeg) {
    TranslationUnitVariant toVariant() {
      return new TranslationUnitVariant(targetLang, targetSeg);
    }
  }
}

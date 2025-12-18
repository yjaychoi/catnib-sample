# Implementation: BCP 47 Language Validation & TranslationUnit CRUD APIs

**Updated:** 2025-12-18  
**Decision:** Implemented language code validation using BCP 47 subset (language-region pairs only) and complete CRUD APIs for TranslationUnits with bulk-first design.

## Why Bulk-First APIs

TranslationUnits are created, updated, and deleted in batches during typical TM operations (import, batch edit, cleanup). The API design reflects this:

1. **Bulk operations as default**: POST/PATCH/DELETE on collection endpoint handle multiple TUs
2. **Single-entity convenience**: Individual TU endpoints delegate to bulk use cases internally
3. **Transactional consistency**: Batch operations complete atomically
4. **Performance**: Single round-trip for multi-TU mutations

---

## BCP 47 Language Code Validation

### Allowed Format

Only `language` or `language-region` pairs:

| Valid | Invalid |
|-------|---------|
| `en`, `ko`, `zh` | `english` |
| `en-US`, `ko-KR`, `zh-CN` | `en_US` (underscore) |
| `sgn-419` (sign language, UN M.49 region) | `en-Latn-US` (script subtag) |

### Implementation

```java
// Regex for language-region only (no script/variant/extension)
private static final Pattern LANG_REGION =
    Pattern.compile("^([a-zA-Z]{2,3}|[a-zA-Z]{5,8})(-([a-zA-Z]{2}|[0-9]{3}))?$");

@Override
public boolean isValid(String value, ConstraintValidatorContext ctx) {
  if (value == null || value.isBlank()) {
    return true; // @NotBlank handles null/blank
  }
  if (!LANG_REGION.matcher(value).matches()) {
    return false;
  }
  Locale locale = Locale.forLanguageTag(value);
  return !locale.getLanguage().isEmpty();
}
```

### Cross-Entity Validation

When creating TUs, language codes are validated against the parent TM:

- `sourceLang` must match `TM.sourceLang`
- Each variant's `targetLang` must be in `TM.targetLangs`

```java
private void validateLanguages(String tmSource, Set<String> tmTargets, TranslationUnitInput input) {
  String inputSource = Locale.forLanguageTag(input.sourceLang()).toLanguageTag().toLowerCase();
  if (!inputSource.equals(tmSource)) {
    throw new InvalidLanguageCodeException("sourceLang", input.sourceLang(), "does not match TM");
  }
  for (VariantInput v : input.variants()) {
    String normalized = Locale.forLanguageTag(v.targetLang()).toLanguageTag().toLowerCase();
    if (!tmTargets.contains(normalized)) {
      throw new InvalidLanguageCodeException("targetLang", v.targetLang(), "not configured in TM");
    }
  }
}
```

---

## API Contract

### Bulk Endpoints

| Method | Endpoint | Description |
|--------|----------|-------------|
| POST | `/api/v1/translation-memories/{tmId}/translation-units` | Create multiple TUs |
| PATCH | `/api/v1/translation-memories/{tmId}/translation-units` | Update multiple TUs |
| DELETE | `/api/v1/translation-memories/{tmId}/translation-units` | Delete multiple TUs |

### Single-Entity Endpoints

| Method | Endpoint | Description |
|--------|----------|-------------|
| POST | `/api/v1/translation-memories/{tmId}/translation-units/single` | Create one TU |
| PATCH | `/api/v1/translation-memories/{tmId}/translation-units/{tuId}` | Update one TU |
| DELETE | `/api/v1/translation-memories/{tmId}/translation-units/{tuId}` | Delete one TU |

### Request/Response Examples

**Create Multiple TUs:**
```json
POST /api/v1/translation-memories/{tmId}/translation-units
{
  "units": [
    {
      "sourceLang": "en-US",
      "sourceSeg": "Hello",
      "variants": [{"targetLang": "ko-KR", "targetSeg": "안녕하세요"}]
    }
  ]
}
```

**Update Single TU (partial):**
```json
PATCH /api/v1/translation-memories/{tmId}/translation-units/{tuId}
{
  "sourceSeg": "Updated text"
}
```

---

## Files Created/Modified

### common-infrastructure

| File | Purpose |
|------|---------|
| `Bcp47LanguageCode.java` | Bean Validation constraint annotation |
| `Bcp47LanguageCodeValidator.java` | Regex + `Locale.forLanguageTag()` validation |
| `InvalidLanguageCodeException.java` | Exception for validation failures (400) |
| `ResourceNotFoundException.java` | Added `(String, UUID)` constructor |
| `GlobalExceptionHandler.java` | Added handler for `InvalidLanguageCodeException` |

### tm-service DTOs

| File | Purpose |
|------|---------|
| `CreateTranslationUnitsCommand.java` | Bulk create with nested `TranslationUnitInput`, `VariantInput` |
| `UpdateTranslationUnitsCommand.java` | Bulk update with `TranslationUnitUpdate` |
| `DeleteTranslationUnitsCommand.java` | Bulk delete by IDs |

### tm-service Use Cases

| File | Purpose |
|------|---------|
| `CreateTranslationUnits.java` | Cross-entity language validation + batch save |
| `UpdateTranslationUnits.java` | Partial updates, variant language validation |
| `DeleteTranslationUnits.java` | Batch delete by IDs |

### tm-service Controllers

| File | Purpose |
|------|---------|
| `CreateTranslationUnitsController.java` | POST `/translation-units` |
| `UpdateTranslationUnitsController.java` | PATCH `/translation-units` |
| `DeleteTranslationUnitsController.java` | DELETE `/translation-units` |
| `CreateTranslationUnitController.java` | POST `/translation-units/single` |
| `UpdateTranslationUnitController.java` | PATCH `/translation-units/{tuId}` |
| `DeleteTranslationUnitController.java` | DELETE `/translation-units/{tuId}` |

---

## Production Roadmap

> [!IMPORTANT]
> For production, language codes will be validated against a `language_codes` lookup table instead of regex/Locale parsing. This enables:
> - Controlled vocabulary (only approved languages)
> - Display names for UI ("English (United States)" instead of "en-US")
> - Soft deprecation of legacy codes

---

## Testing

### Spring Boot 4 Changes

Per Spring Boot 4 migration, `TestRestTemplate` requires:
1. Dependency: `org.springframework.boot:spring-boot-resttestclient`
2. Annotation: `@AutoConfigureTestRestTemplate`
3. Import: `org.springframework.boot.resttestclient.TestRestTemplate`

### Integration Tests

- `TranslationUnitControllerIntegrationTest`: HTTP tests for all endpoints
  - Bulk create (valid and invalid language codes)
  - Single-entity create/update/delete
  - 404 for non-existent TM
  - 400 for source language mismatch
  - 400 for unconfigured target language

---

## Verification

✅ Build: `./gradlew classes`  
✅ Tests: All unit and integration tests pass  
✅ `Bcp47LanguageCodeValidatorTest`: Valid/invalid language code cases  
✅ `TranslationUnitControllerIntegrationTest`: 6 HTTP end-to-end tests

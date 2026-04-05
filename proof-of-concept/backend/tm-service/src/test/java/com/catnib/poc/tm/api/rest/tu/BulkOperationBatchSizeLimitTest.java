package com.catnib.poc.tm.api.rest.tu;

import static org.assertj.core.api.Assertions.assertThat;

import com.catnib.poc.platform.test.BaseSpringBootNoKafkaTest;
import com.catnib.poc.platform.web.ErrorResponse;
import com.catnib.poc.tm.domain.tm.TranslationMemory;
import com.catnib.poc.tm.domain.tm.TranslationMemoryRepository;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.resttestclient.TestRestTemplate;
import org.springframework.boot.resttestclient.autoconfigure.AutoConfigureTestRestTemplate;
import org.springframework.boot.test.context.SpringBootTest.WebEnvironment;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;

/**
 * Integration tests for bulk operation batch size limits.
 *
 * <p>Verifies that the {@code @MaxCollectionSize(200)} validation works correctly for all three
 * bulk endpoints:
 *
 * <ul>
 *   <li>POST /api/translation-memories/{tmId}/translation-units (bulk create)
 *   <li>PATCH /api/translation-memories/{tmId}/translation-units (bulk update)
 *   <li>DELETE /api/translation-memories/{tmId}/translation-units (bulk delete)
 * </ul>
 */
@BaseSpringBootNoKafkaTest(webEnvironment = WebEnvironment.RANDOM_PORT)
@AutoConfigureTestRestTemplate
@DisplayName("Bulk Operation Batch Size Limits")
class BulkOperationBatchSizeLimitTest extends com.catnib.poc.tm.AbstractTmPostgresTest {

  @Autowired private TestRestTemplate restTemplate;
  @Autowired private TranslationMemoryRepository tmRepository;

  private UUID tmId;

  @BeforeEach
  void setUp() {
    // Create a test TM
    TranslationMemory tm = new TranslationMemory("Test TM", "en", Set.of("ko", "ja"));
    tm = tmRepository.save(tm);
    tmId = tm.getId();
  }

  // CREATE tests

  @Test
  void bulkCreate_with199Units_succeeds() {
    // Given - payload with 199 translation units
    Map<String, Object> payload = createBulkCreatePayload(199);
    HttpEntity<Map<String, Object>> request =
        new HttpEntity<>(
            payload, com.catnib.poc.platform.test.SecurityTestUtils.createAuthHeaders());

    // When
    ResponseEntity<Object> response =
        restTemplate.postForEntity(
            "/api/translation-memories/{tmId}/translation-units", request, Object.class, tmId);

    // Then
    assertThat(response.getStatusCode()).isEqualTo(HttpStatus.CREATED);
  }

  @Test
  void bulkCreate_with200Units_succeeds() {
    // Given - payload with 200 translation units (exactly at limit)
    Map<String, Object> payload = createBulkCreatePayload(200);
    HttpEntity<Map<String, Object>> request =
        new HttpEntity<>(
            payload, com.catnib.poc.platform.test.SecurityTestUtils.createAuthHeaders());

    // When
    ResponseEntity<Object> response =
        restTemplate.postForEntity(
            "/api/translation-memories/{tmId}/translation-units", request, Object.class, tmId);

    // Then
    assertThat(response.getStatusCode()).isEqualTo(HttpStatus.CREATED);
  }

  @Test
  void bulkCreate_with201Units_failsValidation() {
    // Given - payload with 201 translation units (exceeds limit)
    Map<String, Object> payload = createBulkCreatePayload(201);
    HttpEntity<Map<String, Object>> request =
        new HttpEntity<>(
            payload, com.catnib.poc.platform.test.SecurityTestUtils.createAuthHeaders());

    // When
    ResponseEntity<ErrorResponse> response =
        restTemplate.postForEntity(
            "/api/translation-memories/{tmId}/translation-units",
            request,
            ErrorResponse.class,
            tmId);

    // Then
    assertThat(response.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
    ErrorResponse errorResponse = Objects.requireNonNull(response.getBody());
    assertThat(errorResponse.code()).isEqualTo("VALIDATION_ERROR");
    Map<String, String> fieldErrors = Objects.requireNonNull(errorResponse.fieldErrors());
    assertThat(fieldErrors).containsKey("units");
    assertThat(fieldErrors.get("units")).contains("Collection size exceeds maximum allowed (200)");
  }

  // UPDATE tests

  @Test
  void bulkUpdate_with199Units_succeeds() {
    // Given - update payload with 199 items
    Map<String, Object> updatePayload = createBulkUpdatePayload(199, UUID.randomUUID());
    HttpEntity<Map<String, Object>> request =
        new HttpEntity<>(
            updatePayload, com.catnib.poc.platform.test.SecurityTestUtils.createAuthHeaders());

    // When
    ResponseEntity<Object> response =
        restTemplate.exchange(
            "/api/translation-memories/{tmId}/translation-units",
            HttpMethod.PATCH,
            request,
            Object.class,
            tmId);

    // Then - 404 because IDs don't exist, but this means validation passed (not 400)
    assertThat(response.getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND);
  }

  @Test
  void bulkUpdate_with200Units_succeeds() {
    // Given - update payload with 200 items
    Map<String, Object> updatePayload = createBulkUpdatePayload(200, UUID.randomUUID());
    HttpEntity<Map<String, Object>> request =
        new HttpEntity<>(
            updatePayload, com.catnib.poc.platform.test.SecurityTestUtils.createAuthHeaders());

    // When
    ResponseEntity<Object> response =
        restTemplate.exchange(
            "/api/translation-memories/{tmId}/translation-units",
            HttpMethod.PATCH,
            request,
            Object.class,
            tmId);

    // Then - 404 because IDs don't exist, but this means validation passed (not 400)
    assertThat(response.getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND);
  }

  @Test
  void bulkUpdate_with201Units_failsValidation() {
    // Given - update payload with 201 items
    Map<String, Object> updatePayload = createBulkUpdatePayload(201, UUID.randomUUID());
    HttpEntity<Map<String, Object>> request =
        new HttpEntity<>(
            updatePayload, com.catnib.poc.platform.test.SecurityTestUtils.createAuthHeaders());

    // When
    ResponseEntity<ErrorResponse> response =
        restTemplate.exchange(
            "/api/translation-memories/{tmId}/translation-units",
            HttpMethod.PATCH,
            request,
            ErrorResponse.class,
            tmId);

    // Then
    assertThat(response.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
    ErrorResponse errorResponse = Objects.requireNonNull(response.getBody());
    assertThat(errorResponse.code()).isEqualTo("VALIDATION_ERROR");
    Map<String, String> fieldErrors = Objects.requireNonNull(errorResponse.fieldErrors());
    assertThat(fieldErrors).containsKey("units");
    assertThat(fieldErrors.get("units")).contains("Collection size exceeds maximum allowed (200)");
  }

  // DELETE tests

  @Test
  void bulkDelete_with199Ids_passesValidationThenReturnsNotFoundForMissingIds() {
    // Given - delete payload with 199 IDs
    Map<String, Object> deletePayload = createBulkDeletePayload(199);
    HttpEntity<Map<String, Object>> request =
        new HttpEntity<>(
            deletePayload, com.catnib.poc.platform.test.SecurityTestUtils.createAuthHeaders());

    // When
    ResponseEntity<Void> response =
        restTemplate.exchange(
            "/api/translation-memories/{tmId}/translation-units",
            HttpMethod.DELETE,
            request,
            Void.class,
            tmId);

    // Then - 404 because IDs don't exist, but this means validation passed (not 400)
    assertThat(response.getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND);
  }

  @Test
  void bulkDelete_with200Ids_passesValidationThenReturnsNotFoundForMissingIds() {
    // Given - delete payload with 200 IDs
    Map<String, Object> deletePayload = createBulkDeletePayload(200);
    HttpEntity<Map<String, Object>> request =
        new HttpEntity<>(
            deletePayload, com.catnib.poc.platform.test.SecurityTestUtils.createAuthHeaders());

    // When
    ResponseEntity<Void> response =
        restTemplate.exchange(
            "/api/translation-memories/{tmId}/translation-units",
            HttpMethod.DELETE,
            request,
            Void.class,
            tmId);

    // Then - 404 because IDs don't exist, but this means validation passed (not 400)
    assertThat(response.getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND);
  }

  @Test
  void bulkDelete_with201Ids_failsValidation() {
    // Given - delete payload with 201 IDs
    Map<String, Object> deletePayload = createBulkDeletePayload(201);
    HttpEntity<Map<String, Object>> request =
        new HttpEntity<>(
            deletePayload, com.catnib.poc.platform.test.SecurityTestUtils.createAuthHeaders());

    // When
    ResponseEntity<ErrorResponse> response =
        restTemplate.exchange(
            "/api/translation-memories/{tmId}/translation-units",
            HttpMethod.DELETE,
            request,
            ErrorResponse.class,
            tmId);

    // Then
    assertThat(response.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
    ErrorResponse errorResponse = Objects.requireNonNull(response.getBody());
    assertThat(errorResponse.code()).isEqualTo("VALIDATION_ERROR");
    Map<String, String> fieldErrors = Objects.requireNonNull(errorResponse.fieldErrors());
    assertThat(fieldErrors).containsKey("ids");
    assertThat(fieldErrors.get("ids")).contains("Collection size exceeds maximum allowed (200)");
  }

  // Helper methods

  private Map<String, Object> createBulkCreatePayload(int count) {
    List<Map<String, Object>> units = new ArrayList<>(count);
    for (int i = 0; i < count; i++) {
      Map<String, Object> unit = new HashMap<>();
      unit.put("stringId", "batch-tu-" + i);
      unit.put("sourceLang", "en");
      unit.put("sourceSeg", "Source segment " + i);

      List<Map<String, String>> variants = new ArrayList<>();
      Map<String, String> variant = new HashMap<>();
      variant.put("targetLang", "ko");
      variant.put("targetSeg", "Target segment " + i);
      variants.add(variant);

      unit.put("variants", variants);
      units.add(unit);
    }

    Map<String, Object> payload = new HashMap<>();
    payload.put("units", units);
    return payload;
  }

  private Map<String, Object> createBulkUpdatePayload(int count, UUID sampleId) {
    List<Map<String, Object>> units = new ArrayList<>(count);
    for (int i = 0; i < count; i++) {
      Map<String, Object> unit = new HashMap<>();
      // Use provided ID for first item, random for others
      unit.put("id", i == 0 ? sampleId.toString() : UUID.randomUUID().toString());
      unit.put("sourceSeg", "Updated segment " + i);
      units.add(unit);
    }

    Map<String, Object> payload = new HashMap<>();
    payload.put("units", units);
    return payload;
  }

  private Map<String, Object> createBulkDeletePayload(int count) {
    Set<String> ids = new HashSet<>(count);
    for (int i = 0; i < count; i++) {
      ids.add(UUID.randomUUID().toString());
    }

    Map<String, Object> payload = new HashMap<>();
    payload.put("ids", ids);
    return payload;
  }
}

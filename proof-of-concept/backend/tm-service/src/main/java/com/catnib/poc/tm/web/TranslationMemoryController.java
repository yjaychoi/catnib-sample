package com.catnib.poc.tm.web;

import com.catnib.poc.common.web.ErrorResponse;
import com.catnib.poc.tm.domain.TranslationMemory;
import com.catnib.poc.tm.domain.TranslationMemoryRepository;
import com.catnib.poc.tm.domain.TranslationMemorySpecifications;
import com.catnib.poc.tm.web.dto.TranslationMemoryRequest;
import com.catnib.poc.tm.web.dto.TranslationMemoryResponse;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.media.ArraySchema;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import java.util.List;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/**
 * REST controller for managing {@link TranslationMemory} entities.
 *
 * <p>Provides endpoints for creating and listing translation memories with optional filtering.
 */
@RestController
@RequestMapping("/api/v1/translation-memories")
@Tag(name = "Translation Memories", description = "Translation memory management operations")
public class TranslationMemoryController {

  private final TranslationMemoryRepository repository;

  TranslationMemoryController(TranslationMemoryRepository repository) {
    this.repository = repository;
  }

  @Operation(
      operationId = "getApiV1TranslationMemories",
      summary = "List all translation memories",
      description =
          "Retrieves all translation memories. Optionally filter by exact name match "
              + "using the 'name' query parameter.")
  @ApiResponses({
    @ApiResponse(
        responseCode = "200",
        description = "Successfully retrieved translation memories",
        content =
            @Content(
                mediaType = MediaType.APPLICATION_JSON_VALUE,
                array =
                    @ArraySchema(
                        schema = @Schema(implementation = TranslationMemoryResponse.class))))
  })
  @GetMapping
  List<TranslationMemoryResponse> list(
      @Parameter(
              description = "Filter translation memories by exact name match",
              example = "Product Manual TM")
          @RequestParam(name = "name", required = false)
          String name) {
    Specification<TranslationMemory> spec = null;
    if (name != null && !name.isBlank()) {
      spec = Specification.where(TranslationMemorySpecifications.nameEquals(name));
    }
    List<TranslationMemory> entities =
        spec == null ? repository.findAll() : repository.findAll(spec);
    return entities.stream().map(TranslationMemoryResponse::fromEntity).toList();
  }

  @Operation(
      operationId = "createApiV1TranslationMemory",
      summary = "Create a new translation memory",
      description = "Creates a new translation memory with the specified name and language pair.")
  @ApiResponses({
    @ApiResponse(
        responseCode = "201",
        description = "Translation memory created successfully",
        content =
            @Content(
                mediaType = MediaType.APPLICATION_JSON_VALUE,
                schema = @Schema(implementation = TranslationMemoryResponse.class))),
    @ApiResponse(
        responseCode = "400",
        description = "Invalid request - validation failed",
        content =
            @Content(
                mediaType = MediaType.APPLICATION_JSON_VALUE,
                schema = @Schema(implementation = ErrorResponse.class)))
  })
  @PostMapping
  @ResponseStatus(HttpStatus.CREATED)
  TranslationMemoryResponse create(@RequestBody @Valid TranslationMemoryRequest request) {
    TranslationMemory entity = repository.save(request.toEntity());
    return TranslationMemoryResponse.fromEntity(entity);
  }
}

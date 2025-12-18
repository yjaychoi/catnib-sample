package com.catnib.poc.tm.api.rest.tu;

import com.catnib.poc.tm.dto.tu.CreateTranslationUnitsCommand;
import com.catnib.poc.tm.dto.tu.TranslationUnitSummary;
import com.catnib.poc.tm.usecase.tu.CreateTranslationUnits;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import java.util.List;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/**
 * REST controller for bulk creation of translation units.
 *
 * <p>This is the primary API for creating TUs. Single-entity creation delegates to this.
 */
@RestController
@RequestMapping("/api/v1/translation-memories/{tmId}/translation-units")
@Tag(name = "Translation Units", description = "Operations on translation units within a TM")
public class CreateTranslationUnitsController {

  private final CreateTranslationUnits createTranslationUnits;

  public CreateTranslationUnitsController(CreateTranslationUnits createTranslationUnits) {
    this.createTranslationUnits = createTranslationUnits;
  }

  @PostMapping
  @ResponseStatus(HttpStatus.CREATED)
  @Operation(
      summary = "Create translation units",
      description = "Creates multiple translation units in a single transaction")
  @ApiResponse(responseCode = "201", description = "Translation units created successfully")
  @ApiResponse(responseCode = "400", description = "Invalid input or language code mismatch")
  @ApiResponse(responseCode = "404", description = "Translation memory not found")
  public List<TranslationUnitSummary> createTranslationUnits(
      @Parameter(description = "Translation memory ID") @PathVariable UUID tmId,
      @Valid @RequestBody CreateTranslationUnitsCommand command) {
    return createTranslationUnits.execute(tmId, command);
  }
}

package com.catnib.poc.tm.api.rest.tu;

import com.catnib.poc.tm.dto.tu.CreateTranslationUnitsCommand;
import com.catnib.poc.tm.dto.tu.CreateTranslationUnitsCommand.TranslationUnitInput;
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
 * REST controller for creating a single translation unit.
 *
 * <p>Delegates to the bulk creation use case internally.
 */
@RestController
@RequestMapping("/api/v1/translation-memories/{tmId}/translation-units")
@Tag(name = "Translation Units")
public class CreateTranslationUnitController {

  private final CreateTranslationUnits createTranslationUnits;

  public CreateTranslationUnitController(CreateTranslationUnits createTranslationUnits) {
    this.createTranslationUnits = createTranslationUnits;
  }

  @PostMapping("/single")
  @ResponseStatus(HttpStatus.CREATED)
  @Operation(
      summary = "Create a single translation unit",
      description = "Creates one translation unit. Internally delegates to the bulk API.")
  @ApiResponse(responseCode = "201", description = "Translation unit created successfully")
  @ApiResponse(responseCode = "400", description = "Invalid input or language code mismatch")
  @ApiResponse(responseCode = "404", description = "Translation memory not found")
  public TranslationUnitSummary createTranslationUnit(
      @Parameter(description = "Translation memory ID") @PathVariable UUID tmId,
      @Valid @RequestBody TranslationUnitInput input) {
    CreateTranslationUnitsCommand bulkCommand = new CreateTranslationUnitsCommand(List.of(input));
    List<TranslationUnitSummary> results = createTranslationUnits.execute(tmId, bulkCommand);
    return results.getFirst();
  }
}

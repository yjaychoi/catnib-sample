package com.catnib.poc.editor.api.rest.documentsegment;

import com.catnib.poc.editor.dto.documentsegment.SearchDocumentSegmentMatchesQuery;
import com.catnib.poc.editor.usecase.documentsegment.SearchMatchingDocumentSegmentIndices;
import com.catnib.poc.platform.pagination.MatchedIndices;
import com.catnib.poc.platform.security.RequireReadScope;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import jakarta.validation.Valid;
import java.util.UUID;
import org.springdoc.core.annotations.ParameterObject;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;

/**
 * Controller for returning document-segment match indices for virtualized jump-to-match behavior.
 */
@DocumentSegmentRestController
public class SearchMatchingDocumentSegmentIndicesController {

  private final SearchMatchingDocumentSegmentIndices searchMatchingDocumentSegmentIndices;

  SearchMatchingDocumentSegmentIndicesController(
      SearchMatchingDocumentSegmentIndices searchMatchingDocumentSegmentIndices) {
    this.searchMatchingDocumentSegmentIndices = searchMatchingDocumentSegmentIndices;
  }

  @Operation(
      operationId = "getDocumentSegmentMatches",
      summary = "Get matching document-segment indices",
      description =
          "Returns row indices of segments matching the supplied search criteria within the full or filtered document result set.")
  @ApiResponse(responseCode = "200", description = "Successfully retrieved match indices")
  @ApiResponse(responseCode = "404", description = "Project, document, or segmentation not found")
  @GetMapping("/search-matches")
  @RequireReadScope
  MatchedIndices matches(
      @PathVariable UUID projectId,
      @PathVariable UUID documentId,
      @PathVariable UUID segmentationId,
      @ParameterObject @Valid SearchDocumentSegmentMatchesQuery query) {
    return searchMatchingDocumentSegmentIndices.execute(
        projectId, documentId, segmentationId, query);
  }
}

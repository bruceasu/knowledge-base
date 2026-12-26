package me.asu.kb.ingestion;

import java.util.List;

/** Fully bounded request with ordered per-unit validation outcomes. */
record ValidatedIngestionRequest(
    String workspaceId,
    List<IngestionUnitValidation> units) {

  ValidatedIngestionRequest {
    units = List.copyOf(units);
  }
}

package me.asu.kb.ingestion;

import java.util.Objects;
import java.util.Optional;

/** Ordered validation outcome for one requested source unit. */
record IngestionUnitValidation(
    Optional<ValidatedIngestionUnit> accepted,
    Optional<IngestionUnitReport> rejected) {

  IngestionUnitValidation {
    accepted = Objects.requireNonNull(accepted, "accepted");
    rejected = Objects.requireNonNull(rejected, "rejected");
    if (accepted.isPresent() == rejected.isPresent()) {
      throw new IllegalArgumentException("exactly one validation outcome is required");
    }
  }

  static IngestionUnitValidation accepted(ValidatedIngestionUnit validated) {
    return new IngestionUnitValidation(Optional.of(validated), Optional.empty());
  }

  static IngestionUnitValidation rejected(IngestionUnitReport report) {
    return new IngestionUnitValidation(Optional.empty(), Optional.of(report));
  }
}

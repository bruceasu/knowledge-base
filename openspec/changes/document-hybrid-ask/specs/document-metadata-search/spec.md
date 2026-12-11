## ADDED Requirements

### Requirement: Hybrid evidence for document questions

With a configured embedding model, standard document ingestion and explicit index rebuild compute chunk vectors. Ask retrieves active chunks independently by full text and cosine similarity. Semantic candidates must match the query model and dimensions and meet the configured similarity floor. Without a model, eligible vector or available query embedding service, ask uses the existing lexical evidence. With no evidence it returns the existing insufficient-evidence answer.

#### Scenario: A paraphrase has no lexical match

- WHEN a question and an active chunk match semantically above the configured threshold
- THEN the chunk can be returned with its source even when Lucene returns no hits

#### Scenario: An identifier appears in the question

- WHEN a question contains an error code, file path or qualified class name
- THEN fusion weights lexical and semantic ranks at 75% and 25%, respectively
- OTHERWISE it uses 40% lexical and 60% semantic

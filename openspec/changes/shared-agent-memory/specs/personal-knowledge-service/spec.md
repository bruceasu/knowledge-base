## ADDED Requirements

### Requirement: Explicit shared memory
The service SHALL retain the existing idempotent note contract and expose optional typed memory. It SHALL distinguish original sources, ordinary notes, facts, decisions and inferences. Only a user-confirmed fact or decision may carry a positive confirmation flag. Saving a conversation SHALL require an explicit note request.

#### Scenario: Agent proposes a decision
- **WHEN** an agent saves a decision and a second agent searches the same authorised collection
- **THEN** the service returns the saved revision and its unconfirmed provenance, and the decision alone is insufficient factual evidence

### Requirement: Version-checked correction and expiry
A correction SHALL name an accessible note and its expected revision in the same collection. A secretary MUST hold read and note-create scopes and be the original author. The browser user MAY confirm or correct an accessible note. Only one pending or successful replacement may claim a predecessor. Failed saves SHALL leave the predecessor effective. Superseded or expired items MUST leave normal recall without implicitly reactivating older versions. An authorised read by id and revision SHALL label historical status.

#### Scenario: Two writers and a restart
- **WHEN** a writer submits a correction and replays its key after restart
- **THEN** the original receipt is returned, a different writer cannot overwrite that note, and ordinary recall omits its superseded predecessor

### Requirement: Scoped recall and evidence
Personal embedding SHALL default to disabled, with no implicit personal model calls. Explicit opt-in SHALL require personal mode and an embedding model. Both search branches SHALL restrict collection, format, tag, date, memory kind and visibility before truncation. Failed vector requests SHALL preserve full-text results with diagnostics. Results SHALL distinguish current evidence from inferences and inaccessible or changed citations. Ignoring a citation's original permissions via stored snapshots is forbidden.

#### Scenario: The current reader cannot see a cited source
- **WHEN** the reader can access a note but lacks the collection grant for its source
- **THEN** that reference is withheld, its citation state is incomplete and the note is not eligible as factual evidence

# Personal knowledge service

## Requirements

### Requirement: Independent secretary API
The service SHALL implement contract 1.0 defined in `docs/handoffs/personal-secretary-knowledge-handoff.md` under `/api/secretary`, preserving existing HTTP contracts. Authentication SHALL use independent revocable Bearer credentials with stable subjects, scopes and collection permissions. No endpoint SHALL require a shared disk or MCP.

#### Scenario: Unauthorized document
- WHEN a document is absent or outside the credential's collections
- THEN the service returns 404 without content or existence disclosure.

### Requirement: Recoverable note creation
The service SHALL persist an accepted request before returning 202. The stable subject and idempotency key SHALL uniquely identify an operation. Same-key different-content requests SHALL return 409. Recovery SHALL reuse the assigned document identity and file location. Saved and searchable SHALL be separate states; deletion SHALL NOT permit replay to recreate a note.

#### Scenario: Timeout and restart
- WHEN the client retries an accepted request after timeout or service restart
- THEN the original operation is returned without creating another note.

### Requirement: Managed original uploads
Each upload SHALL contain one file or ZIP of at most 100,000,000 bytes inclusive. Actual streamed bytes SHALL be bounded irrespective of Content-Length. Rejected partial uploads SHALL be cleaned. Originals SHALL survive extraction failures, and import state SHALL be persistent.

#### Scenario: Oversize upload
- WHEN streamed file content exceeds the limit by one byte
- THEN the service returns 413 and removes incomplete temporary data.

### Requirement: Bounded document extraction
The service SHALL support Markdown, text, HTML, ZIP resource bundles, text PDF and DOCX without OCR. ZIP extraction SHALL allow at most 500,000,000 total expanded bytes, 2,000 entries, 100,000,000 bytes per entry and 100:1 compression ratio. Nested archives SHALL NOT be recursively extracted. Unsafe paths and links SHALL be rejected. XML external entities and active HTML SHALL NOT execute or load remote resources.

#### Scenario: Archive exceeds its budget
- WHEN an expanded archive exceeds any approved bound
- THEN extraction fails with a bounded diagnostic while preserving the original archive.

#### Scenario: Search during original-file extraction

- WHEN a queued upload is extracting text from an immutable original
- THEN a secretary search can run during extraction
- AND interrupted extraction remains recoverable, and a deleted document cannot be recreated by stale work

### Requirement: Protected remote access
Browser pages, APIs, previews and attachments SHALL require Caddy/Authelia authentication, with application write-origin/CSRF checks. Only exact secretary API routes SHALL bypass browser login, and they SHALL still verify service credentials. Backend listeners SHALL not be remotely reachable around the proxy. Authentication outages SHALL fail closed.

#### Scenario: Forged identity header
- WHEN an untrusted caller provides an identity header
- THEN the caller cannot obtain authenticated browser access.

### Requirement: Evidence and rollout
FD-001 acceptance 1–8 and its design govern initial implementation. Runtime security and recovery checks not executed SHALL be recorded as unverified. MCP retirement SHALL occur only after HTTP replacements are implemented, with shared domain capabilities preserved and existing MCP stable specifications reconciled.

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

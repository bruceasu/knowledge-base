## MODIFIED Requirements

### Requirement: Model adapters and independent embeddings
The launcher MUST allow OpenAI and DeepSeek through the official OpenAI Java SDK, and Codex app-server over stdio using an explicit absolute executable. The default MUST allow local import and retrieval without paid generation. A Codex request MUST isolate its thread, reject approval requests and accept only a completed matching turn. Embeddings MUST use separate credentials and a separately selected model. The DeepSeek endpoint defaults to `https://api.deepseek.com/chat/completions` and the model to `deepseek-flash`. Retired provider settings MUST NOT redirect documents to another service.

#### Scenario: Operator selects DeepSeek
- **WHEN** the operator sets `llm_provider` to `deepseek` and supplies `DEEPSEEK_API_KEY`
- **THEN** the launcher uses that key for DeepSeek and applies the configured endpoint and model or their defaults

#### Scenario: Operator selects generation only
- **WHEN** an operator configures chat without a vector model
- **THEN** full-text retrieval remains available and no embedding request is submitted

## ADDED Requirements

### Requirement: Grounded document answers
Document Q&A SHALL exclude managed personal paths and use active, indexed, revision-matched chunks. The server MUST verify each cited source id and literal quote against the selected excerpts and recheck the source revision before publishing a generated answer. Missing or unverifiable evidence MUST yield an explicit insufficient-evidence result. Diagnostic echo and disabled generation MUST be identifiable.

#### Scenario: Source changes during generation
- **WHEN** a source changes while a model is composing an answer
- **THEN** the response contains no claim, excerpt or prompt from the invalidated version

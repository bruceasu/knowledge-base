# TODO

- [x] Replace retired clients with the OpenAI Java SDK 4.32.0 and Codex app-server stdio. Separate embedding credentials, keep disabled generation and diagnostic echo.
- [x] Reuse note receipts for explicit saves, typed provenance, expiry, and version-checked publication. Leave legacy idempotency hashes intact.
- [x] Limit lexical and semantic recall to authorised, current candidates. Report missing vectors and query failures. Keep personal embedding opt-in independent from chat.
- [x] Attach versioned excerpts, verify literal quotes and recheck the source after generation. Preserve access to explicitly requested historical revisions.
- [x] Provide browser search, user confirmation, correction and source links. Update the launcher example, README, deployment guide, secretary contract and stable specifications.
- [x] Cover the real local HTTP boundary with temporary credentials and exercise restart, publication failure, conflicting writers, private recall, missing citations and unsupported answers.

## Verification

The isolated worktree started at main commit `4a42994`. The installed AIW CLI rejected `aiw new shared-agent-memory --backend auto` with `plugin not found`. The operator approved the Git worktree fallback and subsequently requested delivery to the current branch, verified as `main`. Pre-existing local edits on `main` are separate from this feature commit. No AIW lifecycle transition or archival was performed.

On 2026-12-13 (Japan time), offline compilation used a JDK 21 compiler targeting Java 17. The initial 53-test run caught four failures. HTTP integration fixtures were isolated from the operator's config, JSONL parsing was corrected for empty objects, and non-float embedding encodings were rejected. The next 57-test run exposed CRLF splitting in a new test. All 11 chunker cases passed after keeping CRLF atomic. The final focused Maven package run passed **59 tests with zero failures, errors or skips** and produced the shaded JAR. Maven reported overlapping resource and module descriptor warnings. Node syntax checks emitted no errors.

```powershell
mvn -o '-Dmaven.compiler.fork=true' '-Dmaven.compiler.executable=C:/green/jdk-21.0.8/bin/javac.exe' compile
mvn -o '-Dmaven.compiler.fork=true' '-Dmaven.compiler.executable=C:/green/jdk-21.0.8/bin/javac.exe' '-Dtest=LlmClientFactoryTest,OpenAiLlmClientTest,OpenAiEmbeddingClientTest,CodexAppServerSessionTest,SingleWorkspaceLauncherTest,SharedAgentMemoryTest,PersonalSearchTest,PersonalPagingTest,GroundedAnswerTest,KnowledgeBaseTest,KnowledgeBaseSummaryTest,KnowledgeBaseSessionTest,KnowledgeBaseEmbeddingTest,TextChunkerTest,SingleWorkspaceHttpIntegrationTest#firstDirectoryImportReturnsTheSampleFileAsAnAskSource+askWithOneSourceSkipsThePreviousWinnerAfterDetach' test
mvn -o '-Dmaven.compiler.fork=true' '-Dmaven.compiler.executable=C:/green/jdk-21.0.8/bin/javac.exe' '-Dtest=TextChunkerTest' test
node --check webui/app.js
node --check webui/personal.js
mvn -o '-Dmaven.compiler.fork=true' '-Dmaven.compiler.executable=C:/green/jdk-21.0.8/bin/javac.exe' '-Dtest=SecretaryMemoryHttpTest,LlmClientFactoryTest,OpenAiLlmClientTest,OpenAiEmbeddingClientTest,CodexAppServerSessionTest,SingleWorkspaceLauncherTest,SharedAgentMemoryTest,PersonalSearchTest,PersonalPagingTest,GroundedAnswerTest,KnowledgeBaseTest,KnowledgeBaseSummaryTest,KnowledgeBaseSessionTest,KnowledgeBaseEmbeddingTest,TextChunkerTest,SingleWorkspaceHttpIntegrationTest#firstDirectoryImportReturnsTheSampleFileAsAnAskSource+askWithOneSourceSkipsThePreviousWinnerAfterDetach' package
```

The tests use temporary SQLite/Lucene state, loopback HTTP, deterministic vectors and captured protocol fixtures. The HTTP secretary test verifies two independent identities, idempotent replay, denied cross-writer updates, browser confirmation, current recall and historical reading. Model requests do not use production credentials.

Final static inspection found no whitespace errors with `git diff --check` or missing local links in the updated guides. The shaded JAR contains the expected HTTP main class, SDK, SQLite driver and memory adapters. The packaged app.js, personal.js, personal.html and personal.css match both source trees. No retired client class or root config.toml was bundled. The separately authorised local DeepSeek configuration references the environment variable without a generic model override.

The generated `target/knowledge-base-1.0.0-SNAPSHOT.jar` is 87,353,855 bytes. SHA-256 is `0191B3E1E9A8293C39A74A32DB292182FFDF43F0DCECBA4313A2032380618145`.

%% Calibrate multilingual recall, unsupported questions and cosine thresholds with representative data before relying on a specific embedding model. The tests prove ranking mechanics, not language quality.

%% Live OpenAI, DeepSeek and Codex execution, a browser walkthrough, the separate secretary client, reverse proxy deployment and the complete repository test suite remain unverified. Literal source matching cannot establish semantic entailment.

%% The embedding backfill uses the existing explicit index rebuild. It can incur charges and may exceed the HTTP deadline on large collections. Disabling private vector search does not erase existing local vectors.

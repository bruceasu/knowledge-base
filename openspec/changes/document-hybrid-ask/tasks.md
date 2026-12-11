# TODO

- [x] Connect configured embeddings to standard imports and index rebuild.
- [x] Add independent active-root semantic retrieval, cutoff, weighted fusion and lexical fallback.
- [x] Document configuration and add deterministic retrieval regression cases.

## Verification

Static call-path review covers launcher, ingestion, SQLite eligibility, RRF and ask evidence. Focused tests added to KnowledgeBaseEmbeddingTest. Production compilation passed offline with the project release target 17 using `mvn -o -Dmaven.compiler.fork=true -Dmaven.compiler.executable=C:/green/jdk-21.0.8/bin/javac.exe compile`. The default JDK 25 compilation failed on existing Lombok-generated HTTP accessors. On 2026-12-11, `mvn -o -Dmaven.compiler.fork=true -Dmaven.compiler.executable=C:/green/jdk-21.0.8/bin/javac.exe -Dtest=KnowledgeBaseEmbeddingTest test` passed all 4 tests with zero failures, errors or skips. The suite uses fixture vectors. Real-model calibration remains pending.

%% Measure real-model recall@5, identifier top-1 and false evidence on unanswerable questions before tuning the initial weights or cosine floor.

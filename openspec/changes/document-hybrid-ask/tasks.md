# TODO

- [x] Connect configured embeddings to standard imports and index rebuild.
- [x] Add independent active-root semantic retrieval, cutoff, weighted fusion and lexical fallback.
- [x] Document configuration and add deterministic retrieval regression cases.

- [x] Require adjacent Han matches in the lexical branch for Chinese queries without Latin letters or digits.

- [x] Add document scope selection and bounded model-assisted query reformulation for document Q&A.
- [x] Preserve cited answers, ask for scope when evidence points to conflicting versions, and retain abstention.

- [x] Include Japanese query terms and preserve Japanese kana matches without requiring language metadata.

## Verification

Static call-path review covers launcher, ingestion, SQLite eligibility, RRF and ask evidence. Focused tests added to KnowledgeBaseEmbeddingTest. Production compilation passed offline with the project release target 17 using `mvn -o -Dmaven.compiler.fork=true -Dmaven.compiler.executable=C:/green/jdk-21.0.8/bin/javac.exe compile`. The default JDK 25 compilation failed on existing Lombok-generated HTTP accessors. On 2026-12-11, `mvn -o -Dmaven.compiler.fork=true -Dmaven.compiler.executable=C:/green/jdk-21.0.8/bin/javac.exe -Dtest=KnowledgeBaseEmbeddingTest test` passed all 4 tests with zero failures, errors or skips. The suite uses fixture vectors. Real-model calibration remains pending.

Windows focused Maven verification passed all 10 tests across GroundedAnswerTest, KnowledgeBaseEmbeddingTest and the virtual-project HTTP regression. With the temporary AIW-DE files, the unrelated Cantonese question returned zero virtual-project results and insufficient evidence from document ask. The Task retry paraphrase had no lexical project hit until rewritten with the source terminology.

Windows offline Maven packaging and 16 focused tests passed, including scoped HTTP, escaping rejection, WebUI resource consistency, embedding retrieval and deterministic model fixtures for Cantonese, Chinese, English, version clarification and abstention. Live answer-model quality has not been measured.

Windows offline focused validation passed 14 tests after adding Japanese support, including Cantonese questions retrieving Japanese excerpts, Japanese questions retrieving Chinese excerpts, and kana lexical matching. Cross-language answer generation used deterministic model fixtures.

%% Measure real-model recall@5, identifier top-1 and false evidence on unanswerable questions before tuning the initial weights or cosine floor.

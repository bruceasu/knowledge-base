# Hybrid document ask

Use the existing chunk embeddings and an explicitly configured Ollama endpoint. Keep the personal import path local. Ordinary imports compute embeddings after the document transaction. Explicit index rebuild backfills existing shared documents. No schema change.

Each branch supplies up to max(20, topK) candidates. Scan model- and dimension-matched active SQLite rows, evaluate cosine, retain the highest eligible candidates in a bounded heap. Fuse by chunk identity with weighted RRF, k=20 and one-based ranks. Break score ties by chunk ID. Return existing source references and generate from selected evidence. The new path applies to document ask only.

%% Exact vector scanning is linear in corpus size and dimension. The initial 0.70 threshold needs per-model evaluation with labelled Cantonese paraphrases, exact identifiers and unsupported questions.

# Hybrid document ask

Use the existing chunk embeddings and the configured OpenAI-compatible embedding endpoint. Ordinary imports compute embeddings after the document transaction. Personal embeddings require separate opt-in. Index rebuild reuses valid vectors and backfills missing or incompatible ones. Operators can request a full refresh with `refreshEmbeddings`. No schema change.

Each branch supplies up to max(20, topK) candidates. Scan model- and dimension-matched active SQLite rows, evaluate cosine, retain the highest eligible candidates in a bounded heap. Fuse by chunk identity with weighted RRF, k=20 and one-based ranks. Break score ties by chunk ID. Return existing source references and generate from selected evidence. The new path applies to document ask only.

%% Exact vector scanning is linear in corpus size and dimension. The initial 0.70 threshold needs per-model evaluation with labelled Cantonese paraphrases, exact identifiers and unsupported questions.

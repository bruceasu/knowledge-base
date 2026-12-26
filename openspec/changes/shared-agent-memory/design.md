# Shared agent memory

## Model boundary

Use OpenAI Java SDK 4.32.0 behind the existing client interfaces. Keep chat, embeddings and their keys separate. An explicit provider selects chat. Codex uses a configured absolute executable, stdio, an ephemeral thread and a bounded wait. Only a completed turn with a final message is a successful generation. No prompt is placed in process arguments. Reject retired settings at startup and explain migration.

## Memory boundary

Reuse the secretary's scoped collections, durable note creation, revisions, and citation links. A save needs an explicit note request. Chat text alone has no write effect. A correction must validate the old revision and writer, and must not hide the last saved version on failed publication. Keep old versions for authorised history reads.

Run permission and freshness checks before ranking. Reuse the document hybrid ranking for eligible text with an independent embedding opt-in. Keep original documents, human decisions, AI inferences, and legacy unclassified notes distinct. Provide verifiable excerpts. When evidence is missing or cannot be attributed, decline to assert an answer.

%% Evaluation against a live multilingual corpus and provider credentials remains separate from deterministic regression tests.

## Publication and read consistency

Keep optional fields in the canonical operation JSON. New receipts retain provenance, the predecessor link and the deadline. Replaying a legacy request omits the additional input entirely, preserving its original digest. Check ownership, collection, read scope, expected revision, file content and pending claims before accepting a correction. Check the target again when the existing worker resumes a pending save. Only a successful operation changes the current set. A deleted or expired successor still suppresses its predecessor. No new tables, migrations or bearer scopes are needed.

Publish personal notes through the existing worker and create optional vectors after the save receipt. Before storing a vector, recheck that its document and chunk still exist and are current. Rebuild skips managed private text if consent is off. Restrict semantic retrieval in SQLite before cosine ranking using the same allowed ids as Lucene. Revalidate current references with the reader's credentials and never send managed private paths to the general answer model.

## Evidence and timing

Do not hold the knowledge base monitor over answer generation. Capture indexed evidence, release the monitor, verify every returned quotation and recheck active state, revision and file hash before returning content. A failed check yields an explicit insufficient-evidence response. Provider responses and prompts are excluded from failure messages. Normal and personal HTTP requests keep a 10-second budget. Document Q&A allows 135 seconds for rewriting and answering. Document operations that may perform multiple model requests allow 150 seconds. SDK embeddings use a 5-second timeout, with 60 seconds for chat and a 60-second limit per Codex session.

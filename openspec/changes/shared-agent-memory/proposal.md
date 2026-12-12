# Shared agent memory and model adapters

A secretary should remember an explicit request, find it across languages, show how it knows, and stop relying on a superseded decision. Keep the existing workspace, collection permissions, note receipts, and local search available without model credentials.

Replace the previous generation and embedding clients. Use the official OpenAI Java SDK for OpenAI and compatible DeepSeek chat, a dedicated Codex app-server session for generation, and separately configured embeddings. Never switch an existing installation to a paid provider implicitly.

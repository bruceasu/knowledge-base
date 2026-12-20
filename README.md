# knowledge-base

[中文](README.zh.md)

`knowledge-base` is a self-hosted personal knowledge service with a single local workspace, document ingestion, SQLite-backed projections, Lucene BM25 retrieval, evidence-aware context building, a bundled WebUI, and a personal secretary HTTP API.

## Models and shared memory

The JAR supports local search out of the box. Text generation starts disabled. Choose `openai`, `deepseek` or `codex-app-server` for generation. Configure an embedding model and its key separately. Managed notes and secretary queries use embeddings only when `personal_embedding_enabled = true`. The personal UI supports explicit saves, source links, confirmation, expiry and version-checked corrections.

Use [config-example.toml](config-example.toml) as a starting point. Supply a workspace root in the file or through `--workspace-root` or `KB_WORKSPACE_ROOT`.

See the [model migration and memory guide](docs/shared-agent-memory.zh.md) and the [secretary API contract](docs/handoffs/personal-secretary-knowledge-handoff.md). The examples below select `echo` for a local diagnostic run.

## Quick start

Requirements: JDK 17+, Maven 3.9+, and an empty writable workspace directory.

```bash
mvn clean package
test -e config-dev.toml || cp config-example.toml config-dev.toml
java -jar target/knowledge-base-1.0.0-SNAPSHOT.jar --config config-dev.toml --llm-provider echo
```

For a fresh `config-dev.toml`, the example settings are:

```toml
workspace_root = "./service-workspace"
port = 8080
llm_provider = "echo"
```

To load the configuration automatically at startup, save your edited file as `$HOME\.config\knowledge\config.toml` on Windows (PowerShell) or `~/.config/knowledge/config.toml` on Linux/macOS. With `KB_CONFIG` unset, run `java -jar target/knowledge-base-1.0.0-SNAPSHOT.jar` without `--config`. If you move an existing configuration, use an absolute `workspace_root` to keep using the same workspace.

Verify and open:

```bash
curl http://127.0.0.1:8080/api/health
curl http://127.0.0.1:8080/api/ready
```

- WebUI: <http://127.0.0.1:8080/>
- Management: <http://127.0.0.1:8080/webui/manage.html>

Once readiness returns HTTP 200, open a second shell in the directory containing `config-dev.toml`. Create a sample file, import it, and search for a word that appears only in its body:

```bash
mkdir -p service-workspace/docs
printf '%s\n' '# First import' '' 'The marker is kbquartzfox.' > service-workspace/docs/first-import.md
curl -fsS -X POST http://127.0.0.1:8080/api/ingest/dir \
  -H 'Content-Type: application/json' -d '{"root":"docs"}'
curl -fsS -X POST http://127.0.0.1:8080/api/ask \
  -H 'Content-Type: application/json' -d '{"question":"kbquartzfox","topK":1}'
```

In the second response, `sources[0].path` should end with `first-import.md` and its `snippet` should contain `kbquartzfox`. The echo provider runs locally. For imported files, `/api/ask` searches the document index. The WebUI uses `/api/knowledge/search` for engineering knowledge objects. On the management page, importing a file or syncing a directory reveals a link to file Q&A. Enter a term from the file to see its cited source.

The ingestion path must be inside the configured workspace. The [Chinese user
and deployment guide](docs/user-guide.zh.md) covers configuration, daily usage,
personal collection, backup, upgrade, and troubleshooting.

## Development

From the repository root, start from source with `KB_CONFIG="$PWD/config-dev.toml" bash scripts/start-maven.sh`. The development guide includes the equivalent PowerShell command and explains how to use a separate workspace and port for development. [Development and maintenance guide](docs/user-guide.zh.md#开发工作流)

If Maven reports `exactly one workspace root is required`, check which configuration file the launcher actually loaded and whether it supplies `workspace_root`. To select a file explicitly with Maven Exec, pass `-Dexec.args=--config config-dev.toml` as one argument. [Configuration precedence](docs/user-guide.zh.md#配置来源与优先级)

## Runtime boundaries

- One process owns exactly one configured `workspace_root`; never open one workspace from multiple processes.
- HTTP is available only under `/api`. Legacy `/api/v1`, logical workspace routing, and the old CLI are removed.
- The WebUI is bundled in the executable jar.
- MCP is retired; secretary access uses the authenticated HTTP contract.
- HTTP binds to loopback. Personal mode requires application credentials plus same-host Caddy/Authelia; TLS terminates at Caddy.
- Keep SQLite, WAL/SHM files, and Lucene indexes on a host-local filesystem.

## 秘书接入与个人资料收集

MCP 入口已退役。秘书使用 HTTP API 1.0；参见 [接入契约](docs/handoffs/personal-secretary-knowledge-handoff.md)。个人资料模式提供上传、笔记、处理进度与受保护阅读，部署方式见 deploy/personal/。

## Documentation

The source repository includes a Chinese assessment of document Q&A, secretary search, and long-term AI memory in `docs/knowledge-base-ai-memory-review.zh.md`, with proposed fixes and acceptance criteria.

- [Product introduction and FAQ (Chinese)](docs/introduction-faq.zh.md)
- [User and deployment guide (Chinese)](docs/user-guide.zh.md)
- [Single-workspace service guide](docs/single-workspace-service.md)
- [Article editing](docs/article-editing.md)
- [Configuration example](config-example.toml)
- [Environment-variable example](env.example) (values are referenced from TOML; the service does not load `.env` automatically)

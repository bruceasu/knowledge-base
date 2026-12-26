# knowledge-base 用户与部署手册

本文涵盖单工作区服务的快速开始、源码开发、配置维护、部署和运维。

> 一个进程只支持一个本地 workspace。旧 `/api/v1`、逻辑 workspace 注册/选择和旧 CLI 已移除，也不提供旧数据自动迁移。

## 1. 支持范围

- HTTP API 只位于 `/api`；WebUI 随 jar 打包。
- MCP 已退役，秘书采用独立凭证接入 HTTP。
- 同一个 workspace 不能被多个 知识库服务进程同时打开。
- SQLite、WAL/SHM 和 Lucene 索引必须位于主机本地文件系统。
- 个人资料模式支持服务凭证和可信代理认证；TLS 由 Caddy 终止，不提供集群或官方容器镜像。

## 2. 环境要求

- JDK 17+；项目编译目标为 Java 17。
- Maven 3.9+。
- 一个不存在或为空、服务账号可读写的 workspace 目录。
- 可选的生成服务包括 OpenAI、DeepSeek 和 Codex App Server。全文检索无需模型。
- 可选：ripgrep、Universal Ctags、Git 的绝对可执行文件路径。

```bash
java -version
mvn -version
```

## 3. 五分钟快速开始

### 构建

```bash
mvn clean package
```

产物是 `target/knowledge-base-1.0.0-SNAPSHOT.jar`，默认入口为 `me.asu.kb.http.SingleWorkspaceHttpServerMain`。

### 配置

从仓库根目录创建开发配置。如果文件已经存在，保留原有内容并直接编辑。

```bash
test -e config-dev.toml || cp config-example.toml config-dev.toml
```

PowerShell：

```powershell
if (-not (Test-Path -LiteralPath .\config-dev.toml)) {
    Copy-Item config-example.toml config-dev.toml
}
```

`workspace_root` 的相对路径以配置文件所在目录为准。下面的值会把工作区放在仓库根目录的 `service-workspace/`。

最小配置：

```toml
workspace_root = "./service-workspace"
port = 8080
llm_provider = "echo"
```

`echo` 适合部署 smoke check，但不提供真实模型回答。

### 启动与验证

```bash
java -jar target/knowledge-base-1.0.0-SNAPSHOT.jar --config config-dev.toml
```

另开终端：

```bash
curl http://127.0.0.1:8080/api/health
curl http://127.0.0.1:8080/api/ready
```

- `/health`：进程存活检查。
- `/ready`：完整 composition 就绪时返回 200，否则返回 503。
- 使用页：<http://127.0.0.1:8080/>
- 管理页：<http://127.0.0.1:8080/webui/manage.html>

### 第一次导入与搜索

等待 `/api/ready` 返回 HTTP 200 后，在 `config.toml` 所在目录另开终端。下面使用前述 `./service-workspace` 和本地 `echo` 配置。`root` 相对于服务的工作区，示例关键词只出现在 Markdown 正文中。

Linux/macOS 可执行以下命令。

```bash
mkdir -p service-workspace/docs
printf '%s\n' '# First import' '' 'The marker is kbquartzfox.' > service-workspace/docs/first-import.md
curl -fsS -X POST http://127.0.0.1:8080/api/ingest/dir \
  -H 'Content-Type: application/json' -d '{"root":"docs"}'
curl -fsS -X POST http://127.0.0.1:8080/api/ask \
  -H 'Content-Type: application/json' -d '{"question":"kbquartzfox","topK":1}'
```

PowerShell 可执行以下命令。

```powershell
New-Item -ItemType Directory -Force service-workspace/docs | Out-Null
Set-Content -Path service-workspace/docs/first-import.md -Encoding utf8 -Value '# First import', '', 'The marker is kbquartzfox.'
$api = 'http://127.0.0.1:8080/api'
Invoke-RestMethod -Method Post -Uri "$api/ingest/dir" -ContentType 'application/json' -Body '{"root":"docs"}'
$result = Invoke-RestMethod -Method Post -Uri "$api/ask" -ContentType 'application/json' -Body '{"question":"kbquartzfox","topK":1}'
$result.sources | Select-Object path, snippet
```

导入请求返回 `ok: true`。问答响应的 `sources[0].path` 应以 `first-import.md` 结尾，`snippet` 中应有 `kbquartzfox`。这两个字段可验证文档索引已经能搜到刚导入的正文。工程知识对象使用另一条检索入口 `/api/knowledge/search`。在管理页导入文件或同步目录后，可点击「查询刚导入的文件」，输入正文关键词并查看引用。

### 开发工作流

开发时从仓库根目录用 Maven 编译并启动 HTTP 入口。Linux/macOS 可用启动脚本。

```bash
KB_CONFIG="$PWD/config-dev.toml" bash scripts/start-maven.sh
```

PowerShell 可直接调用同一个 Maven 入口。将整个 `-Dexec.args=...` 作为一个参数传入。

```powershell
mvn compile org.codehaus.mojo:exec-maven-plugin:3.5.0:java `
    '-Dexec.mainClass=me.asu.kb.http.SingleWorkspaceHttpServerMain' `
    '-Dexec.args=--config config-dev.toml'
```

如果启动脚本显式传入 `--config config.toml`，该参数优先于 `KB_CONFIG`。要切换配置，使用上面的 Maven 命令并替换文件名。

服务启动后，用 `/api/health` 和 `/api/ready` 验证状态。开发服务与日常实例并行运行时，为开发配置使用独立的 `workspace_root` 和 `port`，并检查 `KB_WORKSPACE_ROOT`、`KB_PORT` 是否覆盖了 TOML。

修改配置加载或校验代码后，可运行两个相关测试类。构建发布用 Jar 使用 `mvn clean package`。

```text
mvn "-Dtest=SingleWorkspaceLauncherTest,SingleWorkspaceServiceConfigTest" test
```

发布后可用 `scripts/start-jar.sh` 或 `scripts/start-jar.ps1` 启动，并传入 `--config`。如需 ZIP，运行 `scripts/package-with-jre.sh` 或 `scripts/package-without-jre.sh`，PowerShell 使用同名 `.ps1`。产物位于 `target/distributions/`。带 JRE 的版本需要 JDK 自带的 `jdeps`、`jlink`，并与打包主机的操作系统和架构匹配。不带 JRE 的版本要求目标机器安装 Java 17+。

## 4. 配置参考

### 配置来源与优先级

配置文件使用平面的 `key = value` 格式。启动器按 `--config`、`KB_CONFIG`、用户目录中的 `.config/knowledge/config.toml` 的顺序选择 TOML。Windows 的自动路径为 `$HOME\.config\knowledge\config.toml`。仓库当前目录中的 TOML 需要显式选择。自动路径不存在时，仍可通过 CLI 或环境变量提供必填值。

无论选用哪个 TOML，启动器都会读取当前服务账号用户目录中的 `.config/knowledge/env`（如存在）。该文件支持 `KEY=VALUE`、`export KEY=VALUE` 和注释，按文本解析。格式见 [env.example](../env.example)。

配置优先级从高到低为：CLI 参数 > 系统环境变量 > `~/.config/knowledge/env` > TOML > 程序默认值。配置项环境变量使用 `KB_` 加大写配置键，例如 `KB_PORT`、`KB_WORKSPACE_ROOT`、`KB_LLM_PROVIDER`；`OPENAI_API_KEY` 和 `DEEPSEEK_API_KEY` 也可直接设置对应密钥。TOML 值支持 `${ENV_NAME}` 展开，优先读取系统环境变量，再读取 `env` 文件中的变量；引用的变量未定义时启动失败。相对 TOML 中的 `workspace_root` 按配置文件所在目录解析；环境变量或 CLI 提供的相对路径按启动进程当前目录解析。CLI 使用 `--kebab-case`，TOML 使用 `snake_case`；`--config` 只能出现一次。

| TOML / CLI | 默认值 | 说明 |
| --- | --- | --- |
| `workspace_root` / `--workspace-root` | 无 | 必填，必须恰好一个 |
| `port` / `--port` | `8080` | HTTP 端口，1–65535 |
| `llm_provider` / `--llm-provider` | `disabled` | `openai`、`deepseek`、`codex-app-server`（别名 `codex`）、`disabled` 或调试用 `echo`。兼容 TOML 键 `llm` |
| `model` / `--model` | 空 | 非空时覆盖当前生成服务的模型名称 |
| `openai_url` | `https://api.openai.com/v1/chat/completions` | OpenAI Java SDK 聊天端点 |
| `openai_model` | `gpt-4o-mini` | OpenAI 聊天模型 |
| `openai_api_key` | 未设置 | 可通过 `OPENAI_API_KEY` 提供 |
| `codex_executable` | 空 | 使用 Codex 时必填，已登录的服务账号可执行的绝对路径 |
| `codex_model` | 空 | 由 Codex 选择默认模型 |
| `embedding_model` | 空 | 空值关闭向量化 |
| `embedding_url` | `https://api.openai.com/v1/embeddings` | 兼容 OpenAI Embeddings 的端点 |
| `embedding_api_key` | 未设置 | 启用向量化时必须提供，可用 `KB_EMBEDDING_API_KEY` |
| `embedding_min_cosine` | `0.70` | 语义候选最低余弦相似度，范围 (0, 1] |
| `personal_embedding_enabled` | `false` | 允许将个人正文及秘书或个人搜索词发送给向量服务，需启用个人知识库和向量模型 |
| `deepseek_url` | `https://api.deepseek.com/chat/completions` | DeepSeek 请求端点 |
| `deepseek_model` | `deepseek-flash` | DeepSeek 模型 |
| `deepseek_api_key` | 未设置 | 可通过 `DEEPSEEK_API_KEY` 提供 |
| `ripgrep_executable` | 从 `PATH` 查找 `rg` | ripgrep 绝对路径 |
| `ctags_executable` | 从 `PATH` 查找 `ctags` | Universal Ctags 绝对路径 |
| `git_executable` | 从 `PATH` 查找 `git` | Git 绝对路径 |
| `virtual_project_sync_interval` / `--virtual-project-sync-interval` | 未启用 | ISO-8601 fixed delay，`PT1M` 至 `P1D` |
| `virtual_project_sync_concurrency` / `--virtual-project-sync-concurrency` | `2` | 定时同步并发数，1–32 |

外部工具也可使用对应的 CLI 形式 `--ripgrep-executable`、`--ctags-executable` 和 `--git-executable`。显式路径必须是绝对路径。配置为空时，服务启动时按进程 `PATH` 中的绝对目录顺序查找可执行文件，Windows 使用 `.exe`。找不到时，对应工具报告不可用。

使用 DeepSeek 时，在 TOML 中设置 `llm_provider = "deepseek"`，再在系统环境或 `~/.config/knowledge/env` 中设置 `DEEPSEEK_API_KEY`。端点和模型可省略，默认值见上表及 [DeepSeek 官方 API 文档](https://api-docs.deepseek.com/api/create-chat-completion/)。

旧版 Ollama 已移除。升级前请按[模型迁移与共用记忆指南](shared-agent-memory.zh.md)清理旧的模型名和端点。原先使用 Gemini、Groq 或 Copilot 的安装也需要移除对应的旧配置。

密钥建议通过 `~/.config/knowledge/env` 或系统环境变量提供，不要提交实际密钥。也可在 TOML 中展开：

```toml
openai_api_key = "${OPENAI_API_KEY}"
```

以下旧字段会令启动失败：`workspace`、`workspace_id`、`workspaces`、`server_workspace`、`server_root`、`server_roots`，以及 `--workspace`、`--workspace-id`、`--server-workspace`、`--server-root`。

## 5. Workspace 布局

首次启动只接受不存在或为空的根目录，并创建：

```text
service-workspace/
├── .engineering-knowledge-workspace.json
├── document/
├── state/
│   └── engineering.sqlite
└── index/
    └── engineering/
```

marker 格式为 `engineering-knowledge-single-workspace`、版本 `1`。非空但无 marker、marker 损坏/版本不兼容、旧数据库或索引布局都会被拒绝。不要手工编辑 marker、SQLite、WAL/SHM 或 Lucene 文件。

## 6. 部署

建议分开程序和持久化数据：

```text
/opt/knowledge-base/       # jar 与 config
/var/lib/knowledge-base/   # workspace_root，服务账号独占读写
```

Windows 可使用 `C:\apps\knowledge-base` 与 `D:\data\knowledge-base`。

稳定前台命令：

```bash
java -jar /opt/knowledge-base/knowledge-base-1.0.0-SNAPSHOT.jar \
  --config /opt/knowledge-base/config.toml
```

进程管理器应负责固定工作目录/服务账号、注入密钥、收集输出、发送正常终止信号，并使用 `/api/health` 和 `/api/ready` 探测。必须阻止两个实例使用同一 workspace。

### 网络与安全

HTTP 没有内建认证或 TLS，也没有独立 bind-host 配置。不要直接暴露到不可信网络。远程访问应由操作方通过防火墙、受控网络或带认证/TLS 的反向代理保护。代理应保留 `/api` 和 `/webui`，不要创建 `/api/v1` 转发或注入 workspace header。

### 停止

发送正常终止信号（前台可 `Ctrl+C`）。shutdown hook 会停止接收新操作并关闭 HTTP、应用、SQLite 和索引资源。

## 7. WebUI 与 HTTP API

使用页支持检索、基于检索证据的问答、知识对象查看和 session；管理页支持服务状态、内容导入、索引重建、根目录管理、文档元数据以及虚拟项目的资源和同步状态。界面始终连接当前服务实例的唯一 workspace，没有 workspace 选择器。

### 使用页操作

1. 在“检索”模式输入关键词并开始检索；结果卡片显示标题、摘要、来源位置、scope、freshness 和证据数量（服务有返回时）。
2. 切换到“问答”模式提出问题。回答会附带检索来源；可从同一页面继续提问并查看当前 session 的活动记录。
3. 结果为空时调整关键词或问题；出现错误时先查看活动记录中的安全诊断，再使用页面提供的重试/刷新操作。请求进行中对应按钮会暂时禁用，避免重复提交。
4. 如果结果标记为不完整、部分可用或 freshness 不可用，应把它当作受限结果；到管理页检查服务状态和索引同步情况后再重试。

来源路径、行号、scope 或 freshness 未由服务提供时，页面会显示不可用状态，不代表来源不存在或内容一定是最新的。切换 session 后，回答来源会跟随当前 session 更新。

### 管理页操作

- 管理页按路径排列文档，每页最多 50 份。输入路径片段并点击“筛选”，或用“上一页”“下一页”浏览。没有匹配结果时，编辑表单会停用。
- 选择文档可查看生效的元数据及其来源。编辑手工标题、摘要、标签或关键词并保存，只更新改过的字段。清空手工值会移除该覆盖，其他来源可以继续生效。正文和修订号保持原值。
- “刷新全部状态”重新读取服务状态。“刷新文档”保留当前筛选条件，并尽量保留已选文档。
- 同步目录用于增量摄取指定的服务端本地目录；重建索引用于从已有业务数据重新生成检索投影，通常只在恢复或修复时使用。
- 根目录的“解除关联”保留历史数据；“清理”会删除关联数据并要求再次确认。执行前核对目录和操作提示。清理失败时查看目录的失败原因，可从该目录重试。
- 在“虚拟项目”区域选择项目后，可查看其资源引用、索引状态和最近同步结果，并显式触发同步。同步失败或部分完成时，先刷新项目状态并阅读诊断，再决定是否重试。

虚拟项目资源是本机路径引用；添加或移除引用不会复制、移动或删除源文件。路径策略会拒绝当前服务未获准访问的路径。WebUI 不提供虚拟项目源文件写入/删除入口；文件 API 的边界见下文虚拟项目章节。

所有路由以 `/api` 开头：

| 功能 | 路由 |
| --- | --- |
| 状态 | `GET /health`、`GET /ready`、`GET /status` |
| 工程知识 | `GET/POST /knowledge/search`、`GET /knowledge/objects/{id}`、`GET /knowledge/trace/{id}`、`POST /knowledge/context` |
| 导入/索引 | `POST /ingest/file`、`POST /ingest/dir`、`POST /index/rebuild` |
| 根目录 | `GET /roots`、`POST /roots/remove` |
| 文档 | `GET/POST /documents`、`GET/PATCH/DELETE /documents/{id}`、revision 和 trash 路由 |
| 虚拟项目 | `/virtual-projects` 的项目、资源、同步、状态和文件操作路由 |
| 问答/session | `POST /ask`、session CRUD、messages、summary、import/export |
| 维护 | `POST /maintenance/cleanup`、`GET /maintenance/events` |

```bash
curl -X POST http://127.0.0.1:8080/api/knowledge/context \
  -H 'Content-Type: application/json' \
  -d '{"target":"SingleWorkspaceLauncher","intent":"UNDERSTAND","tokenBudget":1200}'
```

请求不得包含 `workspaceId`、`workspace`、`workspace_id`、`X-Workspace-Id` 或 `X-Workspace`，否则返回 HTTP 400 与 `OBSOLETE_WORKSPACE_FIELD`。编辑与 session 细节见[文章编辑说明](article-editing.md)。

### 7.1 虚拟项目文件与 Agent Memory

Agent Memory 使用普通的虚拟项目文件，不使用额外的 Memory 数据库、分类器或生命周期。Agent 通过 HTTP 文件操作维护这些文件；文件仍保存在原始本地路径中，不会被复制到 service workspace。

典型流程是：先把项目目录（或单个文件）作为资源引用加入项目，再在该目录范围内写入 Memory 文件。例如：

```bash
curl -X POST http://127.0.0.1:8080/api/virtual-projects/{projectId}/resources \
  -H 'Content-Type: application/json' \
  -d '{"kind":"DIRECTORY","sourcePath":"D:/work/my-project"}'

curl -X POST http://127.0.0.1:8080/api/virtual-projects/{projectId}/files \
  -H 'Content-Type: application/json' \
  -d '{"sourcePath":"D:/work/my-project/.agent-memory/notes.md","content":"今天确认了同步边界。\n"}'
```

文件接口位于 `/api/virtual-projects/{projectId}/files`：

- `POST /files` 创建文件；目标已存在时失败。
- `POST /files/append` 追加 UTF-8 文本。
- `POST /files/replace` 替换完整 UTF-8 文本。
- `POST /files/edit` 使用 `oldText` 和 `newText` 做字面编辑；`oldText` 必须恰好出现一次，否则返回冲突且不写入。
- `DELETE /files` 删除项目范围内的普通文件。

每个目标都必须通过路径策略，并且必须是项目的文件引用，或位于项目目录引用的后代路径中。内容上限为 2 MiB；操作成功时返回 `outcome=SUCCEEDED` 和 `requiresSynchronization=true`。写入不会即时重建索引，也不会改变项目资源引用。

要让新增或修改的 Memory 文件进入项目派生索引，写操作成功后显式同步项目：

```bash
curl -X POST http://127.0.0.1:8080/api/virtual-projects/{projectId}/sync
curl http://127.0.0.1:8080/api/virtual-projects/{projectId}/status
```

也可以配置可选的 `virtual_project_sync_interval`，让固定延迟调度器执行相同的同步操作。同步会重新扫描目录引用，发现新增文件并协调已删除或已修改的文件；只有支持的 UTF-8 文本文件会成为可搜索内容。单个文件不可读或不支持时，项目仍会保留可用结果，同时在同步报告和状态中标记部分失败诊断。

### 7.2 虚拟项目管理、路径策略与项目范围搜索

虚拟项目只保存共享 workspace 中的项目元数据、资源引用和派生索引；文件仍保留在原始本地路径。创建或删除项目、资源引用和派生索引都不会复制、移动或删除源文件。

项目管理接口如下：

- `GET /api/virtual-projects`：列出项目。
- `POST /api/virtual-projects`：创建项目，JSON 体使用 `name` 和可选的 `description`。
- `GET/PATCH/DELETE /api/virtual-projects/{projectId}`：读取、更新或删除项目。
- `GET /api/virtual-projects/{projectId}/resources`：列出资源引用。
- `POST /api/virtual-projects/{projectId}/resources`：增加 `FILE` 或 `DIRECTORY` 引用，体例如 `{"kind":"DIRECTORY","sourcePath":"D:/work/my-project"}`。
- `DELETE /api/virtual-projects/{projectId}/resources/{referenceId}`：移除引用，不删除源文件。

路径策略在增加引用、扫描、同步、读取和写入前统一检查：`workspace_root` 下的路径默认可用；外部路径默认拒绝；禁止规则优先于允许规则；规则按规范化/真实路径和路径边界匹配，不能通过 `..` 或符号链接绕过。拒绝响应使用不包含本地绝对路径的诊断。当前版本没有可供用户配置的外部路径 allow 开关，因此外部引用不应视为受支持部署能力。策略是启动快照，修改受支持的配置后必须重启服务。

显式同步和状态查询：

```bash
curl -X POST http://127.0.0.1:8080/api/virtual-projects/{projectId}/sync
curl http://127.0.0.1:8080/api/virtual-projects/{projectId}/status
```

同步会重新展开目录引用，索引支持的 UTF-8 文本/代码文件，并协调新增、修改和删除。状态会返回索引新鲜度、最近同步结果和有界诊断；部分源失败时保留可用结果并标记不完整。可通过 `virtual_project_sync_interval`（`PT1M` 至 `P1D` 的 ISO-8601 fixed delay）和 `virtual_project_sync_concurrency`（1 至 32）启用有界定时同步；同一项目的重叠同步会跳过。

项目范围搜索在 HTTP 查询中增加可选的 `virtualProjectId`：

```bash
curl -G http://127.0.0.1:8080/api/knowledge/search \
  --data-urlencode 'query=同步边界' \
  --data-urlencode 'virtualProjectId={projectId}' \
  --data-urlencode 'limit=10'
```

省略该参数时保持原有 shared-only 搜索；提供有效项目 ID 时合并共享知识和该项目索引，并对项目结果应用确定性偏好。HTTP 结果保留 scope、项目 ID、来源位置、新鲜度和有界诊断。

## 秘书接入与个人资料收集

MCP 入口已退役。秘书使用 HTTP API 1.0；参见 [接入契约](handoffs/personal-secretary-knowledge-handoff.md)。个人资料模式提供上传、笔记、处理进度与受保护阅读，部署方式见 deploy/personal/。

## 9. 日常运维

### 配置维护

1. 用 [config-example.toml](../config-example.toml) 对照核对参数。把部署配置保存在发布目录之外，用绝对路径指定配置文件和生产环境的 `workspace_root`。移动 TOML 前，先确认相对路径解析后是否仍指向原工作区。
2. 将 API 密钥放入服务账号的进程环境或受访问权限保护的 `env` 文件。提交代码前检查本地 TOML、密钥文件和待提交差异。升级前单独备份实际使用的 TOML 和密钥文件，限制备份的访问权限。
3. 变更前记录实际的配置文件路径、工作区和端口。先核对 CLI 和环境覆盖项，再正常停止并重启服务。重启后依次检查 `/api/health`、`/api/ready` 和实际使用的导入、搜索或模型功能。

### 状态检查

- liveness：`GET /api/health`
- readiness：`GET /api/ready`
- 详细状态：`GET /api/status`

建议按以下顺序检查：先确认 health 可访问，再确认 ready 返回 200；ready 返回 503 时读取 status，查看总体 `state`、`components`、`queueDepth` 和各索引的 `freshness`/诊断。health 成功只表示进程仍在运行，不代表存储、索引或外部模型均可用。

虚拟项目同步可在管理页选中项目并执行，也可调用 `POST /api/virtual-projects/{projectId}/sync`，随后查询 `/status`。项目同步只更新该项目的派生索引；`POST /api/index/rebuild` 重建共享检索投影，二者用途不同。只在共享索引需要修复/重建时使用全局 rebuild。

重建索引：

```bash
curl -X POST http://127.0.0.1:8080/api/index/rebuild \
  -H 'Content-Type: application/json' -d '{}'
```

SQLite 是业务状态权威，Lucene 可重建。维护清理使用 `POST /api/maintenance/cleanup`；根目录移除默认用 detach，purge 必须明确确认。

索引重建会保留当前区块中与本次模型及维度相符的有效向量，并补齐其余向量。如果供应商更换了同名模型，或需要重新生成所有有资格的向量，请在重建请求中发送 `{"refreshEmbeddings":true}`。个人资料仍须明确启用向量功能。

## 10. 备份、恢复、升级与回滚

### 备份

1. 正常停止服务，确认没有 knowledge-base 服务进程打开 workspace。
2. 复制完整 `workspace_root`，包括 marker、`document/`、`state/`、WAL/SHM 和 `index/`。
3. 校验完整性与权限。

不要只复制 SQLite，也不要在运行中复制部分目录。

### 恢复

恢复完整备份到独占目录，检查 marker/权限，配置 `workspace_root`，启动后检查 health、ready、status、文档和搜索。

### 升级与回滚

升级前记录当前 jar/config/Java 版本，停止服务并完成整 workspace 备份；替换 jar 后验证状态端点和关键工作流。回滚时停止新版本，恢复匹配的完整 workspace 备份和旧 jar。当前没有 down-migration。

## 11. 故障排查

| 现象 | 处理 |
| --- | --- |
| Maven 报 `exactly one workspace root is required` | 确认启动命令选中了预期 TOML，且文件提供有效的 `workspace_root`。若直接调用 Maven Exec，用 `"-Dexec.args=--config config-dev.toml"` 指定文件。若已传启动参数，检查是否重复提供了 `--workspace-root`。 |
| `configuration file does not exist` | 检查 `--config`、`KB_CONFIG` 和进程启动目录。工作目录可能变化时，优先传绝对路径。 |
| 修改 TOML 后仍使用原工作区或端口 | 检查所选文件，再检查 CLI、进程环境和用户目录 `env` 中的 `KB_WORKSPACE_ROOT`、`KB_PORT`。确认服务已重启。 |
| `obsolete workspace field` | 删除旧 `workspace*`/`server_root*`，改用 `workspace_root` |
| TOML 解析失败 | 使用平面 `key = value`，检查 section、重复 key 和环境变量 |
| 端口失败 | 确认值为 1–65535，并检查端口占用 |
| health 正常、ready 503 | 查看 status，检查权限、SQLite 和 projection/index recovery |
| workspace 被拒绝 | 使用空目录或带有效 marker 的当前格式目录 |
| LLM 失败 | 检查 provider/URL/model/key；先用 `echo` 验证其他路径 |
| code search/symbol 不可用 | 检查服务进程的 `PATH`，或配置 ripgrep/Ctags 的绝对路径 |
| 搜索落后 | 查看 projection freshness，必要时显式 rebuild |

## 12. 相关文档

- [产品介绍与答疑手册](introduction-faq.zh.md)
- [单工作区服务说明](single-workspace-service.md)
- [文章编辑说明](article-editing.md)
- [配置示例](../config-example.toml)

### 文件问答的语义检索

```toml
embedding_model = "text-embedding-3-small"
embedding_url = "https://api.openai.com/v1/embeddings"
embedding_min_cosine = 0.70
personal_embedding_enabled = false
```

通过 `KB_EMBEDDING_API_KEY` 单独提供密钥。已有资料或更换向量模型后，可用 `POST /api/index/rebuild` 重建索引。此操作会向相应端点发送符合条件的片段，并可能产生费用。私人向量化默认关闭。开启后，个人资料及秘书搜索先按集合权限、有效版本和筛选条件限定范围，再合并全文和向量排名。

普通问答的语义权重为 60%，全文为 40%。识别码、路径或完整类名采用语义 25%、全文 75%。向量服务失败时可继续使用全文检索。请按真实语料校准相似度阈值。

`/api/ask` 返回的 `sources` 是候选片段。只有 `evidenceStatus=cited` 才表示已通过引句及编号核对。`insufficient` 表示依据不足，`clarification` 表示需要确认系统、范围或版本，`disabled` 表示未启用生成，`debug` 为提示词回显。私有资料请通过个人页面或秘书接口查询。

问答页可填写「文件范围」，例如 `docs/task`。调用 `POST /api/ask` 时可传 `{"question":"任务断线后怎么重送？","scope":"docs/task","topK":5}`。范围是工作区内已导入的目录，留空时搜索全部有资格的共享资料。

启用生成模型后，自然语言问题会先尝试改写为文档检索词。改写可补充简体中文、英文或日文的检索词。文档可直接用原文导入，无需填写语言标签。原问题和改写词分别检索，合并重复片段后再根据引用作答。改写失败时继续用原问题搜索。改写会增加一次模型调用，改写请求只含问题，生成答案时才附上已选片段。

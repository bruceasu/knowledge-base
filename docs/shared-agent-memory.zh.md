# 多個 Agent 共用長期記憶

知識庫負責保存、檢索、版本及來源。秘書或其他 Agent 負責辨認使用者的明確保存意圖，依照權限讀取資料，再根據原文回答。每個 Agent 應使用獨立憑證及穩定的 subject。只授權需要共用的集合。完整請求格式見[秘書 HTTP 契約](handoffs/personal-secretary-knowledge-handoff.md)。

## 先選擇資料可以送到哪裏

沒有設定模型時，服務仍可保存文件、建立全文索引及搜尋。以 [config-example.toml](../config-example.toml) 為起點。PowerShell 的自動載入位置為 `$HOME\.config\knowledge\config.toml`，Linux 和 macOS 為 `~/.config/knowledge/config.toml`。使用自動路徑時不要傳 `--config`，亦不要設定 `KB_CONFIG`。相對的 `workspace_root` 以 TOML 所在目錄為準。

| 功能 | 啟用方式 | 會傳送的內容 |
| --- | --- | --- |
| 普通文件摘要、AI 中繼資料及問答 | 選擇一個生成模型 | 匯入時的普通文件內容。問答時的問題、選取片段、標籤、摘要及相關會話上下文 |
| 普通文件語意檢索 | 設定 `embedding_model` 和 `KB_EMBEDDING_API_KEY` | 普通文件片段及文件問答的檢索詞 |
| 個人資料及秘書語意檢索 | 上述向量設定、完整的個人服務設定，以及 `personal_embedding_enabled = true` | 受管筆記、匯入資料提取的正文片段及個人或秘書搜尋詞。此路徑不呼叫聊天模型 |

### 生成模型

`llm_provider` 預設為 `disabled`。`echo` 用於本機診斷，會顯示提示詞，不能當作模型答案。只選一個供應商。一般情況將通用 `model` 留空，非空時它會覆蓋供應商的模型名。

| 選擇 | 憑證或執行檔 | 預設模型 |
| --- | --- | --- |
| `openai` | `OPENAI_API_KEY` | `gpt-4o-mini` |
| `deepseek` | `DEEPSEEK_API_KEY` | `deepseek-flash` |
| `codex-app-server`，別名 `codex` | `codex_executable` 指向已登入、可由服務帳戶執行的絕對路徑 | `codex_model` 留空會沿用 Codex 自己的選擇 |

OpenAI 和 DeepSeek 共用 [OpenAI Java SDK](https://github.com/openai/openai-java)，各自使用獨立的聊天網址和金鑰。例子採用 [DeepSeek 的 Chat Completions 介面](https://api-docs.deepseek.com/)。環境變數必須由啟動 JAR 的程序取得。

```toml
workspace_root = "./service-workspace"
llm_provider = "deepseek"
deepseek_model = "deepseek-flash"
deepseek_api_key = "${DEEPSEEK_API_KEY}"
```

```powershell
java -jar target/knowledge-base-1.0.0-SNAPSHOT.jar --config config.toml
```

如選用 [Codex App Server](https://developers.openai.com/codex/app-server/)，可改用以下設定。每次請求啟動一個 stdio 程序，以臨時目錄、臨時對話和唯讀沙箱執行。程式只讀取該輪完成的最終答覆，不批准工具請求。Codex 的帳戶、可用模型及本機設定由服務帳戶管理。建議使用獨立的服務帳戶，核對該帳戶啟用的擴充及資料處理規則。臨時對話仍會使用所選模型服務。

```toml
workspace_root = "./service-workspace"
llm_provider = "codex-app-server"
codex_executable = "C:/tools/codex.exe"
codex_model = ""
```

### 向量及舊設定遷移

已移除 Ollama。刪除 `ollama_url`、`KB_OLLAMA_URL`、`--ollama-url`，並清除舊 `llm` 別名、通用 `model` 或 `KB_MODEL` 覆蓋。替換舊向量端點和模型。只需要全文搜尋時請留空 `embedding_model`。啟用新向量服務前，先核對接收方和收費方式。

```toml
embedding_model = "text-embedding-3-small"
embedding_url = "https://api.openai.com/v1/embeddings"
embedding_min_cosine = 0.70
personal_embedding_enabled = false
```

為上述設定另外提供 `KB_EMBEDDING_API_KEY`。如使用 OpenAI 官方端點並希望共用 OpenAI 的金鑰，可在 TOML 明確設定 `embedding_api_key = "${OPENAI_API_KEY}"`。聊天模型與向量模型分開選擇，DeepSeek 金鑰或 Codex 登入狀態不會自動當成向量憑證。參見 [OpenAI 向量說明](https://developers.openai.com/api/docs/guides/embeddings/)。

啟用或更換向量模型後，使用現有管理介面的重建索引操作或 `POST /api/index/rebuild` 補算舊資料。這會重新傳送符合設定的片段，可能產生費用。關閉個人向量開關會停止該路徑的生成和使用，已存向量仍保留在本地資料庫。啟用前請先完成[個人服務和受信任代理部署](personal-knowledge.md)。

## 用一個決策驗收五項能力

1. **明確保存**。要求秘書記錄「一般專案使用 JDK 21」。秘書送出 `POST /api/secretary/notes`，以一個新 UUID 作為 `Idempotency-Key`。收到 202 代表已接收。用同一鍵查詢回執，等到 `state=succeeded` 才可聲稱已保存。`indexState` 表示全文索引的狀態，向量由背景工作補算。一般問答不會自動建筆記。
2. **跨措辭找回**。開啟個人語意搜尋後，在同一授權集合用「新項目預設用邊版 Java？」及「Which Java version do new projects use?」找回記錄。全文和語意結果按片段排名合併。一般問句語意佔 60%，全文佔 40%。錯誤碼、路徑或完整類名則分別佔 25% 和 75%。模型、語料和相似度門檻都會影響結果。
3. **核對身份**。原始資料為 `source`，一般筆記為 `note`，事實記錄為 `fact`，決策為 `decision`，AI 推論為 `inference`。Agent 寫入的事實及決策待人工確認。在個人資料頁開啟筆記，選「更正或确认这条笔记」，核對內容及類型後保存新版。不能透過請求自行宣告已確認。
4. **更新及失效**。將預設版本改為 JDK 25 時，引用當前筆記的 `documentId` 和 `revision` 建立更正。每次只取代同一集合的一條筆記。一般專案和例外專案應分開記錄。舊版可用原 ID 和修訂號追溯。新版到期或被刪除都不會令舊版重新生效。兩個人同時更正時，收到 409 的一方應重新讀取現行版本再核對。
5. **有依據才回答**。秘書應先看 `evidenceStatus`、每項的 `canCite`、`freshness` 及 `citationState`，再按修訂讀原文。若只找到推論、未確認筆記、已失效來源，或原文答不到問題，應說明不知道。就算有來源，亦要先看清適用的專案與時期。

普通文件問答使用 `/api/ask`。受管私人筆記和上傳正文只經個人及秘書檢索路徑取回。一般回答的 `cited` 表示每項附帶的引句可在指定片段中找到，引用編號對應 `sources[].citationId`，可按修訂及段落回查。`insufficient` 表示無符合要求的答案。`disabled` 只顯示檢索結果。`debug` 是提示詞回顯。引用檢查不會證明模型的推論必然正確。引用內容若矛盾，應核對適用範圍或請使用者裁決。

## 上線前仍要量度

用自有語料準備同義中文、廣東話、英文、識別碼、過時決策及無答案問題。記錄正確來源的前五名命中率、第一名識別碼命中率、錯引率、拒答率及延遲。離線測試用固定向量驗證權限、排名和失效機制，無法替代實際模型校準。

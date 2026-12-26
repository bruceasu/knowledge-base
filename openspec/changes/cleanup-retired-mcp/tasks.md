# 清理已退役的 MCP 請求處理

沿用 FD-001 和 [HTTP 單一入口規格](../../specs/engineering-knowledge-mcp-exposure/spec.md)。本次只使用 OpenSpec 記錄。

## TODO

- [x] 移除舊工具請求解碼、包裝、呼叫期限和訊息大小檢查，保留共用的 KnowledgeAgentFacade 及 HTTP 操作協調。
- [x] 移除舊協定專屬測試，將路徑與診斷清理的斷言保留在 AgentOutputSanitizerTest。
- [x] 修正共用例外和路徑策略中過時的 MCP 註解。

## Verification

- [x] 靜態追蹤確認 SingleWorkspaceHttpApp 直接建立 AgentToolValues 請求，並透過 ServiceOperationCoordinator 執行。舊解碼器及其輔助類別沒有其他生產呼叫者。
- [x] 對照 DefaultKnowledgeAgentFacade 使用的 AgentOutputSanitizer 和 AgentRequestException，保留路徑越界、敏感診斷與安全訊息的測試。
- [x] 2026-12-26 使用 JDK 21.0.8 和 Maven 3.9.9 離線執行 `mvn.cmd -o "-Dtest=AgentOutputSanitizerTest,DefaultKnowledgeAgentFacadeTest,SingleWorkspaceHttpIntegrationTest" test`。Java 17 編譯通過，三組測試分別通過 2、3、10 項，合計 15 項，無失敗、錯誤或跳過。未執行完整測試套件。

%% 移除的是四個公開 Java 類別。倉庫內未發現其他使用者，無法排除倉庫外直接引用。

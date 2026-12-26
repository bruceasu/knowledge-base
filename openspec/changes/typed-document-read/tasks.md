# 文件詳情使用具名應用方法

## TODO

- [x] 讓 GET 文件詳情直接呼叫 `getDocument(long)`，保留舊應用入口供既有呼叫者使用。
- [x] 沿用 HTTP 工作區欄位檢查、期限、ID 解析及應用鎖，增加無效 ID 的回歸測試。

## Verification

- [x] 靜態比對 GET 的 ID 來源、解析、鎖和錯誤回應。
- [x] 使用 JDK 21.0.8 與 Maven 3.9.9 執行 `mvn.cmd -o "-Dtest=SingleWorkspaceHttpIntegrationTest,KnowledgeBaseDocumentApplicationTest" test`。12 項測試通過，包含文件詳情與無效 ID 的 HTTP 400。

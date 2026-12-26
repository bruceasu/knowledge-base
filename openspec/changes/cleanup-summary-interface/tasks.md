# 移除多餘的摘要介面

## TODO

- [x] 讓 `KnowledgeBase` 直接使用唯一的 `LlmSummaryService`，移除 `SummaryService` 介面。
- [x] 保留具體類別的兩個摘要方法與持久化的 `summaryModel` 值。

## Verification

- [x] 對照倉庫內引用、摘要方法及持久化呼叫，確認變更限於型別宣告。
- [x] 使用 JDK 21.0.8 和 Maven 3.9.9 執行 `mvn.cmd -o "-Dtest=KnowledgeBaseTest,KnowledgeRepositorySummaryTest" test`。按 Java 17 設定編譯成功，8 項測試通過，無失敗、錯誤或跳過。

%% 倉庫外的 Java 呼叫者若直接引用已移除的公開介面，需要改用具體類別。

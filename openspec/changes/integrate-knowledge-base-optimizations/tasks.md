# 整合知識庫優化

## TODO

- [x] 將 11 個既有工作樹的變更複製到整合工作樹。
- [x] 索引重建重用同模型、同維度的有效區塊向量，支援顯式重新產生。
- [x] 建立可重跑的搜尋基準，涵蓋廣東話、跨語言、識別字與無證據拒答。
- [x] 分開目錄同步的根目錄協調及單檔準備，維持原有寫入與投影順序。
- [x] 一般問答先確認範圍內有合資格的共享文件，再呼叫模型改寫問題。

## Verification

- [x] 逐份套用補丁及對照整合差異。
- [x] 使用 JDK 21.0.8 和 Maven 3.9.9 按 Java 17 設定編譯並執行定向離線回歸測試，100 項通過，無失敗、錯誤或跳過。
- [x] 固定語料中，廣東話、跨語言及識別字查詢均在第一項找到預期來源。無答案案例回傳 `insufficient` 且沒有引用。單次查詢實測為 1 至 2 毫秒。
- [ ] 完整測試套件及整合版 JAR 啟動驗證。

本次命令為 `mvn.cmd -o "-Dtest=KnowledgeBaseEmbeddingTest,SearchQualityBaselineTest,IncrementalSyncTest,SingleWorkspaceHttpIntegrationTest,SingleWorkspaceWebUiContractTest,RipgrepCodeSearchAdapterTest,CtagsSymbolExtractorTest,SqliteKnowledgeProjectionIngestionTest,HybridKnowledgeRetrieverTest,SharedAgentMemoryTest,GroundedAnswerTest,AgentOutputSanitizerTest,DefaultKnowledgeAgentFacadeTest,DefaultContextBuilderAssemblyPolicyTest,DefaultContextBuilderFailureBoundaryTest,DefaultContextBuilderTargetResolutionTest,KnowledgeBaseTest,KnowledgeRepositorySummaryTest,KnowledgeBaseDocumentApplicationTest,HybridRetrievalTraceabilityTest,HybridRetrievalDegradationTest,SingleWorkspaceKnowledgeServiceTest,VirtualProjectApplicationTest" test`。

%% 固定向量基準檢查檢索管線，實際模型的召回率與耗時需要另以經授權的語料和模型量測。

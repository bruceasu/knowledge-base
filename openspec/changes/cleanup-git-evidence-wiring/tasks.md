# 清理未接入檢索的 Git 證據接線

## TODO

- [x] 移除單工作區啟動時未被呼叫的 Git 證據適配器實例。
- [x] 保留虛擬專案的 Git 儲存庫定位、獨立的證據適配器和現有檢索行為。

## Verification

- [x] 靜態確認服務仍建立 GitRepositoryLocator，檢索仍採用 GitEvidenceSource.disabled()。
- [x] 使用 JDK 21.0.8 與 Maven 3.9.9 執行 `mvn.cmd -o "-Dtest=SingleWorkspaceKnowledgeServiceTest,VirtualProjectApplicationTest,HybridRetrievalDegradationTest" test`。5 項測試通過，涵蓋服務組裝、虛擬專案及檢索降級。

%% 啟用即時 Git 證據前，需另行定義查詢所用的提交範圍與時間預算。

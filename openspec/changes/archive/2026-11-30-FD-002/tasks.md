# FD-002 有界結構化檢索

## TODO

- [x] 讓完整且大小寫相符的物件 ID 在同一個 SQLite 讀取快照中進入結構化候選集。
- [x] 沿用類型、生命週期、工作區篩選及候選上限，保留截斷診斷。
- [x] 在混合檢索規格補上邊界情境，並新增 201 個物件的回歸案例。
- [x] 執行邊界案例和既有頁面內命中案例。

## Verification

- 覆蓋入口為 `HybridKnowledgeRetrieverTest.findsExactIdBeyondTheStructuralPageAndRespectsTypeAndLifecycle`。案例同時檢查公開檢索結果與來源候選數，並更新 canonical 輸入以令目標變成 stale。
- 2026-11-30 離線 Maven 聚焦測試通過，執行 2 個案例，失敗、錯誤、略過各 0 個。[完整命令與環境](../../../../docs/features/archive/FD-002/FD-002_ID.md#verification)

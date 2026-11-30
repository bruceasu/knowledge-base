# FD-002: 精确知识对象 ID 的有界结构化检索

**Status:** Complete
**Revision:** 3
**Priority:** Medium
**Review policy:** Self
**Evidence policy:** Markdown

## Problem

結構化檢索只比對按 ID 排序的前 200 個物件。使用者即使輸入完整 ID，仍可能沒有該來源的命中。

## Solution

SQLite 在同一個查詢中讀取原有頁面及符合完整 ID 的物件。主鍵比對沿用儲存時的大小寫。檢索來源先處理完整 ID，再對候選套用既有篩選及上限。

## Scope

本次調整涵蓋共享工作區的結構化物件檢索、混合檢索規格及回歸測試。

## Work items

- [x] 1.1 實作與回歸案例見 [OpenSpec 工作清單](../../../../openspec/changes/archive/2026-11-30-FD-002/tasks.md)。

## Acceptance

按 ID 排第 201 的物件可貢獻精確命中。類型不符時，所有 200 個一般候選名額仍然可用。過期物件只有在查詢包含 stale 時才可見，保留其原有 freshness。

## Verification

- 靜態核對 SQLite 主鍵查詢、類型及生命週期篩選、候選上限與截斷診斷。
- 2026-11-30 使用 JDK 21.0.8 與 Maven 3.9.9 離線執行以下命令，主程式及測試均以 Java 17 為目標編譯成功。兩個 JUnit 案例均通過，失敗、錯誤及略過各 0 個。

```powershell
mvn -o '-Dtest=HybridKnowledgeRetrieverTest#findsExactIdBeyondTheStructuralPageAndRespectsTypeAndLifecycle+readsACommittedCanonicalObjectThroughThePublicRetrieveSeam' '-DforkCount=0' test
```

## TODO

本項搜尋修正的驗收已完成。

## Sources

- Issue: none

**Completed:** 2026-11-30

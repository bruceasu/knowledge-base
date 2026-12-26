# 簡化知識投影攝取的驗證結果

## TODO

- [x] 移除四個驗證後未被讀取的欄位，保留來源的接受或拒絕結果。
- [x] 保留工作區範圍、請求上限、單一來源上限及診斷檢查。

## Verification

- [x] 檢查中間型別的建構及呼叫，確認預算檢查仍在回傳驗證結果前執行。
- [ ] 離線執行 `mvn -o "-Dtest=SqliteKnowledgeProjectionIngestionTest" test`。

# 簡化混合檢索排序

## TODO

- [x] 直接以檢索結果及其排序說明中的欄位排序，移除重複保存三個排序值的內部 `Ranked` 型別。
- [x] 保留專案優先、時效、匹配類別、來源完整度、來源內排名及穩定排序鍵的比較次序。

## Verification

- [x] 靜態對照舊排序鍵與結果欄位，確認結果仍在排序後依上限截取。
- [ ] 離線執行 `mvn -o "-Dtest=HybridKnowledgeRetrieverTest,HybridRetrievalTraceabilityTest,HybridRetrievalDegradationTest" test`。

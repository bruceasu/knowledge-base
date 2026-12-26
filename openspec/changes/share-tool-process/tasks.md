# 共用 ripgrep 和 Ctags 的程序包裝

## TODO

- [x] 共用程序啟動、標準輸出、等待和終止流程，更新現有測試替身。
- [x] 保留各適配器的啟動參數、毫秒等待下限和清理寬限期。

## Verification

- [x] 對照兩套啟動與停止流程，檢查原有呼叫點及測試替身。
- [ ] 離線執行 `mvn -o "-Dtest=RipgrepCodeSearchAdapterTest,CtagsSymbolExtractorTest" test`。

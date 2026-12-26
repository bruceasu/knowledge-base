# 簡化 Context Builder 內部結構

## TODO

- [x] 將候選解析和排序的中間資料移入各自產生它們的類別，移除未使用的建構子。
- [x] 保留候選排序、證據、token 預算和診斷的現有規則。

## Verification

- [x] 靜態對照中間資料欄位、建構檢查和組裝呼叫順序。
- [x] 使用 JDK 21.0.8 與 Maven 3.9.9 執行 `mvn.cmd -o "-Dtest=DefaultContextBuilderAssemblyPolicyTest,DefaultContextBuilderFailureBoundaryTest,DefaultContextBuilderTargetResolutionTest" test`。12 項測試通過，涵蓋組裝、失敗邊界及目標解析。

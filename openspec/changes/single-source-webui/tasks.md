# WebUI 單一資源來源

## TODO

- [x] 保留 Maven 預設資源目錄中的八個原始檔，移除根目錄的副本。
- [x] 以執行時 classpath 資源取代雙目錄比對，更新規格與文件連結。

## Verification

- [x] 移除前以 SHA-256 逐檔比對八個資源，內容一致。
- [x] 使用 JDK 21.0.8 與 Maven 3.9.9 執行 `mvn.cmd -o "-Dtest=SingleWorkspaceWebUiContractTest,SingleWorkspaceHttpIntegrationTest" package`。13 項測試通過。以空白臨時工作區啟動打包後的 JAR。三個頁面及五個靜態資源均回傳 HTTP 200，內容與原始檔逐一相同。

# FD-007 实现与验证

工作分支为 `feature/FD-007`，基础提交为 `65c4d55`。Worker 会话为 `fd007-local-20261130-54ca`，关联事件为 `FD-007-000002-design-ready`。

## 改动

- 管理页只提交修改过的手工字段，显示生效值及来源。仅包含元数据的 PATCH 在同一事务内修改对应字段并登记投影批次，提交后更新搜索索引。空字符串或空列表清除手工覆盖，未提交字段保留。原有含正文请求继续经过已有编辑与冲突处理。
- 根目录读取 `lifecycle` 并显式传递 `confirmed`，两次确认均通过才提交清理。失败时重新获取目录生命周期，用于显示失败原因和重试按钮。
- 文档列表使用每页 50 项的现有 HTTP 接口，支持路径筛选和前后页。新筛选取消旧选择，列表和详情各自丢弃过时的响应，无匹配时清空并禁用编辑。
- 读取会话缓存、服务结果及点击会话时，统一处理浏览器保存的十进制字符串 ID。已有本地临时会话的 UUID 继续可用。

## 验证

2026-11-30 于 Windows 本机使用 JDK 21.0.8、Maven 3.9.9 离线执行。4 个 HTTP 集成案例及 2 个 WebUI 契约案例通过，失败、错误、略过均为零。

```powershell
mvn -o '-Dtest=SingleWorkspaceHttpIntegrationTest#metadataPatchPreservesRevisionAndReprojectsOnlySuppliedFields+rootPurgeNeedsExplicitConfirmationAfterDetach+documentRoutesPreserveEditingConflictHistoryAndBoundedListing+sessionRoutesPreserveCreateListMessageSummaryExportAndImport,SingleWorkspaceWebUiContractTest' '-DforkCount=0' test
```

HTTP 案例验证新增、清空标签后实际问答结果随之改变，正文、文档 ID、哈希、修订和未提交元数据保持稳定；无效字段类型被拒绝。服务拒绝缺失确认及显式 false 的清理请求。原有正文冲突、会话导入导出和 WebUI 打包资源一致性案例同时通过。

无头 Edge 连接本地服务和 echo 模型，使用 51 份临时文档和 2 个会话，实际操作结果如下。

| 操作 | 观察结果 |
| --- | --- |
| 前后翻页、修改第 51 份文件并按路径筛选 | 修改保留，问答可用新标签定位该文件。无匹配时表单禁用。人为延后一个旧列表响应后，页面仍保留新筛选的结果。 |
| 在第一或第二个清理确认框取消，再解除关联 | 取消时目录保持 active。解除关联后显示 detached，文件保留且问答不再返回该来源。 |
| 两次确认后清理 | 返回 purged，目标文件从原路径移走，另一个目录中的样本仍在。 |
| 切换到另一个已有会话，再重新载入和发问 | 清单仍有两项，选中项保持，实际 `/api/ask` 响应返回所选会话 ID。 |

`git diff --check` 通过。用共同基线逐一对 FD-006、FD-007 两个工作树中重叠的 11 个文件执行只读三方文本合并预检，统一行尾后均无冲突。未合并分支，未运行全仓测试、最终打包或合并后版本的运行时验证。

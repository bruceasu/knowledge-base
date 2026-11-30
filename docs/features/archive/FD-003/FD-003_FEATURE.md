# FD-003: 验证首次文档导入与正文检索

**Status:** Complete
**Revision:** 3
**Priority:** Medium
**Review policy:** Self
**Evidence policy:** Markdown

## Problem

新用户按 README 从空工作区开始时没有示例文件。导入文档后，旧示例查询的是工程知识对象，用户无法据此确认导入结果。

## Solution

就绪后创建 Markdown 文件，用文档问答的来源列表核对正文检索结果。示例使用本地 echo 模式，可离线完成问答。

## Scope

中英文快速开始、部署手册、操作文档规格及 HTTP 集成测试。

## Work items

- [x] 1.1 完成文档及回归案例，见 [OpenSpec 工作清单](../../../../openspec/changes/archive/2026-11-30-FD-003/tasks.md)。

## Acceptance

在新工作区导入 `docs/first-import.md` 后，以正文词 `kbquartzfox` 查询。第一条来源须指向该文件，且摘要包含该词。

## Verification

2026-11-30，JDK 21.0.8、Maven 3.9.9 离线编译并执行以下测试，1 个案例通过，0 个失败、错误或略过。测试使用生产服务和本机 HTTP，在临时工作区验证目录导入及文档来源。Shell 示例通过等价的 HTTP 请求验证。

```powershell
mvn -o '-Dtest=SingleWorkspaceHttpIntegrationTest#firstDirectoryImportReturnsTheSampleFileAsAnAskSource' '-DforkCount=0' test
```

## TODO

本项验收已完成。

## Sources

- Issue: none

**Completed:** 2026-11-30

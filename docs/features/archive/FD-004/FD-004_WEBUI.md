# FD-004: 完整比对 WebUI 源文件与打包资源

**Status:** Complete
**Revision:** 3
**Priority:** Medium
**Review policy:** Self
**Evidence policy:** Markdown

## Problem

原契约测试只比对五个固定文件，个人页的 HTML、JavaScript 和 CSS 有任何一份漏同步都不会触发该检查。

## Solution

递归收集两个目录中的常规文件，按大小写敏感的相对路径排序并比较，再通过 `Files.mismatch` 检查文件内容。同时检查三个页面及其必要资源仍然存在。

## Scope

WebUI 资源契约测试及相应的 OpenSpec 场景。

## Work items

- [x] 1.1 [工作清单](../../../../openspec/changes/archive/2026-11-30-FD-004/tasks.md)记录实现与验证结果。

## Acceptance

单侧缺少文件、存在多余文件或相同路径内容不同会使测试失败；两侧同时新增的资源自动参与比对。两侧同时删除必要页面资源也会使测试失败。

## Verification

2026-11-30，JDK 21.0.8、Maven 3.9.9 离线执行聚焦测试。两个目录中的 8 对文件全部匹配。JUnit 执行 1 个案例，失败、错误、略过均为 0。

```powershell
mvn -o '-Dtest=SingleWorkspaceWebUiContractTest#sourceAndBundledAssetsAreIdentical' '-DforkCount=0' test
```

## TODO

本项验收已完成。

## Sources

- Issue: none

**Completed:** 2026-11-30

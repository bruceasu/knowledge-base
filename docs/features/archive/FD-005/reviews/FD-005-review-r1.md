# FD-005 独立审查 r1

**结论为 `verification-passed`。** 审查覆盖 FD-005 修订 3 的全部验收条件，未发现阻断交付的问题。

- 来源事件为 `FD-005-000003-review-requested`，由 Reviewer 会话 `codex-review-FD005-000003-fd005-review` 认领。
- 实现提交为 `0ce135651596d5f0d0e57a3bc3ce957acf99c694`，对照父提交 `48f5442ccf2ffd72da6a31db3b298f27be188285`。依据包括 FD 的 Verification、OpenSpec 清单、个人知识服务稳定规格和秘书 API 1.0 第 5 节。

## 验收核对

| 验收项 | 实现和证据 |
| --- | --- |
| 授权与文档存活性 | `PersonalReadService.search` 逐项验证显式集合的访问权和存在性，失败时返回 404。省略集合时，只有通配凭证向 SQL 传入空值。没有任何授权的凭证传入空数组，`json_each` 产生零候选。`PersonalCatalog.searchCandidates` 要求文档映射未删除、文章有效且存在当前修订，并沿用读取路径对已停用根目录的排除规则。 |
| 过滤及排名 | SQL 用 `IN` 或 `EXISTS` 对同类值取并集，各类条件同时生效。`PersonalReadService` 用 `Instant` 判断含起点、不含终点的区间；只有满足所有条件的文档 ID 进入 `LuceneSearchIndex.search`。其 `TermInSetQuery` 作为 `FILTER` 加入查询后才调用 `IndexSearcher.search`。大库基准验证了 9,990 份匹配资料中仅最后一份可见时仍能返回该文档。 |
| 修订与 freshness | `PersonalReadService.metadata` 为搜索与读取组装相同字段。`KnowledgeRepository.findArticleById` 已读取有效元数据，复用 `article.metadata()` 保留了相同的标题和标签。过期计数只涵盖满足全部过滤条件且投影非 `INDEXED` 的文档；有过期文档时返回部分索引诊断，非空候选全部过期且零命中时返回 503。索引就绪的外部引用仍返回 `unknown`。 |
| 工作范围及兼容性 | 差异只涉及服务层、两个测试类和 FD 工作文档。搜索仍在现有 KB 锁内执行，读取完整元数据延后到返回结果阶段，API 和数据库结构保持兼容。 |

## 运行证据与边界

`target/surefire-reports/TEST-me.asu.kb.service.PersonalSearchTest.xml` 记录了 3 个通过案例，涵盖不可见及已删除文档、根目录停用、组合过滤、纳秒边界、读搜字段一致性、部分索引和 503。`TEST-me.asu.kb.service.PersonalSearchMeasurement.xml` 记录了 1 个通过案例、两种规模各 50 次 SELECT，以及 1,000 和 10,000 份文档各自的 P95 为 16.69 ms 和 63.30 ms。两份报告均为零失败、零错误、零跳过。

原版 P95 和 SELECT 次数取自 Worker 的 FD 记录。新版基准报告来自带临时计数器的运行；Worker 记录了移除计数器后针对最终代码运行的 3 个回归案例。Surefire 未记录 Git SHA。保留的基准可以复测耗时，SQL 计数依赖该次临时插桩。

审查使用 `aiw fd show FD-005`、`aiw fd claim`、`git rev-parse HEAD HEAD^`、`git diff 48f5442 0ce1356`、`git status --short`、`rg` 和 `Get-Content` 核对事件、提交、调用路径及已有测试结果。Reviewer 未重跑 Maven、测试或构建。%% 单线程应用层测量未覆盖 HTTP 和并发访问；匹配范围扩大时，可见 ID 收集和 Lucene 过滤仍有成本。

# webui-editorial-redesign Specification

## Purpose
定义单工作区服务内建 WebUI 的页面、操作和静态资源要求。

## Requirements
### Requirement: 使用页提供聚焦的编辑式界面

系统 SHALL 为知识库使用页提供一致的视觉层级，区分检索、问答、结果阅读和会话管理，并保留会话创建、导入与导出能力。使用页和管理页 SHALL 使用服务拥有的唯一工作区，且不提供工作区选择器或传递工作区 ID。

#### Scenario: 用户在桌面端完成检索

- **WHEN** 用户打开使用页并在当前工作区提交检索
- **THEN** 页面以清晰的当前工作区上下文、输入区域和结果区域呈现该流程，且既有检索请求与结果行为不变

#### Scenario: 用户管理会话

- **WHEN** 用户新建、选择、导入或导出会话
- **THEN** 会话控件保持可用，并在视觉上与主内容区明确区分

### Requirement: 管理页以操作分区呈现工作区和内容维护

系统 SHALL 为管理页提供与使用页一致的视觉体系，并将运行状态、内容维护（服务器路径导入、上传文件、同步目录）、索引重建和根目录管理呈现为清晰、独立的操作分区。页面 SHALL 复用既有 HTTP API，且不得改变其后端行为。

#### Scenario: 导入后向文件提问

- **WHEN** 单文件导入或目录同步成功
- **THEN** 管理页提供进入「文件问答」的链接，使用页优先打开该模式，并将「工程知识检索」作为独立选项
- **AND** 用户提交正文关键词后可以查看回答所引用的文件路径和片段

#### Scenario: 刷新管理页后打开文件问答

- **WHEN** 用户在管理页维护已导入的文档，或刷新管理页后返回
- **THEN** 仍可通过常驻的「打开文件问答」入口进入文件问答模式

#### Scenario: 用户在管理页维护内容

- **WHEN** 用户上传文件或同步目录
- **THEN** 页面显示可识别的操作区、选择状态和操作反馈，且原有上传与同步请求行为不变

#### Scenario: 用户查看服务状态

- **WHEN** 用户在管理页刷新服务状态
- **THEN** 页面显示服务状态、组件和可用诊断

#### Scenario: 用户管理根目录与索引

- **WHEN** 用户查看当前工作区的根目录、解除关联某个根目录或请求索引重建
- **THEN** 页面通过既有 HTTP API 完成相应操作并显示反馈

#### Scenario: 用户请求清理根目录

- **WHEN** 用户选择清理根目录而非默认解除关联
- **THEN** 页面要求用户明确确认，并仅在确认后传递既有 HTTP API 所需的清理确认字段

### Requirement: 页面在键盘与窄屏环境保持可操作

系统 SHALL 为可交互控件提供可见焦点状态，并在窄屏下将多栏界面重排为不依赖水平滚动或悬停操作的可读布局。

#### Scenario: 键盘用户定位操作控件

- **WHEN** 用户使用键盘 Tab 在页面的按钮、链接和表单控件之间移动
- **THEN** 当前焦点具有清晰可见的指示，且控件保留其可访问名称

#### Scenario: 用户在窄屏设备打开页面

- **WHEN** 视口宽度不足以容纳桌面多栏布局
- **THEN** 页面将主要区块按阅读顺序重排，输入和操作控件保持可触达

### Requirement: 重设计不增加外部运行时依赖

系统 SHALL 以项目本地静态资源和系统字体完成界面呈现，且不要求远程字体、CDN、前端框架或新的后端 API。

系统 SHALL 在 `/webui` 下提供打包后的资源。访问 `/` 时，普通模式 SHALL 跳转到 `/webui/index.html`，个人资料模式 SHALL 跳转到 `/webui/personal.html`。

#### Scenario: 离线运行打包后的 WebUI

- **WHEN** 用户在无外网连接的环境中启动带有 WebUI 的程序
- **THEN** 使用页、管理页和个人资料页仍可加载其样式与既有交互功能

#### Scenario: 检查 WebUI 打包资源

- **WHEN** 运行 WebUI 资源契约测试
- **THEN** Maven 从唯一源码目录 `src/main/resources/webui/` 打包文件，运行时可从 classpath 加载使用页、管理页、个人页及其样式与脚本

### Requirement: 引用可在同一服务中打开

检索和问答引用 SHALL 提供稳定的知识对象或文档标识及定位信息。页面 SHALL 使用这些信息在同一服务中打开引用，无需选择工作区。

### Requirement: WebUI exposes consistent operation state and recovery

使用页和管理页的异步操作 SHALL 明确呈现 idle、loading、success、partial/unavailable 或 error 状态。加载中的操作 SHALL 防止同一操作被重复提交；失败状态 SHALL 保留安全的错误信息并提供重试或明确的下一步；刷新或切换上下文后不得继续显示已失效的操作结果。

#### Scenario: User submits a search

- **WHEN** 用户提交检索、请求仍在执行
- **THEN** 输入操作显示进行中状态并避免重复提交；请求完成后显示结果、空结果或可重试错误

#### Scenario: Management operation is partially available

- **WHEN** 状态或同步返回部分结果、降级状态或不可用诊断
- **THEN** 管理页保留可用数据，明确显示状态和诊断，并提供刷新或重试路径

### Requirement: WebUI makes evidence and freshness readable

检索、问答和知识对象结果 SHALL 在不改变后端响应的前提下清晰展示来源、相对路径、行号（如有）、scope/virtual project、freshness、evidence 和截断/不完整提示。缺失字段 SHALL 显示为明确的不可用状态，而不是伪造成功或新鲜度。

#### Scenario: User reads a search hit

- **WHEN** 检索结果包含来源和证据
- **THEN** 用户能够从结果卡片直接识别标题、摘要、来源位置、freshness 和证据状态

#### Scenario: Search response is incomplete

- **WHEN** 响应标记为 incomplete、truncated 或包含诊断
- **THEN** 页面在结果区域显示不完整提示，并保留已有结果，不将其渲染为完整答案

### Requirement: WebUI exposes safe virtual-project operations

管理页 SHALL 提供虚拟项目列表/选择、资源引用查看、显式同步和同步状态查看入口，并复用现有 `/api/virtual-projects` 路由。第一版 UI SHALL 不默认暴露删除源文件的操作；任何可能改变源文件或移除项目数据的危险操作 SHALL 显示范围和二次确认。

#### Scenario: User synchronizes a virtual project

- **WHEN** 用户选择项目并请求同步
- **THEN** 页面显示同步进行中状态，完成后刷新项目状态、freshness 和诊断

#### Scenario: User views an external resource boundary

- **WHEN** 项目资源位于路径策略不允许的范围
- **THEN** 页面显示受控的拒绝诊断，不展示不必要的本地绝对路径，并保留修正配置/路径的操作提示

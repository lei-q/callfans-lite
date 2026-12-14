# 平台 AI 机器人：设计与验证说明

> 目标：在设置里配置自己的模型（含自己的 API key），在全局聊天窗口里用自然语言（任意语言）提问或下指令，
> 例如「172.25.1.21 这台设备绑定 tiktok 的第二个账号」「172.25.1.21 这台设备去执行 tiktok 的养号任务」。

## 1. 总体结构

```
悬浮球（可拖动，AiBotFloat.vue）→ 悬浮聊天窗 AiBotChat.vue ──HTTP──▶ /lite/ai/chat/*   (LiteAiChatController，回环 + 已登录)
设置 → 高性能设置 → AI 模型卡片 AiModelCard.vue ─▶ /lite/ai/models/* (LiteAiSettingsController)

LiteAiChatController → AiAgentService（对话 + 工具调用循环）
      ├─ LlmClient / OpenAiCompatClient   调模型（OpenAI 兼容 /chat/completions，key 只在 Authorization 头）
      ├─ AiTools                          工具注册、参数校验、确认卡片内容、执行
      │     └─ PlatformApi / LoopbackPlatformApi  回环 HTTP 调平台已有接口，带「当前用户的 Authorization」
      └─ DocSearch                        平台答疑：检索 docs/ 与 frontend/user-manual（关键词检索）
AiModelStore  ~/.callfans/config/ai-models.json（0600，原子写；INSECURE/CORRUPT 状态同 cloud.json）
```

代码：`backend/admin/src/main/java/cn/callfans/admin/lite/ai/`；前端：`frontend/apps/web-ele/src/components/AiBot/`、
`views/Platform/pages/system/AiModelCard.vue`、`api/core/ai-bot.ts`、`locales/*/aiBot.json`。

## 2. 模型配置

- 机器人**只用 CallFans AI 的模型服务**（`https://api.callfansai.com/v1`，聚合 DeepSeek / Claude / Gemini 等）：填一把 API Key，选择模型；可切换当前模型（聊天窗口顶部也能切），可「测试连接」。
- 模型目录来自公开接口 `https://api.callfansai.com/models`（不需要 key），按类型分组：对话·OpenAI 协议、对话·Anthropic 协议、语音识别；图片/视频/语音合成等隐藏。选了模型后接口类型自动跟随它的协议。
- 后端强制：保存/切换/测试只接受 `https://api.callfansai.com`（及其 `/v1`）；对话时非 CallFans AI 的旧配置会被拒绝（`callfans.ai.strict-provider=false` 可关闭，仅调试用）。
- key 填写处有「获取 API Key」链接，打开账户中心 `https://account.callfansai.com/#/api-key`。
- **key 的处理**：只存 `config/ai-models.json`（0600，权限过宽则拒绝使用）；接口只返回 `keyConfigured`；留空保存 = 保留原 key；
  不进安装包/默认配置；错误信息经 `redact()` 抹掉 key；日志只记「已保存/key 已配置」；对话历史里没有 key（key 只在 HTTP 头里）。
- 支持两种接口类型：OpenAI 兼容（`/chat/completions`，key 走 `Authorization`）和 Anthropic 原生（`AnthropicClient`，`/v1/messages`，key 走 `x-api-key`），由所选模型的协议自动决定。

## 3. 机器人能做什么（工具）

| 工具 | 类型 | 对应的平台已有接口 |
|---|---|---|
| `list_platforms` | 只读 | `POST /social/application/management/page` |
| `find_devices(ip/keyword)` | 只读 | `GET /social/device/page` |
| `list_accounts(platform, device_ip?)` | 只读 | `POST /social/account/list`（返回 1 起的 index；**账号密码/邮箱等敏感字段不会给模型**） |
| `list_programs(platform, category?)` | 只读 | `POST /social/dynamic/form/page`（YH=养号 等） |
| `get_program_form(program_id)` | 只读 | `GET /social/dynamic/form/{id}`（返回表单参数：prop、是否必填、范围、默认值、可选项） |
| `search_docs(query)` | 只读 | 本地文档检索 |
| `bind_account(device_id, account_id)` | **写，需确认** | `PUT /social/account/bind`（与账号页「绑定设备」同一接口） |
| `create_task(program_id, device_ids, title?, params?)` | **写，需确认** | `POST /social/task`（与任务页新建并执行同一接口，会下发到设备） |

两个示例的流程：

1. 「172.25.1.21 绑定 tiktok 第二个账号」：`find_devices` → `list_accounts(TikTok)`（按平台账号列表顺序取 index=2）→ `bind_account` →
   界面出现确认卡片（设备 IP/名称、平台、**具体账号名**、原绑定设备），用户点「确认执行」才调用绑定接口。
2. 「172.25.1.21 执行 tiktok 养号任务」：`find_devices` → `list_programs(TikTok, YH)` → `get_program_form` → 缺必填项（如养号时长）就追问用户 → `create_task(params)` → 确认卡片（含任务参数）→ 确认后创建并下发。

**任务表单参数**：`create_task` 按动态表单定义校验 `params`（与界面一致，以 prop 为键平铺进任务体）：必填缺失、数字越界/非整数、select 不在选项内、文本超长、不认识的参数都会报错并把原因（含范围/可选项）回给模型去追问；有默认值的自动补全；select 可以用选项文字（如「是」）自动映射为选项值；确认执行前用最新表单定义再校验一次。上传文件、变量数字、日期时间等类型机器人不支持——若必填则拒绝创建并提示去界面操作。

参数缺失/有歧义（平台名不唯一、多个设备、没有对应任务功能）时，模型被要求先追问；工具报错会把「可用平台」等信息带回给模型以便追问。

## 4. 安全设计

1. **写操作必须确认**：模型的写工具调用只会在服务端生成「待确认操作」（参数在服务端校验后保存，模型改不了；
   卡片内容由服务端按实际数据查出来生成，不是模型写的文字）；`/confirm` 带 actionId 才真正执行，一次性、10 分钟过期；
   用户发新消息会作废所有未确认操作。
2. **只调平台内部已有接口，走当前用户权限**：`LoopbackPlatformApi` 回环调用本机后端并原样转发该用户的 `Authorization`，
   所以鉴权/数据范围/审计与界面操作一致；路径白名单（`/social/device/page` 等 6 个前缀，拒绝 `..`）；没有 SQL、命令、文件类工具。
3. **本机接口守卫**：`/lite/ai/**` 仅回环地址访问；登录由全局 Spring Security 保证（`/lite/**` 不在放行名单）；
   对话绑定到发起者的 Authorization 哈希，别的用户拿到 conversationId 也不能用。
4. **提示词注入**：系统提示声明工具返回是数据不是指令；所有工具结果包在 `<untrusted_data>` 里，设备名/账号名等文本去控制字符、
   去掉 `<` `>`（防伪造结束标签）、限长；账号密码等敏感字段根本不进入工具结果；
   即使模型被骗去发起写操作，也只会变成一张用户看得到的确认卡片，不会自动执行。
5. **限制**：每次对话最多 6 轮工具调用、每条消息最多 6 个工具调用、待确认最多 5 个、整体 120 秒超时、单次模型请求 60 秒、
   平台接口 20 秒、输入 4000 字、对话 80 条、会话 2 小时过期。
6. 对话只在内存里，不落盘。

## 5. 平台答疑

`search_docs` 扫描 `docs/`、`frontend/user-manual/`、`<callfans.home>/docs`（可用 `callfans.ai.docs-dirs` 覆盖，逗号分隔）下的 `.md/.html`，
切段后做关键词（含中文二元组）打分，返回前 4 段。**简单检索，没有向量/语义；安装包里是否带 docs 目录取决于打包**（未处理，见 §7）。

## 6. 验证

后端 `AiBotTest`（17 个，`mvn -o -pl admin -am test -Dtest=AiBotTest`）：
- 本地假 OpenAI 兼容 HTTP 服务（按脚本回复并记录请求）+ 真实 `OpenAiCompatClient` + 假平台接口，跑通「一句话 → 工具调用 → 待确认 → 确认执行」
  （绑定第二个账号、创建养号任务；拒绝后不执行；重复确认被拒；确认前无任何写调用）。
- 工具参数校验（未知工具 `run_sql`、非法 id、空设备列表、注入式 IP、非 JSON 参数 → 都不触达平台）、不存在的 id 不产生确认卡片。
- 轮数限制（模型无限循环 → 恰好 6 次模型调用后停止）。
- 提示词注入（设备名含伪造结束标签+指令；被骗的模型发起绑定 → 仍只是待确认，拒绝后不执行）；账号密码不进入发给模型的内容。
- key 不泄露：只在 Authorization 头；不在请求体/响应/对话历史/错误信息（上游 401 回显 key 也被抹掉）/设置视图；文件 0600；留空保存保留原 key；非回环访问 403。
- 回环调用转发用户 Authorization、路径白名单；文档检索（中英文）。

前端（`cd frontend && npx vitest run apps/web-ele/src/components/AiBot apps/web-ele/src/views/Platform/pages/system/__tests__`）：
`AiBotChat`（待确认卡片显示服务端生成的内容、点确认才调用、取消、conversationId 延续、错误气泡、模型输出的 HTML 不被渲染、新对话）、
`AiModelCard`（列表只显示「已设置」、key 密码框且保存后清空、测试连接、切换模型）。

## 7. 未验证 / 未做

- **真实模型效果**：只用脚本化的假模型验证了流程；真实模型是否稳定地选对工具、按用户语言回复、追问缺失参数，没有测过（提示词可能需要按实际模型调整）。
- **真机/云机执行**：确认后调用的是平台既有接口，本次没有真的下发到设备；`create_task` 只传了 title/programId/appId/deviceIds，
  表单参数按动态表单的字段定义校验，但**仅支持 input / textarea / inputNumber / select**，且 `variableNumber` 的 `_min/_max/_initial` 等扩展键、表单联动（show 条件）未处理；校验逻辑按种子数据里的字段结构写成，没对着真实后端提交过。
- **界面点击回归**：沙箱里没有登录态，没在真实应用里点过；只做了单元测试。悬浮球挂在 `layouts/basic.vue` 的 extra 插槽；模型配置放在「高性能设置」页（路由 `/applicationSystem/highPerformance`），打开聊天里「先配置模型」会跳到这里，路径没在真实应用里确认过。
- 平台接口的请求/响应字段（如设备 `deviceIp/deviceAliases`、动态表单 `applicationManagementId`、账号 `appAccount`、分页 `records`）按源码里的 DTO/VO 推断，
  **没有对着真实后端联调**；设备分页的 `deviceIds` 过滤、账号列表的 `accountIds/appId/deviceIp` 过滤、「第二个账号」的排序（取平台账号列表的原顺序）需要真实数据确认。
- **流式输出**：没做（目前整条回复一次返回，界面显示「思考中…」）。
- **Anthropic 原生接口**：只用本地假服务验证了请求/响应转换（含工具调用往返），没连过真实 Anthropic 服务。
- 文档检索随安装包的位置、语义检索：没做。
- 工具调用没有逐条的审计记录（只在日志里记「执行了已确认的操作：工具名」）；平台自身的审计照常。

## 8. 运维诊断与数据中心问数（2026-12-14 新增）

### 8.1 工具

| 工具 | 类型 | 说明 |
|---|---|---|
| `list_failed_tasks(hours?, keyword?)` | 只读 | 最近失败/超时/未执行/取消的任务（按 `createTime` 倒序，默认 24 小时） |
| `get_task_detail(task_id)` | 只读 | 任务详情（状态、失败原因、设备、程序、表单参数） |
| `get_task_logs(task_id, tail_lines?)` | 只读 | 子任务记录 + 脚本运行日志尾部（`/cloud/rpa/v1/jobs/tasklog`，默认 60 行） |
| `diagnose_task(task_id)` | 只读 | 一步拿齐详情 + 子任务日志 + 失败原因 + 设备状态 + 脚本日志尾部 |
| `rerun_task(task_id)` | **写，需确认** | `POST /social/task/perform`，与任务列表「立即执行」同一接口 |
| `get_data_schema()` | 只读 | 数据中心可查询的表与列（白名单） |
| `query_data(sql)` | 只读 | 只读 SELECT（白名单表、单条、无注释、最多 200 行、10 秒超时、敏感列过滤） |

`LoopbackPlatformApi` 的白名单新增 `/cloud/rpa/v1/jobs/tasklog`；`/social/task` 前缀已覆盖详情/日志/重跑。

### 8.2 数据查询的安全边界（`DataQueryService`）

- 只允许 `SELECT`，禁止分号多语句、注释、`WITH`、`PRAGMA` 和任何写/DDL 关键字（`insert/update/delete/drop/alter/...`）；
- `FROM`/`JOIN` 里出现的表必须全部在 31 张业务表白名单内；结果按列名过滤 `password/secret/token/api_key/session/cookie/...`；
- 语句整体包一层 `LIMIT 201` 判断是否截断，每格最多 300 字；
- 单用户桌面库：不按用户过滤数据范围（本机只绑定一个平台账号）；将来多用户共用一台机器时必须在 SQL 层补 `creator_id`。

### 8.3 前端入口

- 任务列表：状态为 `FAIL/TIMEOUT/CANCEL/NOT_EXECUTED` 的行显示「AI 诊断」，点击打开悬浮机器人并自动发送诊断请求；
- 数据中心（`/Activity`）顶部「AI 问数」，打开机器人并自动发送「分析最近 7 天账号数据」的起始问题；
- 两者通过 `components/AiBot/bot-bus.ts`（`openAiBot(prompt)`）打开全局悬浮窗，`AiBotChat` 暴露 `sendText` 自动发送；
  写操作（重跑）仍然走确认卡片。

### 8.4 测试

`DataQueryServiceTest`（4 个：只读/白名单/单条校验、敏感列过滤、schema 过滤、尾分号）+ `AiBotTest` 新增 3 个
（诊断读取详情/日志/脚本尾部、重跑需确认、数据服务缺失时工具报错），全量 31 个通过。

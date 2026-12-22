---
name: code-bug
title: 代码 Bug 判定标准
module: 通用
description: 判断异常是否属于代码层面的 bug（需具备堆栈/500/SQL/接口不存在/前端崩溃等证据）时使用
keywords: [代码bug, 代码问题, 堆栈, 空指针, nullpointerexception, sql, 500, 接口不存在, 字段错配, 前端崩溃]
operations: [read_app_logs, diagnose_local_system, search_operations]
---

## 判定条件（必须同时具备代码层面证据）
1. 后端异常堆栈指向平台内部类/方法（如 NullPointerException、SQL 异常、序列化异常、ArrayIndexOutOfBounds）。
2. 接口返回 HTTP 500/500050 且日志中有未处理异常，或接口不存在/参数与接口定义明显不匹配。
3. 前端页面白屏、渲染崩溃、明显的前端脚本错误。

以下情况不要判代码 bug：缺少配置/运行环境、权限/套餐、网络/代理、设备/adb、账号状态、任务参数错误、外部服务不可用、平台按规则拒绝操作。

## 处理步骤
1. 先查看异常上下文里的 logs（已自动附带后端/任务/前端日志）和 backend 堆栈，确认是否有内部异常证据；不够时用 read_app_logs 补充。
2. 确认是代码 bug 时：填写 codeBugEvidence（现象、堆栈摘要、请求 ID、页面/接口、复现步骤），在 nextSteps 中包含 REPORT_BUG，并给出临时规避办法（换设备/换账号/降低频率/暂停相关功能）。
3. 不是代码 bug 时：转用对应模块技能（runtime-env、adb-connection、proxy-network、account-management、task-plan、cloud-phone-box、permission-purchase、update-performance）继续处理或给出指引。

## 处理不了时的建议
- 建议用户复制完整报告（含请求 ID、异常栈和复现步骤）反馈给开发人员，同时给出可先执行的临时规避方案。
- 不要编造未验证的结论；信息不足时说明还需要用户补充什么以及当前可以先检查的步骤。

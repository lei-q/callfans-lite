---
name: task-plan
title: 任务与计划
module: 任务与计划
description: 任务失败、任务超时、未执行、缺少必填参数、脚本报错、计划未执行等场景使用
keywords: [任务, 计划, 失败, 超时, 未执行, 缺少参数, 必填, 脚本报错, 不能创建任务, 重跑]
operations: [list_tasks, list_plans, list_failed_tasks, get_task_detail, get_task_logs, diagnose_task, rerun_task, get_program_form, create_task, quick_task]
---

## 适用报错
任务失败、任务超时、未执行、设备离线、缺少必填参数、脚本报错、无法创建任务、计划未执行。

## 处理步骤
1. 用 list_failed_tasks / list_tasks 找异常任务，用 diagnose_task 一次拿齐任务详情、子任务记录、失败原因、设备状态和脚本日志（需要更多日志再用 get_task_logs）。
2. 参数错误：用 get_program_form 查看该任务功能的表单字段、必填项、数值范围和数据来源；参数超范围时按允许范围修正后重试。
3. 设备离线/未绑定账号：先按 adb-connection 与 account-management 技能恢复设备和账号，再 rerun_task。
4. 脚本环境问题（缺少 Python/Appium/Node）：先按 runtime-env 技能修复环境再重跑。
5. 等待/超时：检查设备是否被其他任务占用，降低并发或减少批量数量，稳定后用 rerun_task。
6. 计划未执行：用 list_plans 查看状态，确认计划已发布/启用、绑定账号与设备、时间范围与执行时间，修改后保存并发布。
7. 不要对相同失败无限重试；先按日志定位根因，保留任务 id、时间和日志。

## 处理不了时的建议
- 先单台设备小参数试跑定位问题；降低并发、避开高峰；补全参数/范围后重跑。
- 持续失败时换设备/换网络/换账号后重跑，或暂停计划，待环境/账号恢复后再发布。

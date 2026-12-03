# GroupSelect 分组选择组件 · 操作说明

## 一、组件概述

`GroupSelect` 是对 Element Plus `el-select` 的二次封装，专为「分组」类选择场景设计。核心能力：

- 在**下拉选项**和**选中态**中同时展示分组的元信息（如设备数 / 账号数 / 代理数）；
- 两种展示布局：**单行**（图标 + 数字）、**双行**（名称 + 元信息行）；
- 支持按名称**模糊筛选**、**一键清空**、元信息**零值置灰**。

## 二、引入

```ts
import GroupSelect from '#/components/GroupSelect/index.vue';
```

## 三、属性（Props）

| 属性 | 类型 | 必填 | 默认值 | 说明 |
|------|------|:---:|--------|------|
| `modelValue` | `string \| number` | 否 | — | `v-model` 绑定的选中值，对应 `valueField` 字段 |
| `options` | `GroupItem[]` | 是 | — | 选项数据源 |
| `displayMode` | `'singleRow' \| 'doubleRow'` | 否 | `'singleRow'` | 展示模式 |
| `placeholder` | `string` | 否 | `请选择`（`ui.placeholder.select`） | 空态占位文案 |
| `labelField` | `string` | 否 | `'label'` | 展示标签对应的字段名 |
| `valueField` | `string` | 否 | `'value'` | 选中值对应的字段名 |
| `children` | `GroupMetaItem[]` | 否 | `[]` | 元信息展示配置（未传时仅展示名称） |

## 四、事件（Events）

| 事件 | 参数 | 说明 |
|------|------|------|
| `update:modelValue` | `value` | `v-model` 值更新 |
| `change` | `value` | 选中值发生变化时触发（含清空） |

## 五、数据结构

```ts
// 选项对象
interface GroupItem {
  value: string | number; // 默认值字段（可用 valueField 覆盖）
  label: string;          // 默认标签字段（可用 labelField 覆盖）
  [key: string]: any;     // 其余字段通过 children 的 key 动态取值
}

// 元信息展示项
interface GroupMetaItem {
  key: string;           // 选项对象上的字段名，如 'device'
  label: string;         // 展示文案，如 '设备'
  icon?: Component;      // 图标组件（仅 singleRow 模式使用）
}
```

> 组件**无内置默认元信息配置**；`children` 需由调用方显式传入，未传时仅展示名称。

## 六、展示模式

**`singleRow`（单行 Grid）**
一行内：名称 + 每个元信息的「图标 + 数字」，每列固定 64px 右对齐数字。

**`doubleRow`（双行）**
第一行名称，第二行元信息，用竖线 `|` 分隔，如 `设备 15 | 账号 120 | 代理 5`。选中态也复用同样的双行布局，收起时即可区分选中的是哪一项。

> `icon` 字段只在 `singleRow` 模式下生效，`doubleRow` 模式忽略图标。

## 七、使用示例

```vue
<script lang="ts" setup>
import { ref } from 'vue';
import { Box, Connection, User } from '@element-plus/icons-vue';
import GroupSelect from '#/components/GroupSelect/index.vue';

const sel1 = ref('');
const sel2 = ref('');
const sel3 = ref('');

// 默认字段 value / label
const groupList = [
  { value: 1, label: '北美出海营销A组', device: 15, account: 120, proxy: 5 },
  { value: 2, label: '欧洲区小规模测试', device: 3, account: 8, proxy: 2 },
  { value: 3, label: '本地爬虫挂机组', device: 50, account: 0, proxy: 15 },
];

// 自定义字段名
const customGroupList = [
  { gid: 'g1', title: '自定义分组A', members: 88, fans: 1200, region: 'US' },
  { gid: 'g2', title: '自定义分组B', members: 0, fans: 300, region: 'EU' },
];
</script>

<template>
  <!-- 方案一：单行，展示元信息（需显式传入 children） -->
  <GroupSelect
    v-model="sel1"
    displayMode="singleRow"
    :options="groupList"
    :children="[
      { key: 'device', label: '设备', icon: Box },
      { key: 'account', label: '账号', icon: User },
      { key: 'proxy', label: '代理', icon: Connection },
    ]"
  />

  <!-- 方案二：双行 -->
  <GroupSelect
    v-model="sel2"
    displayMode="doubleRow"
    :options="groupList"
    :children="[
      { key: 'device', label: '设备', icon: Box },
      { key: 'account', label: '账号', icon: User },
      { key: 'proxy', label: '代理', icon: Connection },
    ]"
  />

  <!-- 方案三：自定义 labelField / valueField / children -->
  <GroupSelect
    v-model="sel3"
    displayMode="doubleRow"
    :options="customGroupList"
    label-field="title"
    value-field="gid"
    :children="[
      { key: 'members', label: '成员', icon: User },
      { key: 'fans', label: '粉丝', icon: Box },
      { key: 'region', label: '地区', icon: Connection },
    ]"
  />
</template>
```

## 八、交互说明

- **筛选**：聚焦后直接输入关键字，按 `labelField` 字段（默认 `label`）做大小写不敏感的模糊匹配；清空关键字即恢复完整列表。
- **清空**：选中后 hover 出现清除图标，点击清空选中值。
- **零值置灰**：元信息字段值为 `0` 时，对应文案/图标自动置灰（占位色），便于快速识别空分组。
- **选中态**：`doubleRow` 模式下，收起状态仍以双行布局展示选中的名称 + 元信息。

## 九、注意事项

1. `options` 中每项的 `valueField` 字段值需唯一，否则选中态反查会命中第一项。
2. `children` 的 `key` 必须是 `options` 项上真实存在的字段，缺失时该列展示为空。
3. 元信息数值建议传 `number`，否则 `=== 0` 的置灰判断不生效。
4. 组件根元素宽度固定为 `420px`，如需调整请在组件内部 `style="width: 420px"` 处修改。
5. `displayMode` 缺省时默认为 `singleRow`。

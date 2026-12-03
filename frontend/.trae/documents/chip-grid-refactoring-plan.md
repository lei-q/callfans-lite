# ProjectionMatrix deviceAll 芯片网格重构方案

## Context

当前 `deviceAll` 组件通过 `GET /social/device/page` 获取扁平设备列表，以 10 列网格展示。需迁移到 `POST /social/workstation/matrix/page` 获取芯片(chip)列表数据，每个芯片作为一行，内含多个设备槽位(slot)，每行最多 10 个设备，按设计稿样式展示。

**关键约束**：投屏矩阵 deviceAll 的搜索条件（`deviceIp/deviceIdx/deviceStatuses/suiteId/server`）直接作为 POST body 传给 `/workstation/matrix/page` 接口，不转换为 MatrixView 的 `FilterState`，两套查询条件独立。

用户决定：替换列表模式（保留分组模式）、暂不实现撤销/重做、暂不写测试。

## 复用与依赖边界

从 `WorkStation/MatrixView/data` 复用**纯数据映射工具**（不涉及筛选条件）：
- `mapMatrixChips(records)` — API records → `Chip[]`（含扁平化 `DeviceSlot[]`）
- `MATRIX_PAGE_SIZE` (=20)
- `RUNTIME_STATUS` / `isDeviceAvailable` / `hasDevicePermission` / `getDeviceRuntime`
- 类型：`Chip`, `DeviceSlot`

**不复用**：`FilterState`、`defaultFilterState`、`buildMatrixPageParams`、`parseMatrixPageResponse`、`displayMode` — 这些属于 MatrixView 的筛选体系。

## 关键文件

| 文件 | 操作 |
|------|------|
| `store/modules/ProjectionMatrix.ts` | 新增 chip 相关 state + action |
| `components/deviceAll/matrix-slot-adapter.ts` | **新建**，DeviceSlot → 旧格式适配器 |
| `components/ChipDeviceList/index.vue` | **新建**，替代 DeviceList 的芯片网格组件 |
| `components/deviceAll/index.vue` | 切换到 ChipDeviceList，改数据获取路径 |
| `components/BtnOptions/index.vue` | silent 刷新分支迁移 |
| `index.vue` (主入口) | `updateDetailStatus` 非分组分支迁移 |

## 实施步骤

### 1. 新建 `matrix-slot-adapter.ts`

路径：`apps/web-ele/src/views/Device/ProjectionMatrix/components/deviceAll/matrix-slot-adapter.ts`

- `deviceKey(d: DeviceSlot): string` — 返回 `${d.chipId}-${d.slotNumber}`
- `isDeviceSelectable(d: DeviceSlot): boolean` — `hasDevicePermission(d) && isDeviceAvailable(d)`
- `slotToLegacyRow(slot: DeviceSlot): Record<string, any>` — 将 DeviceSlot 转为 `checkDeviceID/checkDeviceList` 期望的行格式（`deviceId/deviceIp/deviceStatus/isLock/deviceNum/deviceIdx/check`），保证 BtnOptions、ScrcpyList 等下游消费者无需改动

依赖：`getDeviceRuntime, hasDevicePermission, isDeviceAvailable, RUNTIME_STATUS` from `#/views/WorkStation/MatrixView/data`

### 2. Store 改造

文件：`apps/web-ele/src/store/modules/ProjectionMatrix.ts`

**新增 state**（与现有 `deviceListAll/paginationAll` 并存）：
- `matrixChips: Chip[]`
- `matrixChipPagination: { pageNum: 1, pageSize: 20, total: 0 }`

**新增 action `getMatrixChipList(params?)`**：
1. 从 `this.searchForm` 直接构建 POST body（与现有 `getDeviceList` 同模式：展开 searchForm + current/size）
2. `deviceStatuses` 若为数组则 `.toString()`（与现有逻辑一致）
3. 若 `matrixFilterActive && matrixIncomingDevices.length`，注入 `deviceIds`（`join(',')`）
4. 调 `getWorkstationMatrixPageApi(body)` — POST
5. 用 `mapMatrixChips(res.data.records)` 转换 → 写入 `matrixChips`
6. `matrixChipPagination.total = res.data.total ?? 0`

```ts
async getMatrixChipList(params: Record<string, any> = {}) {
  const silent = !!(params.silent);
  if (!silent) this.spinning = true;
  const pagination = JSON.parse(JSON.stringify(this.matrixChipPagination));
  const searchForm = JSON.parse(JSON.stringify(this.searchForm || {}));
  try {
    if (searchForm.deviceStatuses) {
      searchForm.deviceStatuses = searchForm.deviceStatuses.toString();
    }
    const body = {
      ...searchForm,
      ...params,
      current: pagination.pageNum,
      size: pagination.pageSize,
    };
    delete body.type;
    delete body.silent;
    if (this.matrixFilterActive && this.matrixIncomingDevices.length) {
      body.deviceIds = this.matrixIncomingDevices
        .map((d) => d.deviceId)
        .join(',');
    }
    const res: any = await getWorkstationMatrixPageApi(body);
    const records = res?.data?.records || [];
    this.matrixChips = mapMatrixChips(records);
    pagination.total = res?.data?.total ?? 0;
    this.matrixChipPagination = pagination;
  } catch {
    this.matrixChips = [];
    this.matrixChipPagination.total = 0;
  } finally {
    if (!silent) this.spinning = false;
  }
}
```

**`resetSession` 追加**：`this.matrixChips = []; this.matrixChipPagination = { pageNum: 1, pageSize: 20, total: 0 };`

**保留 `getDeviceList` 不动** — GroupingDevice 仍需调用。

### 3. 新建 `ChipDeviceList/index.vue`

路径：`apps/web-ele/src/views/Device/ProjectionMatrix/components/ChipDeviceList/index.vue`

**模板**：每个 chip 一行（`.chip-row` flex），左侧 `.chip-label`（~52px），右侧 `.slot-grid`（`grid repeat(10, 24px)`）。总宽 ~290px，适配 326px 面板。底部 el-pagination + tips 图例。复用 i18n key `projectionMatrix.deviceList.*`。

**选择逻辑**（复刻 DeviceList 的 mousedown→drag→mouseup 五件套，索引改为跨 chip 扁平化）：
- `getOrderedSelectable()` = `chips.flatMap(c => c.slots.filter(isDeviceSelectable))` — 跨芯片有序设备列表
- `onSlotMouseDown` → 记录 `startIndex/lastValidIndex`
- `onSlotMouseOver` → 更新 `lastValidIndex`，`selectingKeys` = 范围内设备 key 列表
- `onSlotMouseUp` → 单选调 `handleDeviceClick(slot)`；多选调 `commitMultiSelection()`
- `commitMultiSelection()` — 保留其它页已选，推入范围内设备（`slotToLegacyRow` 转换后写入 `checkDeviceID/checkDeviceList`）
- `slotClass(slot)` — `active/off-line/locked` 三态，与原 DeviceList 视觉一致

**样式**：蓝底白字选中、灰字浅底离线、暗色模式适配（参考原 DeviceList 的 `html.dark` 规则）。

### 4. `deviceAll/index.vue` 改造

- import `ChipDeviceList` 替换 `DeviceList`
- 模板 `<DeviceList v-else />` → `<ChipDeviceList v-else />`
- `doSearch()` / `reloadDeviceList()` / `handleSelectMatrixDevices()` 非 toggleMode 分支：`setPagination('all',...) + getDeviceList({type:'all'})` → `matrixChipPagination.pageNum=1 + getMatrixChipList()`
- `selectMatrixDevicesFromList()`：数据源从 `projectionStore.deviceListAll` 改为 `projectionStore.matrixChips.flatMap(c => c.slots)`，用 `slotToLegacyRow` 转换
- `toggleMode` 语义不变：`false`=芯片网格(新)，`true`=GroupingDevice(不动)

### 5. `BtnOptions/index.vue` 改造

两处 `if (!toggleMode.value)` 分支（L329, L497）：
```ts
// 旧：await projectionStore.getDeviceList({ type: 'all', silent: true });
// 新：await projectionStore.getMatrixChipList({ silent: true });
```

### 6. `index.vue` (主入口) 改造

`updateDetailStatus` 函数 L164：
```ts
// 旧：projectionStore.getDeviceList({ type: 'all', silent: true });
// 新：projectionStore.getMatrixChipList({ silent: true });
```

## 数据流

```
searchForm (deviceIp/deviceIdx/deviceStatuses/suiteId/server)
  ↓ 直接展开为 POST body（不经过 FilterState 转换）
{ ...searchForm, current, size } → POST /workstation/matrix/page
  ↓ mapMatrixChips(res.data.records)
Chip[] (slots: DeviceSlot[])
  ↓ ChipDeviceList 渲染 + slotToLegacyRow
checkDeviceID / checkDeviceList (deviceId/deviceIp/deviceStatus/isLock/...)
  ↓ BtnOptions / ScrcpyList / index.vue 消费（无需改动）
```

**与 MatrixView 筛选体系完全独立**：不依赖 `FilterState`、`defaultFilterState`、`buildMatrixPageParams`、`displayMode`。

## 向后兼容

- `checkDeviceID/checkDeviceList` 字段不变，下游消费者无需改动
- `deviceListAll/paginationAll/getDeviceList` 保留（GroupingDevice 仍用）
- `treeDeviceList` 不动
- `matrixIncomingDevices/matrixFilterActive/pendingMatrixDevices` 流程保留
- `slotToLegacyRow` 提供 `deviceId/deviceIp/deviceStatus/isLock/deviceNum/check`，与原 DeviceList 行格式对齐

## 验证

1. `pnpm dev` 启动后进入投屏矩阵页面
2. 左侧面板渲染芯片行（Aibox-XX），每行最多 10 个设备格
3. 单击设备格 → 蓝色高亮/取消
4. 跨芯片行拖拽多选 → 范围内设备批量选中
5. 分页切换 → 加载下一页芯片
6. 搜索/重置 → 刷新芯片列表（使用 deviceAll 自己的搜索条件，不与 MatrixView 混淆）
7. 矩阵带入选中 → 设备高亮
8. BtnOptions 开关机/重启 → 设备状态回写
9. ScrcpyList 投屏 → 正常显示
10. GroupingDevice 模式切换 → 不受影响

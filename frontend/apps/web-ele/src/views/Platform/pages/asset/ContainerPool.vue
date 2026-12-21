<script lang="ts" setup>
/**
 * 容器池（platform 容器池页面的 Lite 版）：统计卡 + 筛选 + 设备表格 + 批量操作。
 * 数据来自 /platform/asset/container/page 等接口（本机实现）。
 * 未还原：折叠视图（按服务器/分组折叠）、一键新机、调度禁用/启用（依赖外部服务，Lite 本机没有）。
 */
import { computed, onMounted, reactive, ref } from 'vue';
import { useRouter } from 'vue-router';

import { ElMessage, ElMessageBox } from 'element-plus';

import {
  getAssetAiboxDeviceModelsApi,
  getAssetCloudDeviceModelsApi,
  getAssetFutureDeviceModelsApi,
} from '#/api/core/asset';
import {
  addAssetDeviceRemarkApi,
  cancelAssetDedicatedLineApi,
  getAssetContainerNumApi,
  getAssetContainerPageApi,
  getAssetEnumsApi,
  getAssetGroupApi,
  getAssetOperatorApi,
  getAssetServerListApi,
  lockAssetDeviceApi,
  resetAssetContainerApi,
} from '#/api/core/platform-asset';
import { deviceIpDisplay } from '#/utils/device-ip-display';

import DedicatedLineDialog from './container-pool/DedicatedLineDialog.vue';
import DeviceGroupDialog from './container-pool/DeviceGroupDialog.vue';

defineOptions({ name: 'PlatformContainerPool' });

type Opt = { label: string; value: string };
const router = useRouter();

// ───── 统计 ─────
const statDefs = [
  { key: 'deviceTotalNum', label: '设备总量' },
  { key: 'deviceUsedNum', label: '已使用设备' },
  { key: 'deviceWaitingNum', label: '待使用设备' },
  { key: 'deviceRiskNum', label: '风控设备' },
];
const stats = ref<Record<string, number>>({});
async function loadStats() {
  try {
    const r: any = await getAssetContainerNumApi();
    const d = r?.data ?? {};
    stats.value = Object.fromEntries(
      statDefs.map((s) => [s.key, Number(d[s.key] ?? 0) || 0]),
    );
  } catch {
    /* 拦截器已提示 */
  }
}

// ───── 筛选项 ─────
const emptyQuery = () => ({
  appAccount: '',
  brand: '',
  chip: '',
  containerFilter: '',
  containerSearch: '',
  deviceArea: '',
  deviceMode: '',
  mobileDeviceIp: '',
  netOperator: '',
  networkIp: '',
  phoneNumber: '',
  relationStatus: '',
  remark: '',
  server: [] as string[],
  sortType: '',
  suiteIds: [] as string[],
  systemVersion: '',
  timeRange: [] as string[],
});
const query = reactive(emptyQuery());
const showMore = ref(false);
const chipOptions = ['ARM_3588', 'ARM_3399', 'C_ARM_392000', 'AIBOX_L02'];
const sortOptions = ref<Opt[]>([
  { label: '按风险排序', value: '1' },
  { label: '按录入时间排序', value: '2' },
]);
const statusOptions = ref<Opt[]>([
  { label: '使用中', value: 'INUSE' },
  { label: '未使用', value: 'UNUSED' },
  { label: '待刷新', value: 'TOBEREFESHED' },
]);
const serverOptions = ref<Opt[]>([]);
const brandOptions = ref<Opt[]>([]);
const operatorOptions = ref<Opt[]>([]);
const groups = ref<any[]>([]);

function enumOptions(enums: any, key: string): Opt[] {
  const list = enums?.[key]?.children;
  if (!Array.isArray(list)) return [];
  return list
    .map((m: any) => ({
      label: String(m?.content ?? ''),
      value: String(m?.name ?? ''),
    }))
    .filter((o: Opt) => o.label && o.value);
}
async function loadOptions() {
  try {
    const r: any = await getAssetEnumsApi();
    const enums = r?.data ?? {};
    const s = enumOptions(enums, 'ACCOUNT_ORDER');
    if (s.length > 0) sortOptions.value = s;
    const st = enumOptions(enums, 'NEW_DEVICE_STATUS');
    if (st.length > 0) statusOptions.value = st;
  } catch {
    /* 用默认项 */
  }
  void loadGroups();
  void searchServer('');
  void loadBrands();
  void loadOperators();
}
async function loadBrands() {
  try {
    const results = await Promise.allSettled([
      getAssetAiboxDeviceModelsApi(),
      getAssetFutureDeviceModelsApi(),
      getAssetCloudDeviceModelsApi(),
    ]);
    const brands = new Set<string>();
    for (const r of results) {
      if (r.status !== 'fulfilled') continue;
      const list = (r.value as any)?.data?.mobileDeviceModels;
      if (!Array.isArray(list)) continue;
      for (const item of list) {
        const brand = String(item?.brand ?? '').trim();
        if (brand) brands.add(brand);
      }
    }
    brandOptions.value = [...brands].map((brand) => ({
      label: brand,
      value: brand,
    }));
  } catch {
    brandOptions.value = [];
  }
}
async function loadOperators() {
  try {
    const r: any = await getAssetOperatorApi();
    const list = Array.isArray(r?.data) ? r.data : [];
    operatorOptions.value = list
      .filter((item: any) => item?.id)
      .map((item: any) => ({
        label:
          item.allName ??
          item.operatorZhName ??
          item.operatorEnName ??
          item.id ??
          '',
        value:
          item.operatorEnName ??
          item.operatorZhName ??
          item.id ??
          '',
      }))
      .filter((o: Opt) => o.value);
  } catch {
    operatorOptions.value = [];
  }
}
async function loadGroups() {
  try {
    const r: any = await getAssetGroupApi();
    groups.value = (Array.isArray(r?.data) ? r.data : []).filter(
      (g: any) => g?.id,
    );
  } catch {
    groups.value = [];
  }
}
async function searchServer(q: string) {
  try {
    const r: any = await getAssetServerListApi(q);
    serverOptions.value = (Array.isArray(r?.data) ? r.data : [])
      .map((a: any) => {
        const ip = String(a.armIp ?? '').trim();
        const name = String(a.armName ?? '').trim();
        return { label: name ? `${ip} (${name})` : ip, value: ip };
      })
      .filter((o: Opt) => o.value);
  } catch {
    serverOptions.value = [];
  }
}

// ───── 列表 ─────
const rows = ref<any[]>([]);
const loading = ref(false);
const pager = reactive({ current: 1, size: 10, total: 0 });
const tableRef = ref();
const selected = ref<any[]>([]);

function buildParams() {
  const q = query;
  const p: Record<string, any> = {
    current: pager.current,
    screening: q.containerFilter,
    search: q.containerSearch,
    size: pager.size,
  };
  const put = (k: string, v: any) => {
    if (Array.isArray(v) ? v.length > 0 : v) p[k] = v;
  };
  put('relationStatus', q.relationStatus);
  put('sortType', q.sortType);
  put('server', q.server);
  put('chip', q.chip);
  put('mobileDeviceIp', q.mobileDeviceIp);
  put('systemVersion', q.systemVersion);
  put('brand', q.brand);
  put('deviceMode', q.deviceMode);
  put('netOperator', q.netOperator);
  put('phoneNumber', q.phoneNumber);
  put('deviceArea', q.deviceArea);
  put('suiteIds', q.suiteIds);
  put('remark', q.remark);
  put('appAccount', q.appAccount);
  put('networkIp', q.networkIp);
  if (q.timeRange?.length === 2) {
    p.startTime = q.timeRange[0];
    p.endTime = q.timeRange[1];
  }
  return p;
}
async function load() {
  loading.value = true;
  try {
    const r = await getAssetContainerPageApi(buildParams());
    rows.value = r.records;
    pager.total = r.total;
  } finally {
    loading.value = false;
  }
}
function doSearch() {
  pager.current = 1;
  void load();
}
function reset() {
  Object.assign(query, emptyQuery());
  doSearch();
}
function refreshAll() {
  void load();
  void loadStats();
}
function clearSelection() {
  tableRef.value?.clearSelection();
  selected.value = [];
}
const selectedIds = computed(() => [
  ...new Set(selected.value.map((r) => String(r.deviceId)).filter(Boolean)),
]);

// ───── 备注就地编辑 ─────
const editingId = ref('');
const editingValue = ref('');
const savingRemark = ref(false);
function startEdit(row: any) {
  if (!row.deviceId)
    return ElMessage.warning('设备缺少 deviceId，无法编辑备注');
  editingId.value = String(row.deviceId);
  editingValue.value = row.remark ?? '';
}
async function confirmEdit() {
  if (!editingId.value || savingRemark.value) return;
  savingRemark.value = true;
  const id = editingId.value;
  try {
    await addAssetDeviceRemarkApi({
      deviceId: id,
      remark: editingValue.value.trim(),
    });
    ElMessage.success('备注更新成功');
    editingId.value = '';
    void load();
  } finally {
    savingRemark.value = false;
  }
}

// ───── 批量操作 ─────
const busy = ref(false);
async function lock(flag: boolean) {
  const ids = selectedIds.value;
  if (ids.length === 0) return ElMessage.warning('请先选择要操作的设备');
  const text = flag ? '锁定' : '解锁';
  try {
    await ElMessageBox.confirm(
      `确定要${text}选中的 ${ids.length} 台设备吗？`,
      `批量${text}确认`,
      { type: 'warning' },
    );
  } catch {
    return;
  }
  busy.value = true;
  try {
    await lockAssetDeviceApi({ deviceIds: ids, isLock: flag });
    ElMessage.success(`成功${text} ${ids.length} 台设备`);
    clearSelection();
    refreshAll();
  } finally {
    busy.value = false;
  }
}
async function resetDevices() {
  const ids = selectedIds.value;
  if (ids.length === 0) return ElMessage.warning('请先选择需要重置的设备');
  try {
    await ElMessageBox.confirm(
      `确定要将选中的 ${ids.length} 台设备执行重置操作吗？`,
      '设备重置确认',
      {
        closeOnClickModal: false,
        type: 'warning',
      },
    );
  } catch {
    return;
  }
  busy.value = true;
  try {
    await resetAssetContainerApi(ids);
    ElMessage.success('设备重置需要一段时间，稍后再查看！');
    clearSelection();
    refreshAll();
  } finally {
    busy.value = false;
  }
}
async function cancelLine(ids: string[]) {
  if (ids.length === 0) return ElMessage.warning('请先勾选设备');
  try {
    await ElMessageBox.confirm(
      ids.length === 1
        ? '确定要取消该设备的专线配置吗？'
        : `确定取消已选 ${ids.length} 台设备的专线配置吗？`,
      '取消专线确认',
      { type: 'warning' },
    );
  } catch {
    return;
  }
  await cancelAssetDedicatedLineApi({ deviceIds: ids });
  ElMessage.success('取消专线成功');
  clearSelection();
  void load();
}
function onMore(cmd: string) {
  switch (cmd) {
    case 'cancelLine': {
      void cancelLine(selectedIds.value);
      break;
    }
    case 'quickNew': {
      ElMessage.warning('一键新机依赖云平台，Lite 本机不支持');
      break;
    }
    case 'reset': {
      void resetDevices();
      break;
    }
  }
}

const groupDialog = ref(false);
const groupMobiles = ref<any[]>([]);
function openGroup() {
  if (selected.value.length === 0) return ElMessage.warning('请先勾选设备');
  const map = new Map<string, any>();
  for (const o of selected.value) {
    if (!o.deviceId) continue;
    map.set(String(o.deviceId), {
      deviceAliases: o.deviceAliases ?? o.phoneModel ?? '',
      deviceCategory: o.phoneBrand ?? o.brand,
      deviceId: o.deviceId,
      deviceIdx: o.deviceIdx ?? '',
      deviceIp: o.deviceIp,
      deviceStatus: o.deviceStatus,
      id: o.deviceId,
    });
  }
  groupMobiles.value = [...map.values()];
  groupDialog.value = true;
}
const lineDialog = ref(false);
function openLine() {
  if (selectedIds.value.length === 0) return ElMessage.warning('请先勾选设备');
  lineDialog.value = true;
}
function goAssociation() {
  void router.push({ path: '/platform', query: { m: 3022 } });
}
function onGroupDone() {
  clearSelection();
  void load();
  void loadGroups();
}
function onLineDone() {
  clearSelection();
  void load();
}

const joined = (v: any) => (Array.isArray(v) ? v.join('、') : (v ?? ''));
const rowClass = ({ row }: { row: any }) => (row.isLock ? 'cp-row-locked' : '');

onMounted(() => {
  void loadOptions();
  void loadStats();
  void load();
});
</script>

<template>
  <div class="cp">
    <el-row :gutter="16" class="cp-stats">
      <el-col v-for="s in statDefs" :key="s.key" :md="6" :sm="12" :xs="24">
        <el-card shadow="hover">
          <div class="cp-stat-title">{{ s.label }}</div>
          <div class="cp-stat-value">{{ stats[s.key] ?? 0 }}</div>
        </el-card>
      </el-col>
    </el-row>

    <el-card class="cp-filter" shadow="never">
      <el-form :model="query" inline @submit.prevent="doSearch">
        <el-form-item label="关键词">
          <el-input
            v-model="query.containerSearch"
            clearable
            placeholder="请输入设备IP / 容器名 / 手机号 / 型号"
            style="width: 260px"
          />
        </el-form-item>
        <el-form-item label="设备筛选">
          <el-input
            v-model="query.containerFilter"
            clearable
            placeholder="请输入设备筛选关键词"
            style="width: 180px"
          />
        </el-form-item>
        <el-form-item label="设备分组">
          <el-select
            v-model="query.suiteIds"
            clearable
            collapse-tags
            filterable
            multiple
            placeholder="请选择容器分组"
            style="width: 200px"
          >
            <el-option
              v-for="g in groups"
              :key="g.id"
              :label="g.suiteName"
              :value="String(g.id)"
            />
          </el-select>
        </el-form-item>
        <el-form-item label="状态">
          <el-select
            v-model="query.relationStatus"
            clearable
            placeholder="请选择状态"
            style="width: 130px"
          >
            <el-option
              v-for="o in statusOptions"
              :key="o.value"
              :label="o.label"
              :value="o.value"
            />
          </el-select>
        </el-form-item>
        <el-form-item label="排序条件">
          <el-select
            v-model="query.sortType"
            clearable
            placeholder="请选择排序"
            style="width: 150px"
          >
            <el-option
              v-for="o in sortOptions"
              :key="o.value"
              :label="o.label"
              :value="o.value"
            />
          </el-select>
        </el-form-item>
        <template v-if="showMore">
          <el-form-item label="所属服务器">
            <el-select
              v-model="query.server"
              clearable
              collapse-tags
              filterable
              multiple
              placeholder="请选择所属服务器"
              remote
              :remote-method="searchServer"
              style="width: 200px"
            >
              <el-option
                v-for="o in serverOptions"
                :key="o.value"
                :label="o.label"
                :value="o.value"
              />
            </el-select>
          </el-form-item>
          <el-form-item label="录入时间">
            <el-date-picker
              v-model="query.timeRange"
              end-placeholder="结束时间"
              start-placeholder="开始时间"
              style="width: 340px"
              type="datetimerange"
              value-format="YYYY-MM-DD HH:mm:ss"
            />
          </el-form-item>
          <el-form-item label="所属芯片">
            <el-select
              v-model="query.chip"
              clearable
              filterable
              placeholder="请选择所属芯片"
              style="width: 160px"
            >
              <el-option
                v-for="c in chipOptions"
                :key="c"
                :label="c"
                :value="c"
              />
            </el-select>
          </el-form-item>
          <el-form-item label="设备IP">
            <el-input
              v-model="query.mobileDeviceIp"
              clearable
              placeholder="请输入设备IP"
              style="width: 150px"
            />
          </el-form-item>
          <el-form-item label="ROM版本">
            <el-input
              v-model="query.systemVersion"
              clearable
              placeholder="请输入ROM版本"
              style="width: 150px"
            />
          </el-form-item>
          <el-form-item label="手机品牌">
            <el-select
              v-model="query.brand"
              clearable
              filterable
              placeholder="请选择手机品牌"
              style="width: 150px"
            >
              <el-option
                v-for="o in brandOptions"
                :key="o.value"
                :label="o.label"
                :value="o.value"
              />
            </el-select>
          </el-form-item>
          <el-form-item label="手机型号">
            <el-input
              v-model="query.deviceMode"
              clearable
              placeholder="请输入手机型号"
              style="width: 150px"
            />
          </el-form-item>
          <el-form-item label="运营商">
            <el-select
              v-model="query.netOperator"
              clearable
              filterable
              placeholder="请选择运营商"
              style="width: 150px"
            >
              <el-option
                v-for="o in operatorOptions"
                :key="o.value"
                :label="o.label"
                :value="o.value"
              />
            </el-select>
          </el-form-item>
          <el-form-item label="手机号码">
            <el-input
              v-model="query.phoneNumber"
              clearable
              placeholder="请输入手机号码"
              style="width: 150px"
            />
          </el-form-item>
          <el-form-item label="设备版本">
            <el-input
              v-model="query.deviceArea"
              clearable
              placeholder="请输入设备版本"
              style="width: 150px"
            />
          </el-form-item>
          <el-form-item label="关联账号">
            <el-input
              v-model="query.appAccount"
              clearable
              placeholder="请输入关联账号"
              style="width: 150px"
            />
          </el-form-item>
          <el-form-item label="关联代理">
            <el-input
              v-model="query.networkIp"
              clearable
              placeholder="请输入关联代理"
              style="width: 150px"
            />
          </el-form-item>
          <el-form-item label="备注">
            <el-input
              v-model="query.remark"
              clearable
              placeholder="请输入备注"
              style="width: 150px"
            />
          </el-form-item>
        </template>
        <el-form-item>
          <el-button native-type="submit" type="primary">查询</el-button>
          <el-button @click="reset">重置</el-button>
          <el-button link type="primary" @click="showMore = !showMore">
            {{ showMore ? '收起' : '展开' }}
          </el-button>
        </el-form-item>
      </el-form>
    </el-card>

    <el-card shadow="never">
      <div class="cp-toolbar">
        <el-button :loading="busy" type="warning" @click="lock(true)">
          锁定
        </el-button>
        <el-button :loading="busy" type="success" @click="lock(false)">
          解锁
        </el-button>
        <el-button type="primary" @click="openGroup">设备分组</el-button>
        <el-button type="primary" @click="openLine">专线配置</el-button>
        <el-button type="primary" @click="goAssociation">关联配置</el-button>
        <el-dropdown trigger="click" @command="onMore">
          <el-button type="primary">
            更多 <span style="margin-left: 4px">▾</span>
          </el-button>
          <template #dropdown>
            <el-dropdown-menu>
              <el-dropdown-item command="reset">设备重置</el-dropdown-item>
              <el-dropdown-item command="quickNew">一键新机</el-dropdown-item>
              <el-dropdown-item command="cancelLine">取消专线</el-dropdown-item>
            </el-dropdown-menu>
          </template>
        </el-dropdown>
        <span class="cp-selected">已选 {{ selectedIds.length }} 台</span>
        <el-button
          v-if="selectedIds.length > 0"
          link
          type="primary"
          @click="clearSelection"
        >
          清除选择
        </el-button>
      </div>

      <el-table
        ref="tableRef"
        v-loading="loading"
        border
        :data="rows"
        row-key="deviceId"
        :row-class-name="rowClass"
        stripe
        @selection-change="(v: any[]) => (selected = v)"
      >
        <el-table-column
          align="center"
          reserve-selection
          type="selection"
          width="50"
        />
        <el-table-column
          label="所属服务器"
          min-width="130"
          prop="server"
          show-overflow-tooltip
        />
        <el-table-column label="录入时间" min-width="160" prop="inputTime" />
        <el-table-column label="所属芯片" min-width="110" prop="chip" />
        <el-table-column label="设备IP" min-width="130" prop="deviceIp">
            <template #default="{ row }">
              {{ deviceIpDisplay(row.deviceIp, row.chip) }}
            </template>
          </el-table-column>
        <el-table-column label="ROM版本" min-width="100" prop="romVersion" />
        <el-table-column label="手机品牌" min-width="100" prop="phoneBrand" />
        <el-table-column label="手机型号" min-width="110" prop="phoneModel" />
        <el-table-column label="运营商" min-width="90" prop="operator" />
        <el-table-column label="手机号码" min-width="120" prop="phoneNum" />
        <el-table-column
          label="设备版本"
          min-width="100"
          prop="deviceVersion"
        />
        <el-table-column label="设备分组" min-width="140" show-overflow-tooltip>
          <template #default="{ row }">{{ joined(row.suiteNames) }}</template>
        </el-table-column>
        <el-table-column label="关联账号" min-width="140" show-overflow-tooltip>
          <template #default="{ row }">{{ joined(row.accountNames) }}</template>
        </el-table-column>
        <el-table-column
          label="关联代理"
          min-width="150"
          prop="proxyIp"
          show-overflow-tooltip
        />
        <el-table-column label="备注" min-width="160">
          <template #default="{ row }">
            <el-input
              v-if="editingId === String(row.deviceId)"
              v-model="editingValue"
              maxlength="50"
              size="small"
              @blur="confirmEdit"
              @keyup.enter="confirmEdit"
              @keyup.esc="editingId = ''"
            />
            <div
              v-else
              class="cp-remark"
              :title="row.remark"
              @click="startEdit(row)"
            >
              {{ row.remark || '点击添加备注' }}
            </div>
          </template>
        </el-table-column>
        <el-table-column label="状态" min-width="90" prop="deviceStatusName" />
        <el-table-column label="调度状态" min-width="90">
          <template #default="{ row }">
            {{ row.manuallyDisabled === true ? '调度禁用' : '调度启用' }}
          </template>
        </el-table-column>
        <el-table-column fixed="right" label="操作" width="110">
          <template #default="{ row }">
            <el-button
              v-if="row.hasDedicatedLine"
              link
              type="primary"
              @click="cancelLine([String(row.deviceId)])"
            >
              取消专线
            </el-button>
            <span v-else style="color: #c0c4cc">-</span>
          </template>
        </el-table-column>
      </el-table>

      <el-pagination
        v-model:current-page="pager.current"
        v-model:page-size="pager.size"
        background
        class="cp-pager"
        layout="total, sizes, prev, pager, next, jumper"
        :page-sizes="[10, 20, 50, 100]"
        :total="pager.total"
        @current-change="load"
        @size-change="doSearch"
      />
    </el-card>

    <DeviceGroupDialog
      v-model="groupDialog"
      :groups="groups"
      :mobiles="groupMobiles"
      @done="onGroupDone"
    />
    <DedicatedLineDialog
      v-model="lineDialog"
      :device-ids="selectedIds"
      @done="onLineDone"
    />
  </div>
</template>

<style scoped>
.cp-stats {
  margin-bottom: 12px;
}
.cp-stat-title {
  color: #909399;
  font-size: 13px;
}
.cp-stat-value {
  font-size: 26px;
  font-weight: 600;
  margin-top: 6px;
}
.cp-filter {
  margin-bottom: 12px;
}
.cp-toolbar {
  align-items: center;
  display: flex;
  flex-wrap: wrap;
  gap: 8px;
  margin-bottom: 12px;
}
.cp-toolbar :deep(.el-button + .el-button) {
  margin-left: 0;
}
.cp-selected {
  color: #606266;
  font-size: 13px;
  margin-left: 8px;
}
.cp-pager {
  justify-content: flex-end;
  margin-top: 12px;
}
.cp-remark {
  cursor: pointer;
  min-height: 22px;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}
:deep(.cp-row-locked) {
  color: #c0c4cc;
}
</style>

<script lang="ts" setup>
/**
 * 设备录入 · 盒子：本地 ARM 服务器 / AIBOX。沿用原「服务器管理」的创建服务表单，
 * 保存后在「节点」里刷新即可把盒子上的设备录入平台。
 */
import type { FormInstance, FormRules } from 'element-plus';

import type { ArmServerForm } from '#/api/core/arm-server';
import type { BoxRow, BoxScanRow } from '#/api/core/device-entry';

import { onMounted, reactive, ref } from 'vue';
import { useRouter } from 'vue-router';

import { Page } from '@vben/common-ui';
import { $t } from '@vben/locales';

import { ElMessage, ElMessageBox } from 'element-plus';

import {
  armConfigApi,
  armDeleteApi,
  armGetApi,
  armSaveApi,
  downloadTemplate,
  uploadXlsx,
} from '#/api/core/arm-server';
import { fetchBoxPage, scanBoxes } from '#/api/core/device-entry';

defineOptions({ name: 'DeviceEntryBox' });

const router = useRouter();
const query = reactive({
  address: '',
  armName: '',
  machineRoom: '',
  manager: '',
});
const pager = reactive({ pageNum: 1, pageSize: 10, total: 0 });
const rows = ref<BoxRow[]>([]);
const loading = ref(false);

async function load() {
  loading.value = true;
  try {
    const d = await fetchBoxPage({
      ...query,
      pageNum: pager.pageNum,
      pageSize: pager.pageSize,
    });
    rows.value = d.records || [];
    pager.total = d.total || 0;
  } catch {
    // 业务错误由请求拦截器提示
  } finally {
    loading.value = false;
  }
}

function search() {
  pager.pageNum = 1;
  void load();
}

function reset() {
  Object.assign(query, {
    address: '',
    armName: '',
    machineRoom: '',
    manager: '',
  });
  search();
}

onMounted(load);

// ---- 新增 / 编辑
const editVisible = ref(false);
const editId = ref('');
const saving = ref(false);
const showPwd = ref(false);
const formRef = ref<FormInstance>();
const blank = (): ArmServerForm => ({
  address: '',
  armArea: '',
  armName: '',
  chipCode: '',
  configInfo: '',
  containerIpSegment: '',
  description: '',
  machineRoom: '',
  manager: '',
  manufacturer: '',
  nodeIpSegment: '',
  nodePasswd: '',
  nodeUser: '',
});
const form = ref<ArmServerForm>(blank());
const rules: FormRules = {
  address: [
    { message: $t('deviceEntry.box.ip'), required: true, trigger: 'blur' },
    { max: 50, message: $t('deviceEntry.box.ip'), trigger: 'blur' },
  ],
  armName: [
    { message: $t('deviceEntry.box.name'), required: true, trigger: 'blur' },
  ],
  chipCode: [
    { message: $t('deviceEntry.box.chip'), required: true, trigger: 'change' },
  ],
  nodePasswd: [
    {
      message: $t('deviceEntry.box.nodePasswd'),
      required: true,
      trigger: 'blur',
    },
  ],
  nodeUser: [
    {
      message: $t('deviceEntry.box.nodeUser'),
      required: true,
      trigger: 'blur',
    },
  ],
};
/** 盒子：ARM 服务器 / AIBOX；云机不在这个页面创建 */
const chipCodes = ['ARM_3588', 'ARM_3399', 'C_ARM_392000', 'AIBOX_L02'];

async function openEdit(id = '') {
  editId.value = id;
  form.value = blank();
  showPwd.value = false;
  editVisible.value = true;
  if (id) {
    try {
      const res: any = await armGetApi(id);
      form.value = { ...blank(), ...res?.data };
    } catch {
      // 业务错误由请求拦截器提示
    }
  }
}

/** 填完地址后自动取配置信息（取不到就手填） */
async function fetchConfig() {
  const ip = form.value.address?.trim();
  if (!ip) return;
  try {
    const res: any = await armConfigApi(ip);
    form.value.configInfo = res?.data || '';
  } catch {
    // 盒子离线时取不到，保持手填
  }
}

async function save() {
  if (!(await formRef.value?.validate().catch(() => false))) return;
  saving.value = true;
  try {
    await armSaveApi({ ...form.value, armId: editId.value || null });
    ElMessage.success($t('deviceEntry.box.saved'));
    editVisible.value = false;
    if (!editId.value) pager.pageNum = 1;
    await load();
  } catch {
    // 业务错误由请求拦截器提示
  } finally {
    saving.value = false;
  }
}

async function remove(row: BoxRow) {
  try {
    await ElMessageBox.confirm(
      $t('deviceEntry.box.deleteConfirm', { address: row.address }),
      $t('deviceEntry.box.delete'),
      { confirmButtonText: $t('deviceEntry.box.delete'), type: 'warning' },
    );
  } catch {
    return;
  }
  try {
    await armDeleteApi(String(row.armId));
    ElMessage.success($t('deviceEntry.box.deleted'));
    pager.pageNum = 1;
    await load();
  } catch {
    // 业务错误由请求拦截器提示
  }
}

function openNodes(row: BoxRow) {
  void router.push({
    path: '/platform/deviceEntry/node',
    query: { armId: row.armId },
  });
}

// ---- 导入
const importVisible = ref(false);
const importFile = ref<File | null>(null);
const importing = ref(false);

function pick(e: Event) {
  const f = (e.target as HTMLInputElement).files?.[0] || null;
  if (f && !f.name.endsWith('.xlsx')) {
    ElMessage.warning('请选择 .xlsx 文件');
    importFile.value = null;
    return;
  }
  importFile.value = f;
}

async function doImport() {
  if (!importFile.value) return ElMessage.warning('请先选择文件');
  importing.value = true;
  try {
    const r = await uploadXlsx('arm', importFile.value);
    if (r.code !== 200) return ElMessage.error(r.msg || '导入失败');
    ElMessage.success(r.msg || '导入成功');
    importVisible.value = false;
    importFile.value = null;
    pager.pageNum = 1;
    await load();
  } finally {
    importing.value = false;
  }
}

// ---- 网段扫描录入（只识别 AIBOX，只读探测）
const scanVisible = ref(false);
const scanning = ref(false);
const importingScan = ref(false);
const scanForm = reactive({ bmcPort: 80, cidr: '172.25.2.0/24', port: 11223 });
const scanResult = ref<BoxScanRow[]>([]);
const scanScanned = ref(0);
const selectedIps = ref<string[]>([]);
const scanNames = reactive<Record<string, string>>({});
/** 最近一次导入的逐台结果 */
const scanReport = ref<{ ip: string; ok: boolean }[]>([]);

function exportScanCsv() {
  if (scanResult.value.length === 0) return;
  const lines = ['ip,type,devices,exists,name'];
  scanResult.value.forEach((b) => {
    lines.push(
      [b.ip, b.type, b.devices, b.exists ? '1' : '0', scanNames[b.ip] || ''].join(','),
    );
  });
  const blob = new Blob([`\ufeff${lines.join('\n')}`], {
    type: 'text/csv;charset=utf-8',
  });
  const a = document.createElement('a');
  a.href = URL.createObjectURL(blob);
  a.download = `box-scan-${Date.now()}.csv`;
  a.click();
  URL.revokeObjectURL(a.href);
}
const scanImportForm = reactive({
  manager: '',
  machineRoom: '',
  nodePasswd: 'linaro',
  nodeUser: 'linaro',
});

function openScan() {
  scanVisible.value = true;
  scanResult.value = [];
  scanScanned.value = 0;
  selectedIps.value = [];
}

async function doScan() {
  const cidr = scanForm.cidr.trim();
  if (!cidr) return ElMessage.warning($t('deviceEntry.box.scanCidrPh'));
  scanning.value = true;
  scanResult.value = [];
  selectedIps.value = [];
  scanScanned.value = 0;
  try {
    const r = await scanBoxes({
      bmcPort: scanForm.bmcPort,
      cidr,
      port: scanForm.port,
    });
    scanScanned.value = r.scanned || 0;
    scanResult.value = r.boxes || [];
    scanResult.value.forEach((b) => {
      const last = b.ip.split('.').pop() || '';
      scanNames[b.ip] = `aibox-${last}`;
    });
    selectedIps.value = scanResult.value
      .filter((b) => !b.exists)
      .map((b) => b.ip);
    if (scanResult.value.length === 0) {
      ElMessage.info($t('deviceEntry.box.scanEmpty'));
    }
  } catch {
    // 业务错误由请求拦截器提示
  } finally {
    scanning.value = false;
  }
}

async function doImportScan() {
  const picked = scanResult.value.filter(
    (b) => !b.exists && selectedIps.value.includes(b.ip),
  );
  if (picked.length === 0) {
    return ElMessage.warning($t('deviceEntry.box.scanSelectNone'));
  }
  try {
    await ElMessageBox.confirm(
      $t('deviceEntry.box.scanConfirm', { n: picked.length }),
      $t('deviceEntry.box.scanTitle'),
      { type: 'warning' },
    );
  } catch {
    return;
  }
  importingScan.value = true;
  let ok = 0;
  let fail = 0;
  scanReport.value = [];
  try {
    for (const b of picked) {
      try {
        await armSaveApi({
          address: b.ip,
          armName: scanNames[b.ip] || `aibox-${b.ip.split('.').pop()}`,
          armPort: String(b.port || scanForm.port),
          chipCode: b.type || 'AIBOX_L02',
          description: 'Lite 网段扫描录入',
          machineRoom: scanImportForm.machineRoom,
          manager: scanImportForm.manager,
          nodePasswd: scanImportForm.nodePasswd,
          nodeUser: scanImportForm.nodeUser,
        });
        ok += 1;
        scanReport.value.push({ ip: b.ip, ok: true });
      } catch {
        fail += 1;
        scanReport.value.push({ ip: b.ip, ok: false });
      }
    }
    ElMessage.success(
      $t('deviceEntry.box.scanImported', { fail, ok }),
    );
    pager.pageNum = 1;
    await load();
  } finally {
    importingScan.value = false;
  }
}
</script>

<template>
  <Page
    :description="$t('deviceEntry.box.desc')"
    :title="$t('deviceEntry.box.title')"
  >
    <el-card shadow="never">
      <el-form :model="query" inline @submit.prevent="search">
        <el-form-item :label="$t('deviceEntry.box.ip')">
          <el-input
            v-model="query.address"
            clearable
            placeholder="192.168.1.10"
          />
        </el-form-item>
        <el-form-item :label="$t('deviceEntry.box.name')">
          <el-input v-model="query.armName" clearable />
        </el-form-item>
        <el-form-item :label="$t('deviceEntry.box.room')">
          <el-input v-model="query.machineRoom" clearable />
        </el-form-item>
        <el-form-item :label="$t('deviceEntry.box.manager')">
          <el-input v-model="query.manager" clearable />
        </el-form-item>
        <el-form-item>
          <el-button type="primary" native-type="submit">
            {{ $t('deviceEntry.box.search') }}
          </el-button>
          <el-button @click="reset">
            {{ $t('deviceEntry.box.reset') }}
          </el-button>
        </el-form-item>
      </el-form>
      <div class="box-bar">
        <el-button type="primary" @click="openEdit()">
          {{ $t('deviceEntry.box.create') }}
        </el-button>
        <el-button type="primary" plain @click="importVisible = true">
          {{ $t('deviceEntry.box.import') }}
        </el-button>
        <el-button type="success" plain @click="openScan">
          {{ $t('deviceEntry.box.scanTitle') }}
        </el-button>
      </div>
      <el-table
        v-loading="loading"
        :data="rows"
        row-key="armId"
        style="width: 100%"
      >
        <el-table-column
          prop="address"
          :label="$t('deviceEntry.box.ip')"
          min-width="130"
        />
        <el-table-column
          prop="armName"
          :label="$t('deviceEntry.box.name')"
          min-width="140"
        />
        <el-table-column
          prop="chipCode"
          :label="$t('deviceEntry.box.chip')"
          min-width="120"
        />
        <el-table-column
          prop="deviceNum"
          :label="$t('deviceEntry.box.devices')"
          width="100"
        />
        <el-table-column
          prop="configInfo"
          :label="$t('deviceEntry.box.config')"
          min-width="160"
          show-overflow-tooltip
        />
        <el-table-column
          prop="machineRoom"
          :label="$t('deviceEntry.box.room')"
          min-width="110"
        />
        <el-table-column
          prop="manager"
          :label="$t('deviceEntry.box.manager')"
          min-width="100"
        />
        <el-table-column
          prop="description"
          :label="$t('deviceEntry.box.descField')"
          min-width="140"
          show-overflow-tooltip
        />
        <el-table-column
          :label="$t('deviceEntry.real.action')"
          width="190"
          fixed="right"
        >
          <template #default="{ row }">
            <el-button link type="primary" @click="openEdit(String(row.armId))">
              {{ $t('deviceEntry.box.edit') }}
            </el-button>
            <el-button link type="primary" @click="openNodes(row)">
              {{ $t('deviceEntry.box.nodes') }}
            </el-button>
            <el-button link type="danger" @click="remove(row)">
              {{ $t('deviceEntry.box.delete') }}
            </el-button>
          </template>
        </el-table-column>
      </el-table>
      <el-pagination
        v-model:current-page="pager.pageNum"
        v-model:page-size="pager.pageSize"
        class="box-pager"
        background
        layout="total, sizes, prev, pager, next"
        :total="pager.total"
        :page-sizes="[10, 20, 50, 100]"
        @change="load"
      />
    </el-card>

    <el-dialog
      v-model="editVisible"
      :title="
        editId ? $t('deviceEntry.box.edit') : $t('deviceEntry.box.create')
      "
      width="560px"
      append-to-body
      :close-on-click-modal="false"
    >
      <el-form ref="formRef" :model="form" :rules="rules" label-width="110px">
        <el-form-item :label="$t('deviceEntry.box.ip')" prop="address">
          <el-input
            v-model="form.address"
            placeholder="192.168.1.10"
            @blur="fetchConfig"
          />
        </el-form-item>
        <el-form-item :label="$t('deviceEntry.box.name')" prop="armName">
          <el-input v-model="form.armName" />
        </el-form-item>
        <el-form-item
          :label="$t('deviceEntry.box.manufacturer')"
          prop="manufacturer"
        >
          <el-input v-model="form.manufacturer" />
        </el-form-item>
        <el-form-item
          :label="$t('deviceEntry.box.nodeSegment')"
          prop="nodeIpSegment"
        >
          <el-input
            v-model="form.nodeIpSegment"
            placeholder="192.168.1.1-192.168.1.20"
          />
        </el-form-item>
        <el-form-item
          :label="$t('deviceEntry.box.containerSegment')"
          prop="containerIpSegment"
        >
          <el-input
            v-model="form.containerIpSegment"
            placeholder="192.168.1.1-192.168.1.20"
          />
        </el-form-item>
        <el-form-item :label="$t('deviceEntry.box.chip')" prop="chipCode">
          <el-select v-model="form.chipCode" style="width: 100%">
            <el-option v-for="c in chipCodes" :key="c" :label="c" :value="c" />
          </el-select>
        </el-form-item>
        <el-form-item :label="$t('deviceEntry.box.config')" prop="configInfo">
          <el-input v-model="form.configInfo" />
        </el-form-item>
        <el-form-item :label="$t('deviceEntry.box.room')" prop="machineRoom">
          <el-input v-model="form.machineRoom" />
        </el-form-item>
        <el-form-item :label="$t('deviceEntry.box.manager')" prop="manager">
          <el-input v-model="form.manager" />
        </el-form-item>
        <el-form-item :label="$t('deviceEntry.box.nodeUser')" prop="nodeUser">
          <el-input v-model="form.nodeUser" autocomplete="off" />
        </el-form-item>
        <el-form-item
          :label="$t('deviceEntry.box.nodePasswd')"
          prop="nodePasswd"
        >
          <el-input
            v-model="form.nodePasswd"
            :type="showPwd ? 'text' : 'password'"
            autocomplete="new-password"
          >
            <template #suffix>
              <el-link :underline="false" @click="showPwd = !showPwd">
                {{ showPwd ? '隐藏' : '显示' }}
              </el-link>
            </template>
          </el-input>
        </el-form-item>
        <el-form-item :label="$t('deviceEntry.box.area')" prop="armArea">
          <el-select v-model="form.armArea" clearable style="width: 100%">
            <el-option :label="$t('deviceEntry.box.domestic')" value="国内" />
            <el-option :label="$t('deviceEntry.box.overseas')" value="国外" />
          </el-select>
        </el-form-item>
        <el-form-item
          :label="$t('deviceEntry.box.descField')"
          prop="description"
        >
          <el-input
            v-model="form.description"
            type="textarea"
            :rows="3"
            maxlength="150"
            show-word-limit
          />
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="form = blank()">
          {{ $t('deviceEntry.box.clear') }}
        </el-button>
        <el-button type="primary" :loading="saving" @click="save">
          {{ $t('deviceEntry.box.confirm') }}
        </el-button>
      </template>
    </el-dialog>

    <el-dialog
      v-model="importVisible"
      :title="$t('deviceEntry.box.import')"
      width="460px"
      append-to-body
      :close-on-click-modal="false"
    >
      <p class="box-tip">请先下载模板，按模板填写后上传 .xlsx 文件。</p>
      <p>
        <el-link type="primary" @click="downloadTemplate('arm')">
          下载模板
        </el-link>
      </p>
      <input accept=".xlsx" type="file" @change="pick" />
      <template #footer>
        <el-button @click="importVisible = false">
          {{ $t('deviceEntry.box.cancel') }}
        </el-button>
        <el-button type="primary" :loading="importing" @click="doImport">
          {{ $t('deviceEntry.box.import') }}
        </el-button>
      </template>
    </el-dialog>

    <el-dialog
      v-model="scanVisible"
      :title="$t('deviceEntry.box.scanTitle')"
      width="900px"
      append-to-body
      :close-on-click-modal="false"
    >
      <div class="scan-bar">
        <el-input
          v-model="scanForm.cidr"
          :placeholder="$t('deviceEntry.box.scanCidrPh')"
          style="width: 240px"
        />
        <el-tooltip :content="$t('deviceEntry.box.scanPortAibox')" placement="top">
          <el-input-number
            v-model="scanForm.port"
            :max="65535"
            :min="1"
            controls-position="right"
            style="width: 130px"
          />
        </el-tooltip>
        <el-tooltip :content="$t('deviceEntry.box.scanPortBmc')" placement="top">
          <el-input-number
            v-model="scanForm.bmcPort"
            :max="65535"
            :min="1"
            controls-position="right"
            style="width: 130px"
          />
        </el-tooltip>
        <el-button type="primary" :loading="scanning" @click="doScan">
          {{ $t('deviceEntry.box.scanStart') }}
        </el-button>
        <el-button
          v-if="scanResult.length > 0"
          plain
          @click="exportScanCsv"
        >
          {{ $t('deviceEntry.box.scanExport') }}
        </el-button>
        <span v-if="scanScanned > 0" class="box-tip">
          {{ $t('deviceEntry.box.scanScanned', { n: scanScanned }) }}
        </span>
      </div>
      <p class="box-tip">{{ $t('deviceEntry.box.scanHint') }}</p>

      <el-table
        v-loading="scanning"
        :data="scanResult"
        max-height="340"
        style="width: 100%"
      >
        <el-table-column width="46">
          <template #default="{ row }">
            <el-checkbox
              v-model="selectedIps"
              :disabled="row.exists"
              :value="row.ip"
            />
          </template>
        </el-table-column>
        <el-table-column
          prop="ip"
          :label="$t('deviceEntry.box.ip')"
          width="150"
        />
        <el-table-column
          prop="type"
          :label="$t('deviceEntry.box.chip')"
          width="120"
        />
        <el-table-column
          prop="devices"
          :label="$t('deviceEntry.box.deviceNum')"
          width="100"
        />
        <el-table-column width="110">
          <template #default="{ row }">
            <el-tag :type="row.exists ? 'info' : 'success'" size="small">
              {{
                row.exists
                  ? $t('deviceEntry.box.scanExists')
                  : $t('deviceEntry.box.scanNew')
              }}
            </el-tag>
          </template>
        </el-table-column>
        <el-table-column :label="$t('deviceEntry.box.name')">
          <template #default="{ row }">
            <el-input
              v-model="scanNames[row.ip]"
              :disabled="row.exists"
              size="small"
            />
          </template>
        </el-table-column>
      </el-table>

      <div v-if="scanReport.length > 0" class="scan-report">
        <div class="box-tip">{{ $t('deviceEntry.box.scanReport') }}</div>
        <div class="scan-report-list">
          <el-tag
            v-for="r in scanReport"
            :key="r.ip"
            :type="r.ok ? 'success' : 'danger'"
            size="small"
          >
            {{ r.ip }} {{ r.ok ? '✓' : '✕' }}
          </el-tag>
        </div>
      </div>

      <div class="scan-import">
        <el-input
          v-model="scanImportForm.nodeUser"
          :placeholder="$t('deviceEntry.box.nodeUser')"
          style="width: 150px"
        />
        <el-input
          v-model="scanImportForm.nodePasswd"
          :placeholder="$t('deviceEntry.box.nodePasswd')"
          show-password
          style="width: 150px"
          type="password"
        />
        <el-input
          v-model="scanImportForm.machineRoom"
          :placeholder="$t('deviceEntry.box.room')"
          style="width: 140px"
        />
        <el-input
          v-model="scanImportForm.manager"
          :placeholder="$t('deviceEntry.box.manager')"
          style="width: 140px"
        />
      </div>

      <template #footer>
        <el-button @click="scanVisible = false">
          {{ $t('deviceEntry.box.cancel') }}
        </el-button>
        <el-button
          type="primary"
          :disabled="selectedIps.length === 0"
          :loading="importingScan"
          @click="doImportScan"
        >
          {{ $t('deviceEntry.box.scanImport', { n: selectedIps.length }) }}
        </el-button>
      </template>
    </el-dialog>
  </Page>
</template>

<style scoped>
.box-bar {
  display: flex;
  gap: 8px;
  margin-bottom: 12px;
}
.box-pager {
  justify-content: flex-end;
  margin-top: 14px;
}
.box-tip {
  margin: 0 0 8px;
  color: var(--el-text-color-secondary);
  font-size: 13px;
}

.scan-bar {
  display: flex;
  flex-wrap: wrap;
  gap: 8px;
  align-items: center;
  margin-bottom: 6px;
}

.scan-import {
  display: flex;
  flex-wrap: wrap;
  gap: 8px;
  margin-top: 12px;
}

.scan-report {
  margin-top: 10px;
}

.scan-report-list {
  display: flex;
  flex-wrap: wrap;
  gap: 6px;
}
</style>

<script lang="ts" setup>
/** 云手机 · 服务器节点：某台 ARM 服务器下的节点列表（搜索、刷新设备、开关机/重启、导入）。 */
import type { NodeRow } from '#/api/core/arm-server';

import { onMounted, reactive, ref } from 'vue';
import { useRoute, useRouter } from 'vue-router';

import { Page } from '@vben/common-ui';

import { ElMessage, ElMessageBox } from 'element-plus';

import { downloadTemplate, nodeOperateApi, nodePageApi, nodeReloadApi, uploadXlsx } from '#/api/core/arm-server';

defineOptions({ name: 'CloudPhoneArmNode' });

const route = useRoute();
const router = useRouter();
const armId = String(route.query.armId || '');
const query = reactive({ chipCode: '', nodeCode: '', nodeIp: '', nodeState: '' });
const pager = reactive({ pageNum: 1, pageSize: 10, total: 0 });
const rows = ref<NodeRow[]>([]);
const loading = ref(false);
const selected = ref<NodeRow[]>([]);

async function load() {
  loading.value = true;
  try {
    const res: any = await nodePageApi({ ...query, armId, pageNum: pager.pageNum, pageSize: pager.pageSize });
    const d = res?.data || {};
    rows.value = d.records || [];
    pager.total = d.total || 0;
    if (rows.value.length === 0 && pager.total > 0 && pager.pageNum > 1) {
      pager.pageNum = 1;
      await load();
    }
  } finally {
    loading.value = false;
  }
}

function search() {
  pager.pageNum = 1;
  void load();
}

function reset() {
  Object.assign(query, { chipCode: '', nodeCode: '', nodeIp: '', nodeState: '' });
  search();
}

onMounted(load);

const ids = () => selected.value.map((r) => r.nodeId);

async function reload() {
  if (ids().length === 0) return ElMessage.warning('请先选中需要刷新的节点');
  await ElMessageBox.confirm(`确认刷新选中的 ${ids().length} 个节点下的设备信息吗？`, '刷新节点', { type: 'warning' });
  await nodeReloadApi(armId, ids());
  ElMessage.success('刷新成功');
  await load();
}

const stateText: Record<string, string> = { POWER_ON: '开机', RESTART: '重启', SHUTDOWN: '关机' };

async function operate(op: string) {
  if (ids().length === 0) return ElMessage.warning('请先选中节点');
  await ElMessageBox.confirm(`确认对选中的 ${ids().length} 个节点执行「${stateText[op]}」吗？`, '修改状态', { type: 'warning' });
  await nodeOperateApi(ids(), op);
  ElMessage.success(`已执行：${stateText[op]}`);
  await load();
}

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
    const r = await uploadXlsx('node', importFile.value);
    if (r.code !== 200) return ElMessage.error(r.msg || '导入失败');
    ElMessage.success(r.msg || '导入成功');
    importVisible.value = false;
    importFile.value = null;
    await load();
  } finally {
    importing.value = false;
  }
}
</script>

<template>
  <Page title="节点信息" description="该服务器下的节点">
    <el-card shadow="never">
      <el-form :model="query" inline @submit.prevent="search">
        <el-form-item label="节点编号"><el-input v-model="query.nodeCode" clearable /></el-form-item>
        <el-form-item label="节点 IP"><el-input v-model="query.nodeIp" clearable /></el-form-item>
        <el-form-item label="芯片编号"><el-input v-model="query.chipCode" clearable /></el-form-item>
        <el-form-item label="状态">
          <el-select v-model="query.nodeState" clearable placeholder="全部" style="width: 110px">
            <el-option label="在线" value="ONLINE" />
            <el-option label="离线" value="OFFLINE" />
          </el-select>
        </el-form-item>
        <el-form-item>
          <el-button type="primary" native-type="submit">查询</el-button>
          <el-button @click="reset">重置</el-button>
        </el-form-item>
      </el-form>
      <div class="node-bar">
        <el-button @click="router.back()">返回服务器列表</el-button>
        <el-button type="primary" @click="reload">刷新节点</el-button>
        <el-dropdown @command="operate">
          <el-button type="primary">开关机 / 重启</el-button>
          <template #dropdown>
            <el-dropdown-menu>
              <el-dropdown-item command="POWER_ON">开机</el-dropdown-item>
              <el-dropdown-item command="RESTART">重启</el-dropdown-item>
              <el-dropdown-item command="SHUTDOWN">关机</el-dropdown-item>
            </el-dropdown-menu>
          </template>
        </el-dropdown>
        <el-button type="primary" plain @click="importVisible = true">导入</el-button>
      </div>
      <el-table v-loading="loading" :data="rows" row-key="nodeId" style="width: 100%" @selection-change="(v: NodeRow[]) => (selected = v)">
        <el-table-column type="selection" width="48" />
        <el-table-column prop="nodeCode" label="节点编号" min-width="110" />
        <el-table-column prop="nodeIp" label="节点 IP" min-width="130" />
        <el-table-column prop="chipCode" label="芯片编号" min-width="110" />
        <el-table-column prop="deviceNum" label="设备数量" width="100" />
        <el-table-column label="节点状态" width="100">
          <template #default="{ row }">
            <el-tag :type="row.nodeState === 'ONLINE' ? 'success' : 'info'" size="small">{{ row.nodeState === 'ONLINE' ? '在线' : '离线' }}</el-tag>
          </template>
        </el-table-column>
        <el-table-column prop="nodeMac" label="Mac 地址" min-width="140" />
        <el-table-column prop="ram" label="总运行内存" min-width="110" />
      </el-table>
      <el-pagination
        v-model:current-page="pager.pageNum"
        v-model:page-size="pager.pageSize"
        class="node-pager"
        background
        layout="total, sizes, prev, pager, next"
        :total="pager.total"
        :page-sizes="[10, 20, 50, 100]"
        @change="load"
      />
    </el-card>

    <el-dialog v-model="importVisible" title="导入节点" width="460px" append-to-body :close-on-click-modal="false">
      <p class="node-tip">请先下载模板，按模板填写后上传 .xlsx 文件。</p>
      <p><el-link type="primary" @click="downloadTemplate('node')">下载模板</el-link></p>
      <input type="file" accept=".xlsx" @change="pick" />
      <template #footer>
        <el-button @click="importVisible = false">取消</el-button>
        <el-button type="primary" :loading="importing" @click="doImport">导入</el-button>
      </template>
    </el-dialog>
  </Page>
</template>

<style scoped>
.node-bar {
  display: flex;
  gap: 8px;
  margin-bottom: 12px;
}
.node-pager {
  justify-content: flex-end;
  margin-top: 14px;
}
.node-tip {
  margin: 0 0 8px;
  color: var(--el-text-color-secondary);
  font-size: 13px;
}
</style>

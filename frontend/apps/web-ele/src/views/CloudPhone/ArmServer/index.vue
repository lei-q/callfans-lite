<script lang="ts" setup>
/** 云手机 · 服务器管理：ARM 服务器列表（搜索、新增/编辑、删除、导入、板卡映射），点「节点」进入该服务器的节点列表。 */
import type { FormInstance, FormRules } from 'element-plus';

import type { ArmServerForm, ArmServerRow } from '#/api/core/arm-server';

import { onMounted, reactive, ref } from 'vue';
import { useRouter } from 'vue-router';

import { Page } from '@vben/common-ui';

import { ElMessage, ElMessageBox } from 'element-plus';

import {
  armConfigApi,
  armDeleteApi,
  armGetApi,
  armPageApi,
  armSaveApi,
  downloadTemplate,
  uploadXlsx,
} from '#/api/core/arm-server';

defineOptions({ name: 'CloudPhoneArmServer' });

const router = useRouter();
const query = reactive({ address: '', armName: '', machineRoom: '', manager: '' });
const pager = reactive({ pageNum: 1, pageSize: 10, total: 0 });
const rows = ref<ArmServerRow[]>([]);
const loading = ref(false);

async function load() {
  loading.value = true;
  try {
    const res: any = await armPageApi({ ...query, pageNum: pager.pageNum, pageSize: pager.pageSize });
    const d = res?.data || {};
    rows.value = d.records || [];
    pager.total = d.total || 0;
  } finally {
    loading.value = false;
  }
}

function search() {
  pager.pageNum = 1;
  void load();
}

function reset() {
  Object.assign(query, { address: '', armName: '', machineRoom: '', manager: '' });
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
  address: '', armArea: '', armName: '', chipCode: '', configInfo: '', containerIpSegment: '',
  description: '', machineRoom: '', manager: '', manufacturer: '', nodeIpSegment: '', nodePasswd: '', nodeUser: '',
});
const form = ref<ArmServerForm>(blank());
const rules: FormRules = {
  address: [
    { message: '请输入服务器地址', required: true, trigger: 'blur' },
    { max: 50, message: '服务器地址最多 50 个字符', trigger: 'blur' },
  ],
  armName: [{ message: '请输入服务器名称', required: true, trigger: 'blur' }],
  chipCode: [{ message: '请选择芯片类型', required: true, trigger: 'change' }],
  description: [{ max: 150, message: '描述最多 150 个字符', trigger: 'blur' }],
  nodePasswd: [{ message: '请输入节点密码', required: true, trigger: 'blur' }],
  nodeUser: [{ message: '请输入节点账号', required: true, trigger: 'blur' }],
};
const chipCodes = ['ARM_3588', 'ARM_3399', 'C_ARM_392000', 'AIBOX_L02', 'CLOUD_PHONE'];

async function openEdit(id = '') {
  editId.value = id;
  form.value = blank();
  showPwd.value = false;
  editVisible.value = true;
  if (id) {
    const res: any = await armGetApi(id);
    form.value = { ...blank(), ...res?.data };
  }
}

/** 填完地址后自动取配置信息 */
async function fetchConfig() {
  const ip = form.value.address?.trim();
  if (!ip) return;
  try {
    const res: any = await armConfigApi(ip);
    form.value.configInfo = res?.data || '';
  } catch {
    /* 拦截器已提示 */
  }
}

async function save() {
  if (!(await formRef.value?.validate().catch(() => false))) return;
  saving.value = true;
  try {
    await armSaveApi({ ...form.value, armId: editId.value || null });
    ElMessage.success(editId.value ? '修改成功' : '创建成功');
    editVisible.value = false;
    if (!editId.value) pager.pageNum = 1;
    await load();
  } finally {
    saving.value = false;
  }
}

// ---- 删除
async function remove(row: ArmServerRow) {
  await ElMessageBox.confirm(`删除后，${row.address} 服务器上的设备将一并删除！`, '删除确认', {
    confirmButtonText: '删除',
    type: 'warning',
  });
  await armDeleteApi(row.armId);
  ElMessage.success('删除成功');
  pager.pageNum = 1;
  await load();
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

function openNodes(row: ArmServerRow) {
  void router.push({ path: '/platform/cloudPhone/node', query: { armId: row.armId } });
}
</script>

<template>
  <Page title="服务器管理" description="管理云手机所在的 ARM 服务器和节点">
    <el-card shadow="never">
      <el-form :model="query" inline @submit.prevent="search">
        <el-form-item label="IP"><el-input v-model="query.address" clearable placeholder="服务器 IP" /></el-form-item>
        <el-form-item label="名称"><el-input v-model="query.armName" clearable placeholder="服务器名称" /></el-form-item>
        <el-form-item label="机房"><el-input v-model="query.machineRoom" clearable placeholder="所属机房" /></el-form-item>
        <el-form-item label="管理人员"><el-input v-model="query.manager" clearable placeholder="管理人员" /></el-form-item>
        <el-form-item>
          <el-button type="primary" native-type="submit">查询</el-button>
          <el-button @click="reset">重置</el-button>
        </el-form-item>
      </el-form>
      <div class="arm-bar">
        <el-button type="primary" @click="openEdit()">创建服务器</el-button>
        <el-button type="primary" plain @click="importVisible = true">导入</el-button>
      </div>
      <el-table v-loading="loading" :data="rows" row-key="armId" style="width: 100%">
        <el-table-column prop="address" label="IP" min-width="130" />
        <el-table-column prop="armName" label="名称" min-width="140" />
        <el-table-column prop="deviceNum" label="设备数量" width="100" />
        <el-table-column prop="configInfo" label="配置信息" min-width="160" show-overflow-tooltip />
        <el-table-column prop="machineRoom" label="所属机房" min-width="110" />
        <el-table-column prop="manager" label="管理人员" min-width="100" />
        <el-table-column prop="description" label="描述" min-width="140" show-overflow-tooltip />
        <el-table-column label="操作" width="190" fixed="right">
          <template #default="{ row }">
            <el-button link type="primary" @click="openEdit(row.armId)">编辑</el-button>
            <el-button link type="primary" @click="openNodes(row)">节点</el-button>
            <el-button link type="danger" @click="remove(row)">删除</el-button>
          </template>
        </el-table-column>
      </el-table>
      <el-pagination
        v-model:current-page="pager.pageNum"
        v-model:page-size="pager.pageSize"
        class="arm-pager"
        background
        layout="total, sizes, prev, pager, next"
        :total="pager.total"
        :page-sizes="[10, 20, 50, 100]"
        @change="load"
      />
    </el-card>

    <el-dialog v-model="editVisible" :title="editId ? '编辑服务器' : '创建服务器'" width="560px" append-to-body :close-on-click-modal="false">
      <el-form ref="formRef" :model="form" :rules="rules" label-width="110px">
        <el-form-item label="IP 地址" prop="address"><el-input v-model="form.address" placeholder="请输入" @blur="fetchConfig" /></el-form-item>
        <el-form-item label="名称" prop="armName"><el-input v-model="form.armName" placeholder="请输入" /></el-form-item>
        <el-form-item label="厂商" prop="manufacturer"><el-input v-model="form.manufacturer" placeholder="请输入" /></el-form-item>
        <el-form-item label="节点 IP 段" prop="nodeIpSegment"><el-input v-model="form.nodeIpSegment" placeholder="如 192.168.1.1-192.168.1.20" /></el-form-item>
        <el-form-item label="容器 IP 段" prop="containerIpSegment"><el-input v-model="form.containerIpSegment" placeholder="如 192.168.1.1-192.168.1.20" /></el-form-item>
        <el-form-item label="芯片类型" prop="chipCode">
          <el-select v-model="form.chipCode" placeholder="请选择" style="width: 100%">
            <el-option v-for="c in chipCodes" :key="c" :label="c" :value="c" />
          </el-select>
        </el-form-item>
        <el-form-item label="配置信息" prop="configInfo"><el-input v-model="form.configInfo" placeholder="填写 IP 后自动获取，也可手填" /></el-form-item>
        <el-form-item label="所属机房" prop="machineRoom"><el-input v-model="form.machineRoom" placeholder="请输入" /></el-form-item>
        <el-form-item label="管理人员" prop="manager"><el-input v-model="form.manager" placeholder="请输入" /></el-form-item>
        <el-form-item label="节点账号" prop="nodeUser"><el-input v-model="form.nodeUser" placeholder="请输入" autocomplete="off" /></el-form-item>
        <el-form-item label="节点密码" prop="nodePasswd">
          <el-input v-model="form.nodePasswd" :type="showPwd ? 'text' : 'password'" placeholder="请输入" autocomplete="new-password">
            <template #suffix>
              <el-link :underline="false" @click="showPwd = !showPwd">{{ showPwd ? '隐藏' : '显示' }}</el-link>
            </template>
          </el-input>
        </el-form-item>
        <el-form-item label="服务器区域" prop="armArea">
          <el-select v-model="form.armArea" clearable placeholder="请选择" style="width: 100%">
            <el-option label="国内" value="国内" />
            <el-option label="国外" value="国外" />
          </el-select>
        </el-form-item>
        <el-form-item label="描述" prop="description"><el-input v-model="form.description" type="textarea" :rows="3" maxlength="150" show-word-limit /></el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="form = blank()">清空</el-button>
        <el-button type="primary" :loading="saving" @click="save">确定</el-button>
      </template>
    </el-dialog>

    <el-dialog v-model="importVisible" title="导入服务器" width="460px" append-to-body :close-on-click-modal="false">
      <p class="arm-tip">请先下载模板，按模板填写后上传 .xlsx 文件。</p>
      <p><el-link type="primary" @click="downloadTemplate('arm')">下载模板</el-link></p>
      <input type="file" accept=".xlsx" @change="pick" />
      <template #footer>
        <el-button @click="importVisible = false">取消</el-button>
        <el-button type="primary" :loading="importing" @click="doImport">导入</el-button>
      </template>
    </el-dialog>
  </Page>
</template>

<style scoped>
.arm-bar {
  display: flex;
  gap: 8px;
  margin-bottom: 12px;
}
.arm-pager {
  justify-content: flex-end;
  margin-top: 14px;
}
.arm-tip {
  margin: 0 0 8px;
  color: var(--el-text-color-secondary);
  font-size: 13px;
}
</style>

<script lang="ts" setup>
/** 应用管理：应用的增删改、启停，以及应用下的功能（脚本 + 动态表单）配置。 */
import { onMounted, reactive, ref } from 'vue';

import { ElMessage, ElMessageBox } from 'element-plus';

import {
  createPlatformApplicationApi,
  deletePlatformApplicationApi,
  getPlatformApplicationDetailApi,
  getPlatformApplicationOneCloudApi,
  getPlatformApplicationPageApi,
  setPlatformApplicationOneCloudApi,
  updatePlatformApplicationApi,
  updatePlatformApplicationStatusApi,
} from '#/api/core/platform-system';

import ApplicationForm from './ApplicationForm.vue';

const query = reactive<{
  applicationName: string;
  applicationStatus: '' | number;
}>({
  applicationName: '',
  applicationStatus: '',
});
const pager = reactive({ current: 1, size: 10, total: 0 });
const rows = ref<any[]>([]);
const loading = ref(false);
const checked = ref<any[]>([]);
/** Platform 新增的应用 → OneCloud 权限码与启用状态（随安装包提供的应用不在里面） */
const oneCloud = ref<Record<string, { code: string; enabled: boolean }>>({});
async function loadOneCloud() {
  try {
    const r: any = await getPlatformApplicationOneCloudApi();
    oneCloud.value = r?.data ?? r ?? {};
  } catch {
    oneCloud.value = {};
  }
}
async function toggleOneCloud(row: any, on: boolean) {
  try {
    await setPlatformApplicationOneCloudApi(row.id, on ? 1 : 0);
    ElMessage.success(on ? '已标记为在 OneCloud 启用，个人账号将显示该应用菜单' : '已取消，个人账号不再显示该应用菜单');
  } catch {
    // 请求失败：还原开关
  }
  await loadOneCloud();
}
async function copyCode(code: string) {
  try {
    await navigator.clipboard.writeText(code);
    ElMessage.success('权限码已复制');
  } catch {
    ElMessage.info(code);
  }
}

async function load() {
  loading.value = true;
  try {
    const r: any = await getPlatformApplicationPageApi({
      applicationName: query.applicationName.trim() || undefined,
      applicationStatus:
        query.applicationStatus === '' ? undefined : query.applicationStatus,
      current: pager.current,
      size: pager.size,
    });
    rows.value = Array.isArray(r?.data?.records) ? r.data.records : [];
    pager.total = Number(r?.data?.total ?? 0);
    void loadOneCloud();
  } catch {
    rows.value = [];
    pager.total = 0;
  } finally {
    loading.value = false;
  }
}
function search() {
  pager.current = 1;
  void load();
}
function reset() {
  query.applicationName = '';
  query.applicationStatus = '';
  search();
}

function scriptText(row: any) {
  if (Array.isArray(row.programType) && row.programType.length > 0) {
    const t = row.programType
      .map((p: any) => p.programName)
      .filter(Boolean)
      .join('; ');
    return t || '--';
  }
  return row.programName || row.scriptList || '--';
}

// ───── 新增 / 编辑 ─────
const dialogVisible = ref(false);
const current = ref<null | Record<string, any>>(null);
const formRef = ref<any>();

function openAdd() {
  current.value = null;
  dialogVisible.value = true;
}
async function openEdit(row: any) {
  try {
    const r: any = await getPlatformApplicationDetailApi(String(row.id));
    const detail = r?.data ?? {};
    const merged = { ...row, ...detail };
    if (!Array.isArray(merged.programType) || merged.programType.length === 0) {
      merged.programType = row.programType;
    }
    current.value = merged;
    dialogVisible.value = true;
  } catch {
    ElMessage.error('应用详情加载失败');
  }
}
function closeDialog() {
  formRef.value?.reset?.();
  dialogVisible.value = false;
  current.value = null;
}
async function onSubmit(payload: Record<string, any>) {
  try {
    await (payload.id
      ? updatePlatformApplicationApi(payload)
      : createPlatformApplicationApi(payload));
    ElMessage.success(payload.id ? '修改成功' : '新增成功');
    closeDialog();
    await load();
  } catch {
    // 业务错误已由请求拦截器提示
  }
}

// ───── 启停 / 删除 ─────
async function setStatus(row: any, status: 0 | 1) {
  const text =
    status === 1
      ? `确定停用应用「${row.applicationName}」吗？`
      : `确定启用应用「${row.applicationName}」吗？`;
  try {
    await ElMessageBox.confirm(text, '提示', {
      cancelButtonText: '否',
      confirmButtonText: '是',
      type: status === 1 ? 'warning' : 'info',
    });
  } catch {
    return;
  }
  try {
    await updatePlatformApplicationStatusApi(row.id, status);
    ElMessage.success(status === 1 ? '停用成功' : '启用成功');
    await load();
  } catch {
    // 业务错误已提示
  }
}
async function removeApps(list: any[]) {
  try {
    await deletePlatformApplicationApi(list.map((r) => String(r.id)));
    ElMessage.success('删除成功');
    await load();
  } catch {
    // 业务错误已提示
  }
}
async function removeOne(row: any) {
  try {
    await ElMessageBox.confirm(
      `确定删除应用「${row.applicationName}」吗？删除后该应用下的账号也会一并删除。`,
      '提示',
      { type: 'warning' },
    );
  } catch {
    return;
  }
  await removeApps([row]);
}
async function removeBatch() {
  if (checked.value.length === 0) {
    ElMessage.warning('请先选择要删除的应用');
    return;
  }
  try {
    await ElMessageBox.confirm(
      `确定删除所选的 ${checked.value.length} 个应用吗？删除后这些应用下的账号也会一并删除。`,
      '提示',
      { type: 'warning' },
    );
  } catch {
    return;
  }
  await removeApps(checked.value);
}

onMounted(load);
</script>

<template>
  <div>
    <el-form inline @submit.prevent="search">
      <el-form-item label="应用名称">
        <el-input
          v-model="query.applicationName"
          clearable
          placeholder="请输入应用名称"
          @keyup.enter="search"
        />
      </el-form-item>
      <el-form-item label="状态">
        <el-select
          v-model="query.applicationStatus"
          clearable
          placeholder="请选择状态"
          style="width: 140px"
        >
          <el-option label="启用" :value="0" />
          <el-option label="停用" :value="1" />
        </el-select>
      </el-form-item>
      <el-form-item>
        <el-button type="primary" @click="search">查询</el-button>
        <el-button @click="reset">重置</el-button>
      </el-form-item>
    </el-form>
    <div class="am-actions">
      <el-button type="primary" @click="openAdd">新增</el-button>
      <el-button type="danger" @click="removeBatch">批量删除</el-button>
    </div>

    <el-table
      v-loading="loading"
      border
      :data="rows"
      row-key="id"
      @selection-change="(s: any[]) => (checked = s)"
    >
      <el-table-column align="center" type="selection" width="50" />
      <el-table-column
        label="应用名称"
        min-width="120"
        prop="applicationName"
      />
      <el-table-column label="脚本列表" min-width="280" show-overflow-tooltip>
        <template #default="{ row }">{{ scriptText(row) }}</template>
      </el-table-column>
      <el-table-column align="center" label="序号" prop="orderNum" width="80" />
      <el-table-column align="center" label="状态" width="150">
        <template #default="{ row }">
          <el-tag v-if="row.applicationStatus !== 0" size="small" type="info">
            停用
          </el-tag>
          <!-- Platform 新增的应用：要在 OneCloud 授权后才出现在菜单里；点标签复制要建的权限码（不直接展示） -->
          <el-tooltip
            v-else-if="oneCloud[String(row.id)] && !oneCloud[String(row.id)].enabled"
            content="菜单还没在 OneCloud 授权：点击复制权限码，到 OneCloud 创建并授权后，在右侧「标记已授权」"
            placement="top"
          >
            <el-tag
              class="am-tag-click"
              size="small"
              type="warning"
              @click="copyCode(oneCloud[String(row.id)].code)"
            >
              待 OneCloud 启用
            </el-tag>
          </el-tooltip>
          <el-tag v-else size="small" type="success">启用</el-tag>
        </template>
      </el-table-column>
      <el-table-column fixed="right" label="操作" width="200">
        <template #default="{ row }">
          <template v-if="row.applicationStatus === 0">
            <el-button
              v-if="oneCloud[String(row.id)]"
              link
              type="success"
              @click="toggleOneCloud(row, !oneCloud[String(row.id)].enabled)"
            >
              {{ oneCloud[String(row.id)].enabled ? '取消授权' : '标记已授权' }}
            </el-button>
            <el-button link type="warning" @click="setStatus(row, 1)">
              停用
            </el-button>
            <el-button link type="primary" @click="openEdit(row)">
              编辑
            </el-button>
          </template>
          <template v-else>
            <el-button link type="success" @click="setStatus(row, 0)">
              启用
            </el-button>
            <el-button link type="primary" @click="openEdit(row)">
              编辑
            </el-button>
            <el-button link type="danger" @click="removeOne(row)">
              删除
            </el-button>
          </template>
        </template>
      </el-table-column>
    </el-table>
    <div class="am-pager">
      <el-pagination
        background
        layout="total, sizes, prev, pager, next"
        :current-page="pager.current"
        :page-size="pager.size"
        :page-sizes="[10, 20, 50, 100]"
        :total="pager.total"
        @current-change="
          (p: number) => {
            pager.current = p;
            load();
          }
        "
        @size-change="
          (s: number) => {
            pager.size = s;
            pager.current = 1;
            load();
          }
        "
      />
    </div>

    <el-dialog
      v-model="dialogVisible"
      destroy-on-close
      :title="current?.id ? '编辑' : '新增'"
      width="720px"
      @closed="closeDialog"
    >
      <ApplicationForm
        :key="current?.id ? String(current.id) : 'application-form-new'"
        ref="formRef"
        :model-value="current"
        :visible="dialogVisible"
        @submit="onSubmit"
      />
      <template #footer>
        <el-button @click="closeDialog">取消</el-button>
        <el-button type="primary" @click="formRef?.submitFn?.()">
          确定
        </el-button>
      </template>
    </el-dialog>
  </div>
</template>

<style scoped>
.am-actions {
  margin-bottom: 10px;
}
.am-tag-click {
  cursor: pointer;
}
.am-oc {
  display: flex;
  flex-wrap: wrap;
  gap: 8px;
  align-items: center;
}
.am-oc-note {
  color: var(--el-text-color-secondary);
  font-size: 12px;
}
.am-pager {
  display: flex;
  justify-content: flex-end;
  margin-top: 12px;
}
</style>

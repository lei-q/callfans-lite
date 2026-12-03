<script lang="ts" setup>
/** 分组管理：账号分组 / 代理分组 / 设备分组的增删改查，以及分组下设备、账号、代理成员的调整。 */
import type { GroupMemberKind } from './GroupMemberDrawer.vue';

import { onMounted, reactive, ref } from 'vue';

import { ArrowDown } from '@element-plus/icons-vue';
import { ElMessage, ElMessageBox } from 'element-plus';

import {
  deletePlatformSuiteApi,
  getPlatformSuiteDetailApi,
  getPlatformSuitePageApi,
  updatePlatformSuiteApi,
} from '#/api/core/platform-system';

import GroupMemberDrawer from './GroupMemberDrawer.vue';

const query = reactive({ suiteName: '' });
const pager = reactive({ current: 1, size: 20, total: 0 });
const rows = ref<any[]>([]);
const loading = ref(false);
const checked = ref<any[]>([]);

async function load() {
  loading.value = true;
  try {
    const r: any = await getPlatformSuitePageApi({
      current: pager.current,
      size: pager.size,
      suiteName: query.suiteName.trim() || undefined,
    });
    rows.value = Array.isArray(r?.data?.records) ? r.data.records : [];
    pager.total = Number(r?.data?.total ?? 0);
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
  query.suiteName = '';
  search();
}

const isProduct = (row: any) => row?.suiteType === 'PRODUCT';

// ───── 新增 / 编辑 ─────
const formVisible = ref(false);
const formRef = ref<any>();
const saving = ref(false);
const form = reactive<{
  suiteDesc: string;
  suiteId: string;
  suiteName: string;
  suiteOrgs: any[];
}>({
  suiteDesc: '',
  suiteId: '',
  suiteName: '',
  suiteOrgs: [],
});
const rules = {
  suiteName: [
    { message: '请输入分组名称', required: true, trigger: 'blur' },
    { max: 50, message: '分组名称长度不能超过50个字符', trigger: 'blur' },
  ],
};

function openAdd() {
  Object.assign(form, {
    suiteDesc: '',
    suiteId: '',
    suiteName: '',
    suiteOrgs: [],
  });
  formVisible.value = true;
}
async function openEdit(row: any) {
  try {
    const r: any = await getPlatformSuiteDetailApi(row.id);
    const d = r?.data ?? {};
    Object.assign(form, {
      suiteDesc: d.suiteDesc ?? row.suiteDesc ?? '',
      suiteId: String(row.id),
      suiteName: d.suiteName ?? row.suiteName ?? '',
      suiteOrgs: Array.isArray(d.suiteOrgs) ? d.suiteOrgs : [],
    });
    formVisible.value = true;
  } catch {
    // 错误已提示
  }
}
async function submitForm() {
  if (
    !(await formRef.value
      ?.validate()
      .then(() => true)
      .catch(() => false))
  ) {
    return;
  }
  saving.value = true;
  try {
    // /suite/update 会整体替换设备成员，所以编辑时要把原有设备成员带回去
    await updatePlatformSuiteApi({
      mobiles: form.suiteOrgs.map((o: any) => ({
        deviceAliases: o.deviceAliases,
        deviceCategory: o.deviceCategory,
        deviceId: o.deviceId,
        deviceIdx: o.deviceIdx,
        deviceIp: o.deviceIp,
        deviceStatus: o.deviceStatus,
      })),
      suiteDesc: form.suiteDesc,
      suiteId: form.suiteId || undefined,
      suiteName: form.suiteName.trim(),
    });
    ElMessage.success('操作成功');
    formVisible.value = false;
    await load();
  } catch {
    // 错误已提示
  } finally {
    saving.value = false;
  }
}

// ───── 删除 ─────
async function removeOne(row: any) {
  try {
    await ElMessageBox.confirm(`确定删除分组：${row.suiteName}？`, '提示', {
      type: 'warning',
    });
  } catch {
    return;
  }
  try {
    await deletePlatformSuiteApi([row.id]);
    ElMessage.success('操作成功');
    await load();
  } catch {
    // 错误已提示
  }
}
async function removeBatch() {
  if (checked.value.length === 0) {
    ElMessage.warning('请先选择要删除的分组');
    return;
  }
  try {
    await ElMessageBox.confirm('确定批量删除所选分组？', '提示', {
      type: 'warning',
    });
  } catch {
    return;
  }
  try {
    await deletePlatformSuiteApi(checked.value.map((r) => r.id));
    ElMessage.success('操作成功');
    await load();
  } catch {
    // 错误已提示
  }
}

// ───── 详情抽屉 ─────
const drawerVisible = ref(false);
const drawerKind = ref<GroupMemberKind>('device');
const drawerDetail = ref<null | Record<string, any>>(null);
async function openDetail(kind: GroupMemberKind, row: any) {
  try {
    const r: any = await getPlatformSuiteDetailApi(row.id);
    const d = r?.data ?? {};
    drawerDetail.value = {
      ...d,
      id: d.id ?? row.id,
      suiteDesc: d.suiteDesc ?? row.suiteDesc,
      suiteName: d.suiteName ?? row.suiteName,
    };
    drawerKind.value = kind;
    drawerVisible.value = true;
  } catch {
    // 错误已提示
  }
}

onMounted(load);
</script>

<template>
  <div>
    <el-form inline @submit.prevent="search">
      <el-form-item label="分组名称">
        <el-input
          v-model="query.suiteName"
          clearable
          placeholder="请输入"
          @keyup.enter="search"
        />
      </el-form-item>
      <el-form-item>
        <el-button type="primary" @click="search">查询</el-button>
        <el-button @click="reset">重置</el-button>
      </el-form-item>
    </el-form>
    <div class="gm-actions">
      <el-button type="primary" @click="openAdd">新增分组</el-button>
      <el-button plain type="danger" @click="removeBatch">批量删除</el-button>
    </div>

    <el-table
      v-loading="loading"
      border
      :data="rows"
      row-key="id"
      @selection-change="(s: any[]) => (checked = s)"
    >
      <el-table-column
        align="center"
        type="selection"
        width="50"
        :selectable="(r: any) => !isProduct(r)"
      />
      <el-table-column
        align="center"
        label="分组ID"
        min-width="110"
        prop="id"
      />
      <el-table-column label="创建人" min-width="120" prop="createUserName" />
      <el-table-column
        label="分组名称"
        min-width="160"
        prop="suiteName"
        show-overflow-tooltip
      />
      <el-table-column
        align="center"
        label="设备数"
        prop="amount"
        width="100"
      />
      <el-table-column
        align="center"
        label="账号数"
        prop="accAmount"
        width="100"
      />
      <el-table-column
        align="center"
        label="代理数"
        prop="proxyAmount"
        width="100"
      />
      <el-table-column label="分组描述" min-width="200" show-overflow-tooltip>
        <template #default="{ row }">
          {{
            row.suiteDesc && String(row.suiteDesc).trim() ? row.suiteDesc : '—'
          }}
        </template>
      </el-table-column>
      <el-table-column label="创建日期" min-width="170" prop="createTime" />
      <el-table-column align="center" fixed="right" label="操作" width="230">
        <template #default="{ row }">
          <template v-if="!isProduct(row)">
            <el-button link type="primary" @click="openEdit(row)">
              编辑
            </el-button>
            <el-button link type="danger" @click="removeOne(row)">
              删除
            </el-button>
          </template>
          <el-dropdown
            v-if="row.amount || row.accAmount || row.proxyAmount"
            trigger="click"
          >
            <el-button link type="primary">
              详情<el-icon class="el-icon--right"><ArrowDown /></el-icon>
            </el-button>
            <template #dropdown>
              <el-dropdown-menu>
                <el-dropdown-item
                  v-if="row.amount"
                  @click="openDetail('device', row)"
                >
                  设备详情
                </el-dropdown-item>
                <el-dropdown-item
                  v-if="row.accAmount"
                  @click="openDetail('account', row)"
                >
                  账号详情
                </el-dropdown-item>
                <el-dropdown-item
                  v-if="row.proxyAmount"
                  @click="openDetail('proxy', row)"
                >
                  代理详情
                </el-dropdown-item>
              </el-dropdown-menu>
            </template>
          </el-dropdown>
          <el-button v-else disabled link>详情</el-button>
        </template>
      </el-table-column>
    </el-table>
    <div class="gm-pager">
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
      v-model="formVisible"
      destroy-on-close
      :title="form.suiteId ? '编辑分组' : '新增分组'"
      width="560px"
    >
      <el-form ref="formRef" label-width="100px" :model="form" :rules="rules">
        <el-form-item label="分组名称" prop="suiteName">
          <el-input
            v-model="form.suiteName"
            maxlength="50"
            placeholder="请输入分组名称"
          />
        </el-form-item>
        <el-form-item label="分组描述" prop="suiteDesc">
          <el-input
            v-model="form.suiteDesc"
            maxlength="200"
            :rows="4"
            show-word-limit
            type="textarea"
          />
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="formVisible = false">取消</el-button>
        <el-button :loading="saving" type="primary" @click="submitForm">
          确定
        </el-button>
      </template>
    </el-dialog>

    <GroupMemberDrawer
      v-model:visible="drawerVisible"
      :detail="drawerDetail"
      :kind="drawerKind"
      @success="load"
    />
  </div>
</template>

<style scoped>
.gm-actions {
  margin-bottom: 10px;
}
.gm-pager {
  display: flex;
  justify-content: flex-end;
  margin-top: 12px;
}
</style>

<script lang="ts" setup>
import type { Opt } from './util';

/** 新增 / 编辑账号：编辑时先查详情，再用 /asset/add/account（带 id）保存。 */
import { reactive, ref } from 'vue';

import { ElMessage } from 'element-plus';

import { addAssetAccountApi, getAssetAccountDetailApi } from '#/api';

const emit = defineEmits<{ success: [] }>();

const visible = ref(false);
const loading = ref(false);
const submitting = ref(false);
const mode = ref<'create' | 'edit'>('create');
const formRef = ref();
const platforms = ref<Array<{ applicationName: string; id: string }>>([]);
const groups = ref<any[]>([]);
const riskOptions = ref<Opt[]>([]);
const loginOptions = ref<Opt[]>([]);

const blank = () => ({
  accountPasswd: '',
  appAccount: '',
  appId: '' as string,
  appName: '',
  emailAddr: '',
  emailPasswd: '',
  id: undefined as string | undefined,
  loginStatus: '' as string,
  nickName: '',
  remark: '',
  riskLevel: '' as string,
  suiteDesc: '',
  suiteId: '' as string,
  suiteName: '',
  twiceCheck: '',
});
const form = reactive(blank());

const rules = {
  accountPasswd: [
    { message: '请输入账号密码', required: true, trigger: 'blur' },
  ],
  appAccount: [{ message: '请输入用户账号', required: true, trigger: 'blur' }],
  appId: [{ message: '请选择应用', required: true, trigger: 'change' }],
  emailAddr: [{ message: '请输入邮箱', required: true, trigger: 'blur' }],
  riskLevel: [{ message: '请选择风险等级', required: true, trigger: 'change' }],
};

async function open(opts: {
  accountId?: string;
  defaultAppId?: string;
  groups: any[];
  loginOptions: Opt[];
  mode: 'create' | 'edit';
  platforms: any[];
  riskOptions: Opt[];
}) {
  mode.value = opts.mode;
  groups.value = opts.groups;
  platforms.value = opts.platforms;
  riskOptions.value = opts.riskOptions;
  loginOptions.value = opts.loginOptions;
  Object.assign(form, blank());
  visible.value = true;
  if (opts.mode === 'edit') {
    loading.value = true;
    try {
      const res: any = await getAssetAccountDetailApi(opts.accountId || '');
      const c = res?.data ?? {};
      Object.assign(form, blank(), {
        accountPasswd: c.accountPasswd ?? '',
        appAccount: c.appAccount ?? '',
        appId: c.appId ?? '',
        appName: c.appName ?? '',
        emailAddr: c.emailAddr ?? '',
        emailPasswd: c.emailPasswd ?? '',
        id: c.id,
        loginStatus: c.loginStatus ?? '',
        nickName: c.nickName ?? '',
        remark: c.remark ?? '',
        riskLevel: c.riskLevel ?? '',
        suiteDesc: c.suiteDesc ?? '',
        suiteId: c.suiteId ?? '',
        suiteName: c.suiteName ?? '',
        twiceCheck: c.twiceCheck ?? '',
      });
    } catch {
      ElMessage.error('获取账号详情失败');
      visible.value = false;
    } finally {
      loading.value = false;
    }
  } else {
    form.appId = opts.defaultAppId || '';
  }
}

function onGroupChange(id: string) {
  const g = groups.value.find((x) => x.id === id);
  form.suiteName = g?.suiteName || '';
  form.suiteDesc = g?.suiteDesc || '';
}

async function submit() {
  await formRef.value?.validate();
  submitting.value = true;
  try {
    const app = platforms.value.find((p) => p.id === form.appId);
    const body: Record<string, any> = {
      ...form,
      appName: app?.applicationName || form.appName,
    };
    for (const k of Object.keys(body)) {
      if (body[k] === '' || body[k] === undefined) delete body[k];
    }
    await addAssetAccountApi(body);
    ElMessage.success(mode.value === 'edit' ? '编辑账号成功' : '新增账号成功');
    visible.value = false;
    emit('success');
  } finally {
    submitting.value = false;
  }
}

defineExpose({ open });
</script>

<template>
  <el-dialog
    v-model="visible"
    :title="mode === 'edit' ? '编辑账号' : '新增账号'"
    width="700px"
    :close-on-click-modal="false"
    destroy-on-close
  >
    <el-form
      ref="formRef"
      v-loading="loading"
      :model="form"
      :rules="rules"
      label-width="130px"
    >
      <el-form-item label="应用名称" prop="appId">
        <el-select
          v-model="form.appId"
          :disabled="mode === 'edit'"
          filterable
          clearable
          placeholder="请选择应用"
          style="width: 100%"
        >
          <el-option
            v-for="p in platforms"
            :key="p.id"
            :label="p.applicationName || p.id"
            :value="p.id"
          />
        </el-select>
      </el-form-item>
      <el-form-item label="用户昵称">
        <el-input
          v-model="form.nickName"
          maxlength="50"
          clearable
          placeholder="请输入用户昵称"
        />
      </el-form-item>
      <el-form-item label="用户账号" prop="appAccount">
        <el-input
          v-model="form.appAccount"
          :disabled="mode === 'edit'"
          maxlength="50"
          clearable
          placeholder="请输入用户账号"
        />
      </el-form-item>
      <el-form-item label="账号密码" prop="accountPasswd">
        <el-input
          v-model="form.accountPasswd"
          type="password"
          show-password
          maxlength="20"
          clearable
          placeholder="请输入账号密码"
        />
      </el-form-item>
      <el-form-item label="邮箱" prop="emailAddr">
        <el-input
          v-model="form.emailAddr"
          maxlength="50"
          clearable
          placeholder="请输入邮箱"
        />
      </el-form-item>
      <el-form-item label="邮箱密码">
        <el-input
          v-model="form.emailPasswd"
          maxlength="20"
          clearable
          placeholder="请输入邮箱密码"
        />
      </el-form-item>
      <el-form-item label="二次验证">
        <el-input
          v-model="form.twiceCheck"
          maxlength="80"
          clearable
          placeholder="请输入二次验证"
        />
      </el-form-item>
      <el-form-item label="风险等级" prop="riskLevel">
        <el-select
          v-model="form.riskLevel"
          clearable
          placeholder="请选择风险等级"
          style="width: 100%"
        >
          <el-option
            v-for="o in riskOptions"
            :key="o.value"
            :label="o.label"
            :value="o.value"
          />
        </el-select>
      </el-form-item>
      <el-form-item label="登录状态">
        <el-select
          v-model="form.loginStatus"
          clearable
          placeholder="请选择登录状态"
          style="width: 100%"
        >
          <el-option
            v-for="o in loginOptions"
            :key="o.value"
            :label="o.label"
            :value="o.value"
          />
        </el-select>
      </el-form-item>
      <el-form-item label="备注(非必填)">
        <el-input
          v-model="form.remark"
          type="textarea"
          :rows="3"
          maxlength="50"
          show-word-limit
          placeholder="请输入备注"
        />
      </el-form-item>
      <el-form-item label="账号分组">
        <el-select
          v-model="form.suiteId"
          filterable
          clearable
          placeholder="请选择账号分组"
          style="width: 100%"
          @change="onGroupChange"
        >
          <el-option
            v-for="g in groups"
            :key="g.id"
            :label="g.suiteName"
            :value="g.id"
          />
        </el-select>
      </el-form-item>
    </el-form>
    <template #footer>
      <el-button @click="visible = false">取消</el-button>
      <el-button type="primary" :loading="submitting" @click="submit">
        确定
      </el-button>
    </template>
  </el-dialog>
</template>

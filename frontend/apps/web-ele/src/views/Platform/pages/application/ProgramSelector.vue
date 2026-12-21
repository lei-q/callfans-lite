<script lang="ts" setup>
/**
 * 应用功能（脚本）列表：每个功能对应一个动态表单（脚本 + 调度引擎 + 表单配置）。
 * 点「+」新增、点功能卡片上的编辑图标修改；功能先单独保存成动态表单，再随应用一起提交其 id。
 */
import { computed, onMounted, reactive, ref } from 'vue';

import { Delete, Edit, Plus } from '@element-plus/icons-vue';
import { ElMessage } from 'element-plus';

import {
  getPlatformDynamicFormApi,
  getPlatformScriptListApi,
  savePlatformDynamicFormApi,
} from '#/api/core/platform-system';
import { formatProcessUrl } from '#/utils/asset-url';

import { fetchEnumOptions, type EnumOption } from '../asset/enum-options';
import FormDesigner from './FormDesigner.vue';
import LogoUpload from './LogoUpload.vue';

export interface ProgramDetail {
  extendedColumn?: any[];
  form?: any[];
  formTemplate?: any[];
  bizTypes?: string[];
  id?: number | string;
  logoPath?: string;
  priority?: number | string;
  programCategory?: string;
  programName?: string;
  schedulingEngine?: string;
  scriptId?: number | string;
  systemConfig?: number;
}

const props = defineProps<{ modelValue: ProgramDetail[] }>();
const emit = defineEmits<{
  change: [];
  'update:modelValue': [value: ProgramDetail[]];
}>();

const CATEGORIES = [
  { label: '养号', value: 'YH' },
  { label: '发帖', value: 'FT' },
  { label: '评论', value: 'PL' },
  { label: '点赞', value: 'LIKE' },
  { label: '关注', value: 'FOLLOW' },
  { label: '采集', value: 'COLLECT' },
  { label: '离场', value: 'LC' },
  { label: '直播水位', value: 'SW' },
  { label: '直播入场', value: 'RC' },
  { label: '直播线索转化', value: 'CLUE' },
];
const ENGINES = [
  { label: 'RPA', value: 'RPA' },
  { label: '无障碍', value: 'BARRIER_FREE' },
];
/** 执行优先级：与后端 ScriptPriorityEnum 保持一致（高=1 / 中=4 / 低=7，数值越小越优先） */
const PRIORITIES = [
  { label: '高', value: '1' },
  { label: '中', value: '4' },
  { label: '低', value: '7' },
];
/** 系统默认添加、不允许删除的功能 */
const SYSTEM_NAMES = new Set(['信息修改', '信息同步']);

const BIZ_TYPES_FALLBACK: EnumOption[] = [
  { label: '日常任务', value: 'DAILY_TASK' },
  { label: '直播间运营', value: 'LIVE_ROOM_OPERATION' },
  { label: '口碑维护', value: 'WORD_OF_MOUTH_MAINTENANCE' },
];
const bizTypeOptions = ref<EnumOption[]>(BIZ_TYPES_FALLBACK);
const scripts = ref<Array<{ id: number | string; name: string }>>([]);
const scriptsLoading = ref(false);
async function loadBizTypeOptions() {
  bizTypeOptions.value = await fetchEnumOptions('PROJECT_BUSINESS', BIZ_TYPES_FALLBACK);
}
async function loadScripts() {
  if (scriptsLoading.value) return;
  scriptsLoading.value = true;
  try {
    const r: any = await getPlatformScriptListApi();
    scripts.value = Array.isArray(r?.data) ? r.data : [];
  } catch {
    scripts.value = [];
  } finally {
    scriptsLoading.value = false;
  }
}
onMounted(() => {
  void loadScripts();
  void loadBizTypeOptions();
});

const list = computed(() => props.modelValue || []);
const canRemove = (p: ProgramDetail) =>
  !!p.programName && !SYSTEM_NAMES.has(String(p.programName).trim());

const drawerVisible = ref(false);
const saving = ref(false);
const formRef = ref<any>();
interface ProgramForm {
  bizTypes: string[];
  editingId: number | string;
  extendedColumn: any[];
  form: any[];
  formTemplate: any[];
  id: number | string;
  logoPath: string;
  priority: string;
  programCategory: string;
  programName: string;
  schedulingEngine: string;
  scriptId: number | string;
}
const form = reactive<ProgramForm>({
  bizTypes: [],
  editingId: '',
  extendedColumn: [],
  form: [],
  formTemplate: [],
  id: '',
  logoPath: '',
  priority: '4',
  programCategory: '',
  programName: '',
  schedulingEngine: '',
  scriptId: '',
});
const rules = {
  bizTypes: [{ message: '请选择业务场景', required: true, trigger: 'change' }],
  programName: [{ message: '请输入功能名称', required: true, trigger: 'blur' }],
  priority: [{ message: '请选择执行优先级', required: true, trigger: 'change' }],
  schedulingEngine: [
    { message: '请选择调度引擎', required: true, trigger: 'change' },
  ],
  scriptId: [{ message: '请选择脚本', required: true, trigger: 'change' }],
};

function resetForm() {
  Object.assign(form, {
    bizTypes: [],
    editingId: '',
    extendedColumn: [],
    form: [],
    formTemplate: [],
    id: '',
    logoPath: '',
    priority: '4',
    programCategory: '',
    programName: '',
    schedulingEngine: '',
    scriptId: '',
  });
}

async function openDrawer(p?: ProgramDetail) {
  await loadScripts();
  resetForm();
  if (p?.id !== undefined && p?.id !== null && p.id !== '') {
    let d: any = {};
    try {
      const r: any = await getPlatformDynamicFormApi(p.id);
      d = r?.data ?? {};
    } catch {
      d = {};
    }
    Object.assign(form, {
      bizTypes:
        Array.isArray(d.bizTypes) && d.bizTypes.length > 0
          ? [...d.bizTypes]
          : Array.isArray(p.bizTypes) && p.bizTypes.length > 0
            ? [...p.bizTypes]
            : ['DAILY_TASK'],
      editingId: p.id,
      extendedColumn: Array.isArray(d.extendedColumn)
        ? d.extendedColumn
        : (p.extendedColumn ?? []),
      form: Array.isArray(d.form) ? d.form : (p.form ?? []),
      formTemplate: Array.isArray(d.formTemplate)
        ? d.formTemplate
        : (p.formTemplate ?? []),
      id: d.id ?? p.id,
      logoPath: d.logoPath ?? p.logoPath ?? '',
      priority: String(d.priority ?? p.priority ?? '4'),
      programCategory: d.programCategory ?? p.programCategory ?? '',
      programName: d.programName ?? p.programName ?? '',
      schedulingEngine: d.schedulingEngine ?? p.schedulingEngine ?? '',
      scriptId:
        d.scriptId === undefined || d.scriptId === null
          ? (p.scriptId ?? '')
          : String(d.scriptId),
    });
  }
  drawerVisible.value = true;
}

function onScriptChange(id: number | string) {
  const s = scripts.value.find((x) => String(x.id) === String(id));
  if (s && !form.programName) form.programName = s.name;
}

async function confirm() {
  if (
    !(await formRef.value
      ?.validate()
      .then(() => true)
      .catch(() => false))
  )
    return;
  saving.value = true;
  try {
    const r: any = await savePlatformDynamicFormApi({
      bizTypes: form.bizTypes || [],
      extendedColumn: form.extendedColumn || [],
      form: form.form || [],
      formTemplate: form.formTemplate || [],
      id: form.id || undefined,
      logoPath: form.logoPath,
      priority: Number(form.priority || 4),
      programCategory: form.programCategory || undefined,
      programName: form.programName,
      schedulingEngine: form.schedulingEngine,
      scriptId: String(form.scriptId),
    });
    const id = r?.data?.id ?? form.id;
    if (!id) {
      ElMessage.error('功能保存失败');
      return;
    }
    const detail: ProgramDetail = {
      bizTypes: [...(form.bizTypes || [])],
      extendedColumn: form.extendedColumn || [],
      form: form.form || [],
      formTemplate: form.formTemplate || [],
      id: String(id),
      logoPath: form.logoPath,
      priority: Number(form.priority || 4),
      programCategory: form.programCategory,
      programName: form.programName,
      schedulingEngine: form.schedulingEngine,
      scriptId: String(form.scriptId),
      systemConfig:
        list.value.find((x) => String(x.id) === String(form.editingId))
          ?.systemConfig ?? 0,
    };
    const next = [...list.value];
    const idx = next.findIndex(
      (x) => String(x.id) === String(form.editingId || id),
    );
    if (idx === -1) next.push(detail);
    else next[idx] = detail;
    emit('update:modelValue', next);
    emit('change');
    drawerVisible.value = false;
  } catch {
    // 业务错误已由请求拦截器提示
  } finally {
    saving.value = false;
  }
}

function remove(p: ProgramDetail) {
  if (!canRemove(p)) return;
  emit(
    'update:modelValue',
    list.value.filter((x) => String(x.id) !== String(p.id)),
  );
  emit('change');
}
</script>

<template>
  <div class="ps">
    <el-tooltip
      v-for="p in list"
      :key="String(p.id)"
      :content="p.programName"
      placement="top"
    >
      <div class="ps-item">
        <el-avatar
          :size="28"
          :src="p.logoPath ? formatProcessUrl(p.logoPath) : undefined"
        >
          {{ (p.programName || '?').slice(0, 1) }}
        </el-avatar>
        <div class="ps-name">{{ p.programName }}</div>
        <div class="ps-ops">
          <el-icon class="ps-icon" @click.stop="openDrawer(p)">
            <Edit />
          </el-icon>
          <el-icon v-if="canRemove(p)" class="ps-icon" @click.stop="remove(p)">
            <Delete />
          </el-icon>
        </div>
      </div>
    </el-tooltip>
    <div class="ps-item ps-add" @click="openDrawer()">
      <el-icon><Plus /></el-icon>
    </div>

    <el-drawer
      v-model="drawerVisible"
      append-to-body
      destroy-on-close
      size="75%"
      :title="form.editingId ? '编辑应用功能' : '新增应用功能'"
    >
      <el-form ref="formRef" label-width="110px" :model="form" :rules="rules">
        <el-form-item label="功能名称" prop="programName">
          <el-input
            v-model="form.programName"
            maxlength="20"
            placeholder="请输入功能名称"
            show-word-limit
          />
        </el-form-item>
        <el-form-item label="功能图标">
          <LogoUpload v-model="form.logoPath" />
        </el-form-item>
        <el-form-item label="功能类别">
          <el-select
            v-model="form.programCategory"
            clearable
            placeholder="请选择功能类别"
            style="width: 100%"
          >
            <el-option
              v-for="c in CATEGORIES"
              :key="c.value"
              :label="c.label"
              :value="c.value"
            />
          </el-select>
        </el-form-item>
        <el-form-item label="业务场景" prop="bizTypes">
          <el-select
            v-model="form.bizTypes"
            clearable
            filterable
            multiple
            :collapse-tags="false"
            placeholder="请选择业务场景"
            style="width: 100%"
          >
            <el-option
              v-for="b in bizTypeOptions"
              :key="b.value"
              :label="b.label"
              :value="b.value"
            />
          </el-select>
        </el-form-item>
        <el-form-item label="执行优先级" prop="priority">
          <el-select
            v-model="form.priority"
            placeholder="请选择执行优先级"
            style="width: 100%"
          >
            <el-option
              v-for="p in PRIORITIES"
              :key="p.value"
              :label="p.label"
              :value="p.value"
            />
          </el-select>
        </el-form-item>
        <el-form-item label="调度引擎" prop="schedulingEngine">
          <el-select
            v-model="form.schedulingEngine"
            placeholder="请选择调度引擎"
            style="width: 100%"
          >
            <el-option
              v-for="e in ENGINES"
              :key="e.value"
              :label="e.label"
              :value="e.value"
            />
          </el-select>
        </el-form-item>
        <el-form-item label="脚本" prop="scriptId">
          <el-select
            v-model="form.scriptId"
            filterable
            :loading="scriptsLoading"
            placeholder="请选择脚本"
            style="width: 100%"
            @change="onScriptChange"
          >
            <el-option
              v-for="s in scripts"
              :key="String(s.id)"
              :label="s.name"
              :value="String(s.id)"
            />
          </el-select>
        </el-form-item>
        <el-form-item label="表单配置">
          <FormDesigner
            v-model="form.form"
            v-model:ext-columns="form.extendedColumn"
            v-model:form-template="form.formTemplate"
            style="width: 100%"
          />
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="drawerVisible = false">取消</el-button>
        <el-button :loading="saving" type="primary" @click="confirm">
          确定
        </el-button>
      </template>
    </el-drawer>
  </div>
</template>

<style scoped>
.ps {
  display: flex;
  flex-wrap: wrap;
  gap: 8px;
}
.ps-item {
  position: relative;
  display: flex;
  gap: 6px;
  align-items: center;
  padding: 4px 8px;
  border: 1px solid var(--el-border-color);
  border-radius: 6px;
}
.ps-name {
  max-width: 100px;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}
.ps-ops {
  display: flex;
  gap: 4px;
}
.ps-icon {
  color: var(--el-text-color-secondary);
  cursor: pointer;
}
.ps-icon:hover {
  color: var(--el-color-primary);
}
.ps-add {
  justify-content: center;
  min-width: 44px;
  min-height: 36px;
  cursor: pointer;
  border-style: dashed;
}
</style>

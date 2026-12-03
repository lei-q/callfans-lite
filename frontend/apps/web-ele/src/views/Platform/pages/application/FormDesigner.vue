<script lang="ts" setup>
/**
 * 应用功能的表单配置：表单设计 / 表单 JSON / 扩展列 / 数据模板。
 * 表单字段同时会出现在扩展列里（带 currentId 的那些）；扩展列还可以从表格字段里挑选追加。
 */
import { computed, onMounted, reactive, ref, watch } from 'vue';

import { ElMessage, ElMessageBox } from 'element-plus';

import { getPlatformDynamicFormColumnTableApi } from '#/api/core/platform-system';

const props = defineProps<{
  extColumns: any[];
  formTemplate: any[];
  modelValue: any[];
}>();
const emit = defineEmits<{
  'update:extColumns': [value: any[]];
  'update:formTemplate': [value: any[]];
  'update:modelValue': [value: any[]];
}>();

const tab = ref('form');
const fields = computed<any[]>({
  get: () => (Array.isArray(props.modelValue) ? props.modelValue : []),
  set: (v) => emit('update:modelValue', Array.isArray(v) ? v : []),
});
const ext = computed<any[]>({
  get: () => (Array.isArray(props.extColumns) ? props.extColumns : []),
  set: (v) => emit('update:extColumns', Array.isArray(v) ? v : []),
});
const tpl = computed<any[]>({
  get: () => (Array.isArray(props.formTemplate) ? props.formTemplate : []),
  set: (v) => emit('update:formTemplate', Array.isArray(v) ? v : []),
});

const TYPES = [
  { label: '输入框', value: 'input' },
  { label: '多行文本', value: 'textarea' },
  { label: '数字', value: 'inputNumber' },
  { label: '可变数字', value: 'variableNumber' },
  { label: '下拉选择', value: 'select' },
  { label: '日期', value: 'date' },
  { label: '上传图片', value: 'uploadImg' },
  { label: '上传视频', value: 'uploadVideo' },
  { label: '上传文件', value: 'uploadFile' },
];
const typeLabel = (t: string) =>
  TYPES.find((x) => x.value === t)?.label || t || '输入框';
const isNumber = (t: string) => t === 'inputNumber' || t === 'variableNumber';
const isUpload = (t: string) =>
  ['uploadFile', 'uploadImg', 'uploadVideo'].includes(t);

const newId = () =>
  `${Date.now()}-${String(Math.floor(Math.random() * 1_000_000)).padStart(6, '0')}`;

function hasDuplicate(list: any[], item: any, ignoreCurrentId?: string) {
  return list.some((x) => {
    if (ignoreCurrentId && x.currentId === ignoreCurrentId) return false;
    return x.prop === item.prop || x.label === item.label;
  });
}

// ───── 表单设计 ─────
const editVisible = ref(false);
const editing = reactive<Record<string, any>>({});
const optionsText = ref('');

function openEdit(row?: any) {
  for (const k of Object.keys(editing)) delete editing[k];
  Object.assign(
    editing,
    row ? { ...row } : { label: '', prop: '', required: false, type: 'input' },
  );
  optionsText.value = Array.isArray(editing.options)
    ? editing.options
        .map(
          (o: any) =>
            `${o?.[editing.valueKey || 'name'] ?? ''},${o?.[editing.labelKey || 'content'] ?? ''}`,
        )
        .join('\n')
    : '';
  editVisible.value = true;
}

function saveField() {
  const item: Record<string, any> = { ...editing };
  item.label = String(item.label ?? '').trim();
  item.prop = String(item.prop ?? '').trim();
  if (!item.label || !item.prop) {
    ElMessage.warning('请填写字段名称和字段标识');
    return;
  }
  if (item.type === 'select') {
    item.labelKey = item.labelKey || 'content';
    item.valueKey = item.valueKey || 'name';
    item.options = optionsText.value
      .split('\n')
      .map((l) => l.trim())
      .filter(Boolean)
      .map((l) => {
        const i = l.indexOf(',');
        const value = i === -1 ? l : l.slice(0, i).trim();
        const label = i === -1 ? l : l.slice(i + 1).trim();
        return { [item.labelKey]: label || value, [item.valueKey]: value };
      });
  }
  item.status = 'enable';
  const list = [...fields.value];
  const extList = [...ext.value];
  if (item.currentId) {
    if (hasDuplicate(list, item, item.currentId)) {
      ElMessage.warning('字段名称或字段标识重复');
      return;
    }
    const i = list.findIndex((x) => x.currentId === item.currentId);
    if (i === -1) list.push(item);
    else list[i] = item;
    const j = extList.findIndex((x) => x.currentId === item.currentId);
    if (j === -1) extList.push(item);
    else extList[j] = item;
  } else {
    if (hasDuplicate(list, item)) {
      ElMessage.warning('字段名称或字段标识重复');
      return;
    }
    item.currentId = newId();
    list.push(item);
    extList.push(item);
  }
  fields.value = list;
  ext.value = extList;
  editVisible.value = false;
}

function removeField(row: any) {
  fields.value = fields.value.filter((x) => x.prop !== row.prop);
  ext.value = ext.value.filter((x) => x.prop !== row.prop);
}

function moveField(index: number, delta: number) {
  const list = [...fields.value];
  const target = index + delta;
  if (target < 0 || target >= list.length) return;
  const [it] = list.splice(index, 1);
  list.splice(target, 0, it);
  fields.value = list;
  // 扩展列里表单字段的顺序跟着变
  const byProp = new Map(ext.value.map((x) => [String(x.prop), x]));
  const ordered = list.map((x) => byProp.get(String(x.prop))).filter(Boolean);
  if (ordered.length === list.length) {
    ext.value = [...ordered, ...ext.value.filter((x) => !x.currentId)];
  }
}

// ───── JSON ─────
const jsonText = ref('');
const jsonError = ref('');
function loadJson() {
  jsonText.value =
    fields.value.length > 0 ? JSON.stringify(fields.value, null, 2) : '';
  jsonError.value = '';
}
function formatJson() {
  try {
    if (jsonText.value.trim())
      jsonText.value = JSON.stringify(JSON.parse(jsonText.value), null, 2);
    jsonError.value = '';
  } catch (error: any) {
    jsonError.value = String(error?.message || error);
  }
}
function saveJson() {
  try {
    if (!jsonText.value.trim()) {
      fields.value = [];
      ext.value = ext.value.filter((x) => !x.currentId);
      ElMessage.success('保存成功');
      return;
    }
    const arr = JSON.parse(jsonText.value);
    if (!Array.isArray(arr)) {
      ElMessage.error('JSON 必须是数组');
      return;
    }
    const next = arr.map((o: any) => ({ ...o, currentId: newId() }));
    const props_ = new Set<string>();
    const labels = new Set<string>();
    for (const o of next) {
      if (
        o.prop !== undefined &&
        o.prop !== null &&
        props_.has(String(o.prop))
      ) {
        ElMessage.error(`保存失败：字段标识重复：${o.prop}`);
        return;
      }
      if (
        o.label !== undefined &&
        o.label !== null &&
        labels.has(String(o.label))
      ) {
        ElMessage.error(`保存失败：字段名称重复：${o.label}`);
        return;
      }
      props_.add(String(o.prop));
      labels.add(String(o.label));
    }
    fields.value = next;
    ext.value = [...next, ...ext.value.filter((x) => !x.currentId)];
    jsonError.value = '';
    ElMessage.success('保存成功');
  } catch (error: any) {
    jsonError.value = String(error?.message || error);
    ElMessage.error('JSON 格式不正确');
  }
}

// ───── 扩展列 ─────
const columnTables = ref<any[]>([]);
const picked = ref<string[]>([]);
async function loadColumnTables() {
  try {
    const r: any = await getPlatformDynamicFormColumnTableApi();
    const data = Array.isArray(r?.data) ? r.data : [];
    columnTables.value = data.map((t: any) => ({
      ...t,
      children: (Array.isArray(t?.children) ? t.children : []).map(
        (c: any) => ({
          ...c,
          children: undefined,
          label: c.comment || c.field,
          prop: c.field,
        }),
      ),
      label: t.tableName,
      prop: t.tableName,
    }));
  } catch {
    columnTables.value = [];
  }
}
function addExt() {
  if (picked.value.length < 2) return;
  const [table, field] = picked.value;
  const t = columnTables.value.find((x) => String(x.prop) === String(table));
  const c = (t?.children || []).find(
    (x: any) => String(x.prop) === String(field),
  );
  if (!c?.prop) {
    ElMessage.warning('请选择有效的字段');
    return;
  }
  if (ext.value.some((x) => String(x.prop) === String(c.prop))) {
    ElMessage.warning('该字段已存在');
    return;
  }
  ext.value = [...ext.value, { ...c, status: 'enable' }];
  picked.value = [];
}
function setExt(index: number, patch: Record<string, any>) {
  const list = [...ext.value];
  list[index] = { ...list[index], ...patch };
  ext.value = list;
}
function extCommand(cmd: string, row: any, index: number) {
  if (cmd === 'del') {
    if (!row.currentId) ext.value = ext.value.filter((_, i) => i !== index);
    return;
  }
  setExt(index, { status: cmd });
}

// ───── 数据模板 ─────
const tplText = ref('');
const tplError = ref('');
function loadTpl() {
  tplText.value =
    tpl.value.length > 0 ? JSON.stringify(tpl.value, null, 2) : '';
  tplError.value = '';
}
function saveTpl() {
  try {
    if (!tplText.value.trim()) {
      tpl.value = [];
      ElMessage.success('保存成功');
      return;
    }
    const arr = JSON.parse(tplText.value);
    if (!Array.isArray(arr)) {
      ElMessage.error('JSON 必须是数组');
      return;
    }
    const names = new Set<string>();
    for (const t of arr) {
      if (t?.templateName && names.has(t.templateName)) {
        ElMessage.error(`模板名称重复：${t.templateName}`);
        return;
      }
      names.add(t?.templateName);
    }
    tpl.value = arr.map((t: any) => ({
      ...t,
      id: t.id || `tpl_${Date.now()}_${Math.random().toString(36).slice(2, 8)}`,
    }));
    tplError.value = '';
    ElMessage.success('保存成功');
  } catch (error: any) {
    tplError.value = String(error?.message || error);
    ElMessage.error('JSON 格式不正确');
  }
}

async function clearConfirm(kind: 'form' | 'tpl') {
  try {
    await ElMessageBox.confirm('确定清空吗？', '提示', { type: 'warning' });
  } catch {
    return;
  }
  if (kind === 'form') {
    fields.value = [];
    ext.value = ext.value.filter((x) => !x.currentId);
  } else {
    tpl.value = [];
  }
}

watch(tab, (t) => {
  if (t === 'formJSON') loadJson();
  if (t === 'data-template') loadTpl();
});
onMounted(loadColumnTables);
</script>

<template>
  <div class="fd">
    <el-tabs v-model="tab">
      <el-tab-pane label="表单设计" name="form" />
      <el-tab-pane label="表单JSON" name="formJSON" />
      <el-tab-pane label="扩展列" name="ext-columns" />
      <el-tab-pane label="数据模板" name="data-template" />
    </el-tabs>

    <div v-if="tab === 'form'">
      <el-table
        border
        :data="fields"
        empty-text="还没有表单字段，点下面的「添加字段」"
        size="small"
      >
        <el-table-column label="字段名称" min-width="120" prop="label" />
        <el-table-column label="字段标识" min-width="120" prop="prop" />
        <el-table-column label="类型" width="110">
          <template #default="{ row }">{{ typeLabel(row.type) }}</template>
        </el-table-column>
        <el-table-column align="center" label="必填" width="70">
          <template #default="{ row }">
            {{ row.required ? '是' : '否' }}
          </template>
        </el-table-column>
        <el-table-column align="center" label="操作" width="220">
          <template #default="{ row, $index }">
            <el-button link type="primary" @click="openEdit(row)">
              编辑
            </el-button>
            <el-button
              link
              :disabled="$index === 0"
              @click="moveField($index, -1)"
            >
              上移
            </el-button>
            <el-button
              link
              :disabled="$index === fields.length - 1"
              @click="moveField($index, 1)"
            >
              下移
            </el-button>
            <el-button link type="danger" @click="removeField(row)">
              删除
            </el-button>
          </template>
        </el-table-column>
      </el-table>
      <div class="fd-actions">
        <el-button type="primary" @click="openEdit()">添加字段</el-button>
        <el-button v-if="fields.length > 0" @click="clearConfirm('form')">
          清空
        </el-button>
      </div>
    </div>

    <div v-else-if="tab === 'formJSON'">
      <el-input
        v-model="jsonText"
        :autosize="{ minRows: 12, maxRows: 24 }"
        type="textarea"
      />
      <div v-if="jsonError" class="fd-error">{{ jsonError }}</div>
      <div class="fd-actions">
        <el-button type="primary" @click="formatJson">格式化</el-button>
        <el-button type="success" @click="saveJson">保存</el-button>
        <span class="fd-tip">保存后表单字段会重新生成，扩展列里的表单字段顺序也会跟着变。</span>
      </div>
    </div>

    <div v-else-if="tab === 'ext-columns'">
      <div class="fd-actions">
        <el-cascader
          v-model="picked"
          clearable
          filterable
          :options="columnTables"
          placeholder="选择要追加的数据字段"
          :props="{ label: 'label', value: 'prop', children: 'children' }"
          style="width: 420px"
        />
        <el-button type="primary" @click="addExt">添加</el-button>
      </div>
      <el-table border :data="ext" empty-text="没有扩展列" size="small">
        <el-table-column label="字段" min-width="140">
          <template #default="{ row }">
            <el-tag>{{ row.prop }}</el-tag>
          </template>
        </el-table-column>
        <el-table-column label="显示名称" min-width="160">
          <template #default="{ row, $index }">
            <span v-if="row.currentId">{{ row.label }}</span>
            <el-input
              v-else
              :model-value="row.label"
              @update:model-value="(v: string) => setExt($index, { label: v })"
            />
          </template>
        </el-table-column>
        <el-table-column align="center" label="状态" width="80">
          <template #default="{ row }">
            {{ row.status === 'disable' ? '停用' : '启用' }}
          </template>
        </el-table-column>
        <el-table-column align="center" label="操作" width="160">
          <template #default="{ row, $index }">
            <el-button
              link
              type="primary"
              @click="
                extCommand(
                  row.status === 'disable' ? 'enable' : 'disable',
                  row,
                  $index,
                )
              "
            >
              {{ row.status === 'disable' ? '启用' : '停用' }}
            </el-button>
            <el-button
              v-if="!row.currentId"
              link
              type="danger"
              @click="extCommand('del', row, $index)"
            >
              删除
            </el-button>
          </template>
        </el-table-column>
      </el-table>
    </div>

    <div v-else>
      <el-input
        v-model="tplText"
        :autosize="{ minRows: 10, maxRows: 22 }"
        placeholder="数据模板（JSON 数组，每项含 templateName 与各字段的取值）"
        type="textarea"
      />
      <div v-if="tplError" class="fd-error">{{ tplError }}</div>
      <div class="fd-actions">
        <el-button type="success" @click="saveTpl">保存</el-button>
        <el-button v-if="tpl.length > 0" @click="clearConfirm('tpl')">
          清空
        </el-button>
        <span class="fd-tip">需要先在「表单设计」里定义字段；模板里的字段键要和字段标识一致。</span>
      </div>
    </div>

    <el-dialog
      v-model="editVisible"
      append-to-body
      :title="editing.currentId ? '编辑字段' : '添加字段'"
      width="620px"
    >
      <el-form label-width="110px">
        <el-form-item label="字段类型">
          <el-select v-model="editing.type" style="width: 100%">
            <el-option
              v-for="t in TYPES"
              :key="t.value"
              :label="t.label"
              :value="t.value"
            />
          </el-select>
        </el-form-item>
        <el-form-item label="字段名称" required>
          <el-input v-model="editing.label" maxlength="50" />
        </el-form-item>
        <el-form-item label="字段标识" required>
          <el-input
            v-model="editing.prop"
            maxlength="50"
            placeholder="与脚本工作流里的参数名保持一致"
          />
        </el-form-item>
        <el-form-item label="必填">
          <el-switch v-model="editing.required" />
        </el-form-item>
        <el-form-item label="提示信息">
          <el-input v-model="editing.controlTip" />
        </el-form-item>
        <el-form-item v-if="!isUpload(editing.type)" label="占位提示">
          <el-input v-model="editing.placeholder" />
        </el-form-item>
        <el-form-item
          v-if="!isUpload(editing.type) && editing.type !== 'select'"
          label="默认值"
        >
          <el-input v-model="editing.defaultValue" />
        </el-form-item>
        <template
          v-if="editing.type === 'input' || editing.type === 'textarea'"
        >
          <el-form-item label="最大长度">
            <el-input-number v-model="editing.maxLength" :min="0" />
          </el-form-item>
        </template>
        <template v-if="editing.type === 'textarea'">
          <el-form-item label="最少行数">
            <el-input-number v-model="editing.minRows" :min="1" />
          </el-form-item>
          <el-form-item label="最多行数">
            <el-input-number v-model="editing.maxRows" :min="1" />
          </el-form-item>
        </template>
        <template v-if="isNumber(editing.type)">
          <el-form-item label="最小值">
            <el-input-number v-model="editing.min" />
          </el-form-item>
          <el-form-item label="最大值">
            <el-input-number v-model="editing.max" />
          </el-form-item>
          <el-form-item label="步长">
            <el-input-number v-model="editing.step" :min="0" />
          </el-form-item>
          <el-form-item label="小数位数">
            <el-input-number v-model="editing.precision" :min="0" />
          </el-form-item>
        </template>
        <template v-if="editing.type === 'select'">
          <el-form-item label="选项">
            <el-input
              v-model="optionsText"
              :rows="5"
              placeholder="每行一个选项：取值,显示文字"
              type="textarea"
            />
          </el-form-item>
          <el-form-item label="默认值">
            <el-input
              v-model="editing.defaultValue"
              placeholder="填选项的取值"
            />
          </el-form-item>
          <el-form-item label="多选">
            <el-switch v-model="editing.multiple" />
          </el-form-item>
        </template>
        <template v-if="isUpload(editing.type)">
          <el-form-item label="文件格式">
            <el-input
              v-model="editing.fileFormat"
              placeholder=".jpg,.jpeg,.png"
            />
          </el-form-item>
          <el-form-item label="大小上限(KB)">
            <el-input-number v-model="editing.maxSize" :min="0" />
          </el-form-item>
          <el-form-item label="拖拽上传">
            <el-switch v-model="editing.drag" />
          </el-form-item>
          <el-form-item label="多文件">
            <el-switch v-model="editing.multiple" />
          </el-form-item>
        </template>
        <template v-if="editing.type === 'date'">
          <el-form-item label="含时间">
            <el-switch v-model="editing.showTime" />
          </el-form-item>
          <el-form-item label="显示格式">
            <el-input v-model="editing.dateFormat" placeholder="YYYY-MM-DD" />
          </el-form-item>
          <el-form-item label="取值格式">
            <el-input v-model="editing.valueFormat" placeholder="YYYY-MM-DD" />
          </el-form-item>
        </template>
      </el-form>
      <template #footer>
        <el-button @click="editVisible = false">取消</el-button>
        <el-button type="primary" @click="saveField">确定</el-button>
      </template>
    </el-dialog>
  </div>
</template>

<style scoped>
.fd-actions {
  display: flex;
  gap: 8px;
  align-items: center;
  margin: 10px 0;
}
.fd-error {
  margin-top: 6px;
  color: var(--el-color-danger);
}
.fd-tip {
  font-size: 12px;
  color: var(--el-text-color-secondary);
}
</style>

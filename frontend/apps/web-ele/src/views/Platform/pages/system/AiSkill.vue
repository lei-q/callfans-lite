<script lang="ts" setup>
/**
 * AI 技能：查看内置/自动学习/用户自定义的排查技能，启停或删除；平台新增接口或菜单时自动学习生成技能。
 */
import type {
  AiSkillDetail,
  AiSkillList,
  AiSkillSummary,
} from '#/api/core/ai-skill';

import { computed, onMounted, reactive, ref } from 'vue';

import { ElMessage, ElMessageBox } from 'element-plus';

import {
  deleteAiSkill,
  getAiSkillDetail,
  learnAiSkills,
  listAiSkills,
  setAiSkillEnabled,
} from '#/api/core/ai-skill';
import { renderMarkdown } from '#/components/AiBot/markdown';

const SOURCE_LABEL: Record<string, string> = {
  auto: '自动学习',
  builtin: '内置',
  user: '用户自定义',
};
const SOURCE_TYPE: Record<string, 'info' | 'primary' | 'success' | 'warning'> = {
  auto: 'success',
  builtin: 'primary',
  user: 'warning',
};

const loading = ref(false);
const learning = ref(false);
const data = ref<AiSkillList | null>(null);
const filters = reactive({
  keyword: '',
  source: '',
  status: '',
});
const detailOpen = ref(false);
const detailLoading = ref(false);
const detail = ref<AiSkillDetail | null>(null);
const toggling = ref<Record<string, boolean>>({});

const skills = computed(() => data.value?.skills ?? []);
const snapshot = computed(() => data.value?.snapshot ?? {});
const visibleSkills = computed(() => {
  const kw = filters.keyword.trim().toLowerCase();
  return skills.value.filter((s) => {
    if (filters.source && s.source !== filters.source) return false;
    if (filters.status === 'enabled' && !s.active) return false;
    if (filters.status === 'disabled' && s.active) return false;
    if (filters.status === 'deprecated' && !s.deprecated) return false;
    if (!kw) return true;
    return [s.name, s.title, s.description, s.module, ...s.keywords, ...s.operations]
      .join(' ')
      .toLowerCase()
      .includes(kw);
  });
});
const overview = computed(() => {
  const list = skills.value;
  return {
    total: list.length,
    builtin: list.filter((s) => s.source === 'builtin').length,
    auto: list.filter((s) => s.source === 'auto').length,
    disabled: list.filter((s) => !s.active).length,
  };
});

function sourceLabel(s?: string) {
  return SOURCE_LABEL[s || ''] || s || '-';
}
function fmtTime(v?: string) {
  return v ? v.replace('T', ' ').slice(0, 19) : '-';
}
function shortHash(v?: string) {
  return v ? v.slice(0, 10) : '-';
}
function statusLabel(s: AiSkillSummary) {
  if (s.deprecated) return '已废弃';
  if (!s.enabled) return '已停用';
  return '启用中';
}
function statusType(s: AiSkillSummary) {
  if (s.deprecated) return 'info';
  if (!s.enabled) return 'warning';
  return 'success';
}

async function load() {
  loading.value = true;
  try {
    data.value = await listAiSkills();
  } catch {
    // 拦截器已提示
  } finally {
    loading.value = false;
  }
}

async function onLearn() {
  if (learning.value) return;
  learning.value = true;
  try {
    const res = await learnAiSkills(false);
    if (res.upToDate) {
      ElMessage.success('平台功能没有变化，技能已是最新');
    } else {
      const extra = res.enriched ? `，模型补充说明 ${res.enriched} 个` : '';
      ElMessage.success(
        `学习完成：新增 ${res.created}，更新 ${res.updated}，停用 ${res.deprecated}${extra}`,
      );
    }
    await load();
  } catch (error: any) {
    ElMessage.error(
      error?.response?.data?.msg || error?.message || '学习平台新功能失败',
    );
  } finally {
    learning.value = false;
  }
}

async function openDetail(row: AiSkillSummary) {
  detailOpen.value = true;
  detailLoading.value = true;
  detail.value = null;
  try {
    detail.value = await getAiSkillDetail(row.name);
  } catch {
    // 拦截器已提示
  } finally {
    detailLoading.value = false;
  }
}

async function toggleEnabled(row: AiSkillSummary) {
  if (toggling.value[row.name]) return;
  toggling.value = { ...toggling.value, [row.name]: true };
  try {
    await setAiSkillEnabled(row.name, !row.enabled);
    ElMessage.success(row.enabled ? '技能已停用' : '技能已启用');
    await load();
    if (detail.value?.name === row.name) {
      detail.value = await getAiSkillDetail(row.name);
    }
  } catch (error: any) {
    ElMessage.error(
      error?.response?.data?.msg || error?.message || '操作失败',
    );
  } finally {
    toggling.value = { ...toggling.value, [row.name]: false };
  }
}

async function removeSkill(row: AiSkillSummary) {
  if (row.builtin) {
    ElMessage.warning('内置技能不能删除，只能停用');
    return;
  }
  try {
    await ElMessageBox.confirm(
      `确定删除技能「${row.title}」吗？删除后 AI 将不再使用它。`,
      '删除技能',
      { type: 'warning' },
    );
  } catch {
    return;
  }
  try {
    await deleteAiSkill(row.name);
    ElMessage.success('已删除');
    if (detail.value?.name === row.name) detailOpen.value = false;
    await load();
  } catch (error: any) {
    ElMessage.error(
      error?.response?.data?.msg || error?.message || '删除失败',
    );
  }
}

function resetFilters() {
  filters.keyword = '';
  filters.source = '';
  filters.status = '';
}

onMounted(load);
</script>

<template>
  <div class="ai-skill-page">
    <div class="ai-skill-head">
      <div>
        <h2 class="ai-skill-title">AI 技能</h2>
        <p class="ai-skill-desc">
          把平台各模块的排查与处理方法沉淀为技能，CallFans AI 处理异常和对话时先用
          search_skills 搜索、再按技能步骤处理；平台新增接口或菜单后会在后台自动学习并封装新技能（不覆盖内置技能和用户手动修改过的内容）。
        </p>
      </div>
      <div class="ai-skill-head-actions">
        <el-button :loading="loading" size="small" @click="load">刷新</el-button>
        <el-button
          :loading="learning"
          size="small"
          type="primary"
          @click="onLearn"
        >
          立即学习平台新功能
        </el-button>
      </div>
    </div>

    <div class="overview-grid">
      <div class="overview-card">
        <span class="overview-label">技能总数</span>
        <strong class="overview-value">{{ overview.total }}</strong>
        <span class="overview-sub">启用中 {{ overview.total - overview.disabled }}</span>
      </div>
      <div class="overview-card success">
        <span class="overview-label">内置技能</span>
        <strong class="overview-value">{{ overview.builtin }}</strong>
        <span class="overview-sub">随安装包发布</span>
      </div>
      <div class="overview-card warning">
        <span class="overview-label">自动学习</span>
        <strong class="overview-value">{{ overview.auto }}</strong>
        <span class="overview-sub">平台功能变化时生成</span>
      </div>
      <div class="overview-card">
        <span class="overview-label">平台能力底图</span>
        <strong class="overview-value">{{ snapshot.operationCount ?? '-' }}</strong>
        <span class="overview-sub">
          菜单 {{ snapshot.menuCount ?? '-' }} 个 ·
          {{ snapshot.builtAt ? `上次学习 ${fmtTime(snapshot.builtAt)}` : '尚未生成快照' }}
        </span>
      </div>
    </div>

    <el-card shadow="never">
      <div class="filter-bar">
        <el-input
          v-model="filters.keyword"
          clearable
          placeholder="搜索技能名称 / 说明 / 模块 / 操作"
          style="width: 260px"
        />
        <el-select v-model="filters.source" clearable placeholder="来源" style="width: 130px">
          <el-option label="内置" value="builtin" />
          <el-option label="自动学习" value="auto" />
          <el-option label="用户自定义" value="user" />
        </el-select>
        <el-select v-model="filters.status" clearable placeholder="状态" style="width: 130px">
          <el-option label="启用中" value="enabled" />
          <el-option label="已停用" value="disabled" />
          <el-option label="已废弃" value="deprecated" />
        </el-select>
        <el-button @click="resetFilters">重置</el-button>
        <span class="snapshot-hash">
          平台快照：{{ shortHash(snapshot.hash) }}
        </span>
      </div>

      <el-table v-loading="loading" :data="visibleSkills" stripe style="width: 100%">
        <el-table-column label="技能" min-width="220">
          <template #default="{ row }">
            <div class="skill-title">{{ row.title }}</div>
            <div class="skill-name">{{ row.name }}</div>
          </template>
        </el-table-column>
        <el-table-column label="模块" prop="module" width="140" show-overflow-tooltip />
        <el-table-column label="来源" width="110">
          <template #default="{ row }">
            <el-tag :type="SOURCE_TYPE[row.source] || 'info'" effect="plain" size="small">
              {{ sourceLabel(row.source) }}
            </el-tag>
          </template>
        </el-table-column>
        <el-table-column label="状态" width="100">
          <template #default="{ row }">
            <el-tag :type="statusType(row)" effect="plain" size="small">
              {{ statusLabel(row) }}
            </el-tag>
          </template>
        </el-table-column>
        <el-table-column label="说明" min-width="260" show-overflow-tooltip>
          <template #default="{ row }">
            {{ row.description || '-' }}
          </template>
        </el-table-column>
        <el-table-column label="关联" width="110">
          <template #default="{ row }">
            <span class="skill-meta">
              操作 {{ row.operations?.length ?? 0 }} · 菜单 {{ row.menus?.length ?? 0 }}
            </span>
          </template>
        </el-table-column>
        <el-table-column fixed="right" label="操作" width="200">
          <template #default="{ row }">
            <el-button link size="small" type="primary" @click="openDetail(row)">
              查看
            </el-button>
            <el-button
              :loading="!!toggling[row.name]"
              :disabled="row.deprecated"
              link
              size="small"
              @click="toggleEnabled(row)"
            >
              {{ row.enabled ? '停用' : '启用' }}
            </el-button>
            <el-button
              v-if="!row.builtin"
              link
              size="small"
              type="danger"
              @click="removeSkill(row)"
            >
              删除
            </el-button>
          </template>
        </el-table-column>
      </el-table>
    </el-card>

    <el-drawer v-model="detailOpen" size="720px" title="技能详情">
      <div v-loading="detailLoading" class="detail-wrap">
        <template v-if="detail">
          <div class="detail-head">
            <strong class="detail-title">{{ detail.title }}</strong>
            <el-tag :type="SOURCE_TYPE[detail.source] || 'info'" effect="plain" size="small">
              {{ sourceLabel(detail.source) }}
            </el-tag>
            <el-tag :type="statusType(detail)" effect="plain" size="small">
              {{ statusLabel(detail) }}
            </el-tag>
            <span v-if="detail.file" class="detail-meta">{{ detail.file }}</span>
          </div>
          <p class="detail-desc">{{ detail.description }}</p>
          <div class="detail-row">
            <span class="detail-label">模块</span>
            <span>{{ detail.module }}</span>
          </div>
          <div v-if="detail.keywords?.length" class="detail-row">
            <span class="detail-label">关键词</span>
            <div class="tag-list">
              <el-tag v-for="k in detail.keywords" :key="k" effect="plain" size="small">
                {{ k }}
              </el-tag>
            </div>
          </div>
          <div v-if="detail.operations?.length" class="detail-row">
            <span class="detail-label">关联操作</span>
            <div class="tag-list">
              <el-tag
                v-for="op in detail.operations"
                :key="op"
                effect="plain"
                size="small"
                type="info"
              >
                {{ op }}
              </el-tag>
            </div>
          </div>
          <div v-if="detail.menus?.length" class="detail-row">
            <span class="detail-label">相关菜单</span>
            <div class="tag-list">
              <el-tag
                v-for="m in detail.menus"
                :key="m"
                effect="plain"
                size="small"
                type="success"
              >
                {{ m }}
              </el-tag>
            </div>
          </div>
          <div class="detail-body ai-md" v-html="renderMarkdown(detail.body)"></div>
        </template>
      </div>
    </el-drawer>
  </div>
</template>

<style scoped>
.ai-skill-page {
  display: flex;
  flex-direction: column;
  gap: 14px;
}
.ai-skill-head {
  display: flex;
  align-items: flex-start;
  justify-content: space-between;
  gap: 12px;
}
.ai-skill-title {
  margin: 0;
  font-size: 18px;
  font-weight: 600;
}
.ai-skill-desc {
  margin: 4px 0 0;
  max-width: 860px;
  color: var(--el-text-color-secondary);
  font-size: 13px;
  line-height: 1.6;
}
.ai-skill-head-actions {
  display: flex;
  gap: 8px;
  flex-shrink: 0;
}
.overview-grid {
  display: grid;
  grid-template-columns: repeat(auto-fit, minmax(180px, 1fr));
  gap: 12px;
}
.overview-card {
  display: flex;
  flex-direction: column;
  gap: 4px;
  padding: 14px 16px;
  background: var(--el-bg-color);
  border: 1px solid var(--el-border-color-lighter);
  border-radius: 10px;
}
.overview-label {
  color: var(--el-text-color-secondary);
  font-size: 12px;
}
.overview-value {
  font-size: 26px;
  font-weight: 700;
  line-height: 1.2;
}
.overview-sub {
  color: var(--el-text-color-secondary);
  font-size: 12px;
}
.overview-card.success .overview-value {
  color: var(--el-color-success);
}
.overview-card.warning .overview-value {
  color: var(--el-color-warning);
}
.filter-bar {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: 8px;
  margin-bottom: 12px;
}
.snapshot-hash {
  margin-left: auto;
  color: var(--el-text-color-secondary);
  font-size: 12px;
}
.skill-title {
  font-weight: 500;
}
.skill-name {
  color: var(--el-text-color-secondary);
  font-size: 12px;
}
.skill-meta {
  color: var(--el-text-color-secondary);
  font-size: 12px;
}
.detail-wrap {
  display: flex;
  flex-direction: column;
  gap: 12px;
}
.detail-head {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: 8px;
}
.detail-title {
  font-size: 16px;
}
.detail-meta {
  color: var(--el-text-color-secondary);
  font-size: 12px;
}
.detail-desc {
  margin: 0;
  color: var(--el-text-color-regular);
  font-size: 13px;
  line-height: 1.6;
}
.detail-row {
  display: flex;
  align-items: flex-start;
  gap: 8px;
}
.detail-label {
  flex-shrink: 0;
  width: 64px;
  color: var(--el-text-color-secondary);
  font-size: 12px;
  line-height: 24px;
}
.tag-list {
  display: flex;
  flex-wrap: wrap;
  gap: 6px;
}
.detail-body {
  padding: 12px 14px;
  background: var(--el-fill-color-lighter);
  border-radius: 8px;
  line-height: 1.7;
}
</style>

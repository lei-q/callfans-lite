<script lang="ts" setup>
/**
 * AI 异常处理：统计「交给 CallFans AI 解决」的提交、解决率、未解决原因分布，并查看每条处理报告。
 */
import type {
  AiIncident,
  AiIncidentPage,
  AiIncidentPending,
  AiIncidentStats,
} from '#/api/core/ai-incident';

import { computed, onMounted, reactive, ref } from 'vue';

import { ElMessage } from 'element-plus';

import { renderMarkdown } from '#/components/AiBot/markdown';
import AiModelSelect from '#/components/AiSolve/AiModelSelect.vue';
import {
  confirmAiIncident,
  directFixAiIncident,
  getAiIncidentDetail,
  getAiIncidentPage,
  getAiIncidentStats,
  reanalyzeAiIncident,
  submitAiIncidentFeedback,
} from '#/api/core/ai-incident';

const STATUS_LABEL: Record<string, string> = {
  PROCESSING: '分析中',
  NEED_CONFIRM: '等待确认',
  RESOLVED: '已解决',
  UNRESOLVED: '未解决',
  FAILED: '处理失败',
};
const STATUS_TYPE: Record<string, 'danger' | 'info' | 'success' | 'warning'> = {
  PROCESSING: 'info',
  NEED_CONFIRM: 'warning',
  RESOLVED: 'success',
  UNRESOLVED: 'warning',
  FAILED: 'danger',
};
const REASON_OPTIONS = [
  { value: 'PERMISSION', label: '权限不足' },
  { value: 'PURCHASE', label: '需要购买/开通' },
  { value: 'CONFIG_OR_DATA', label: '配置或数据缺失' },
  { value: 'EXTERNAL_SERVICE', label: '外部服务/网络异常' },
  { value: 'UNSUPPORTED', label: '平台功能不支持' },
  { value: 'NEED_CONFIRM', label: '等待用户确认' },
  { value: 'AI_INSUFFICIENT', label: 'AI 信息不足' },
  { value: 'MODEL_ERROR', label: '超时/模型失败' },
  { value: 'OTHER', label: '其他' },
];
const REASON_LABEL: Record<string, string> = Object.fromEntries(
  REASON_OPTIONS.map((x) => [x.value, x.label]),
);
const CLASSIFICATION_LABEL: Record<string, string> = {
  AI_FIXED: '已由 AI 解决',
  NEED_USER_ACTION: '需要用户操作',
  PURCHASE_OR_PERMISSION: '购买或开通权限',
  EXTERNAL_WAIT: '外部服务等待',
  CODE_BUG: '疑似代码问题',
  WAIT_CONFIRM: '等待确认',
  AI_ERROR: 'AI 服务异常',
};
const CLASSIFICATION_TYPE: Record<
  string,
  'danger' | 'info' | 'success' | 'warning'
> = {
  AI_FIXED: 'success',
  NEED_USER_ACTION: 'warning',
  PURCHASE_OR_PERMISSION: 'warning',
  EXTERNAL_WAIT: 'warning',
  CODE_BUG: 'danger',
  WAIT_CONFIRM: 'warning',
  AI_ERROR: 'danger',
};
const STEP_TYPE_LABEL: Record<string, string> = {
  AI_DONE: 'AI 已完成',
  AI_CONFIRM: '待确认',
  USER_MANUAL: '需要你操作',
  PURCHASE: '需要购买/开通',
  CONTACT_ADMIN: '联系管理员',
  WAIT_RETRY: '稍后重试',
  REPORT_BUG: '反馈给开发',
};
const REC_TYPE_LABEL: Record<string, string> = {
  USER_MANUAL: '建议你操作',
  PURCHASE: '需要购买/开通',
  CONTACT_ADMIN: '联系管理员',
  WAIT_RETRY: '稍后重试/换线路',
  AI_ACTION: 'AI 可协助执行',
  REPORT_BUG: '反馈给开发',
};
function recTypeLabel(t?: string) {
  return REC_TYPE_LABEL[t || 'USER_MANUAL'] || t || '建议';
}
function classificationLabel(c?: string) {
  return CLASSIFICATION_LABEL[c || ''] || c || '-';
}
function stepTypeLabel(t?: string) {
  return STEP_TYPE_LABEL[t || 'USER_MANUAL'] || '需要你操作';
}

const stats = ref<AiIncidentStats | null>(null);
const statsDays = ref(7);
const page = ref<AiIncidentPage>({
  current: 1,
  records: [],
  size: 20,
  total: 0,
});
const loading = ref(false);
const statsLoading = ref(false);
const filters = reactive({
  keyword: '',
  reasonCategory: '',
  status: '',
  dateRange: [] as string[],
});
const detailOpen = ref(false);
const detailLoading = ref(false);
const detail = ref<AiIncident | null>(null);
const detailMode = ref<'detailed' | 'simple'>('simple');
const detailSimpleSummary = computed(() => {
  const d = detail.value;
  if (!d) return '';
  return (
    d.simpleSummary ||
    d.summary ||
    d.report?.summary ||
    (d.report?.rootCause ? '' : d.reportMarkdown || '')
  );
});
const detailRecommendations = computed(() => {
  const r = detail.value?.report;
  if (!r) return [];
  if (r.recommendations && r.recommendations.length > 0)
    return r.recommendations;
  if (r.suggestions && r.suggestions.length > 0)
    return r.suggestions.map((s) => ({
      action: s,
      confidence: 'MEDIUM',
      expected: '',
      fallback: '',
      reason: '',
      title: s,
      type: 'USER_MANUAL',
    }));
  return [];
});
const detailNextSteps = computed(() => {
  const r = detail.value?.report;
  if (!r) return [];
  if (r.nextSteps && r.nextSteps.length > 0) return r.nextSteps;
  if (r.suggestions && r.suggestions.length > 0)
    return r.suggestions.map((s) => ({
      detail: s,
      title: s,
      type: 'USER_MANUAL',
    }));
  return [];
});
const detailSimpleActions = computed(() => {
  const r = detail.value?.report;
  if (!r) return [];
  const recs = detailRecommendations.value.slice(0, 3).map((rc, i) => ({
    detail: rc.action && rc.action !== rc.title ? rc.action : '',
    tag: i === 0 ? '首选建议' : '备选建议',
    title: rc.title || rc.action || '',
  }));
  if (recs.length > 0) return recs;
  return detailNextSteps.value.slice(0, 3).map((st) => ({
    detail: st.detail && st.detail !== st.title ? st.detail : '',
    tag: stepTypeLabel(st.type),
    title: st.title || st.detail || '',
  }));
});
const resolving = ref(false);
const fixingDirect = ref(false);
const detailReanalyzing = ref(false);
const feedbackBusy = ref(false);
const detailCanDirectFix = computed(() => {
  const d = detail.value;
  if (!d || d.notConfigured) return false;
  if (d.status === 'RESOLVED') return false;
  const cls = d.report?.classification || d.classification || '';
  if (cls === 'PURCHASE_OR_PERMISSION' || cls === 'CODE_BUG') return false;
  if ((d.pending?.length ?? 0) > 0) return true;
  if (['NEED_USER_ACTION', 'WAIT_CONFIRM', 'EXTERNAL_WAIT'].includes(cls))
    return true;
  return detailRecommendations.value.some((r) => r.type === 'AI_ACTION');
});
const detailFixFailureReason = computed(() => {
  const d = detail.value;
  if (!d) return '';
  return (
    d.autoFix?.reason ||
    d.report?.reasonDetail ||
    d.report?.rootCause ||
    d.rootCause ||
    'AI 未能完成修复，请切换到精准分析查看排查过程'
  );
});
async function runDetailDirectFix() {
  if (!detail.value || fixingDirect.value) return;
  fixingDirect.value = true;
  try {
    const res = await directFixAiIncident(detail.value.id);
    detail.value = res;
    if (res.notConfigured) return;
    if (res.autoFix?.success) {
      ElMessage.success('AI 已直接处理完成');
    } else {
      ElMessage.warning(
        `直接解决失败：${res.autoFix?.reason || '请查看失败原因'}`,
      );
    }
    void refreshAll();
  } catch (error: any) {
    ElMessage.error(
      error?.response?.data?.msg || error?.message || '直接解决请求失败',
    );
  } finally {
    fixingDirect.value = false;
  }
}
async function reanalyzeDetail() {
  if (!detail.value || detailReanalyzing.value) return;
  detailReanalyzing.value = true;
  try {
    const res = await reanalyzeAiIncident(detail.value.id);
    if ((res as any).notConfigured) {
      ElMessage.warning(res.message || '需要先配置 CallFans AI');
      return;
    }
    detail.value = res;
    detailMode.value = 'simple';
    ElMessage.success('已用当前模型重新分析');
    void refreshAll();
  } catch (error: any) {
    ElMessage.error(
      error?.response?.data?.msg || error?.message || '重新分析失败',
    );
  } finally {
    detailReanalyzing.value = false;
  }
}
const feedbackCategory = ref('');
const feedbackNote = ref('');

const overview = computed(
  () =>
    stats.value?.overview ?? {
      avgCostMs: 0,
      failed: 0,
      falsePositive: 0,
      needConfirm: 0,
      processing: 0,
      resolved: 0,
      resolvedRate: 0,
      today: 0,
      total: 0,
      unresolved: 0,
    },
);
const reasonRows = computed(() => {
  const list = stats.value?.byReason ?? [];
  const max = Math.max(1, ...list.map((x) => Number(x.count) || 0));
  return list.map((x) => ({
    count: Number(x.count) || 0,
    label: REASON_LABEL[x.reason_category] || x.reason_category || '其他',
    percent: Math.round(((Number(x.count) || 0) * 100) / max),
  }));
});
const statusRows = computed(() =>
  (stats.value?.byStatus ?? []).map((x: any) => ({
    count: Number(x.c ?? x.count ?? 0),
    label: STATUS_LABEL[x.k ?? x.status ?? ''] || x.k || x.status || '-',
  })),
);
const pageRows = computed(() => stats.value?.byPage ?? []);
const dayRows = computed(() => stats.value?.byDay ?? []);

function statusLabel(s?: string) {
  return STATUS_LABEL[s || ''] || s || '-';
}
function reasonLabel(c?: string) {
  return REASON_LABEL[c || ''] || c || '-';
}
const DETAIL_LABEL: Record<string, string> = {
  component: '组件',
  status: '当前状态',
  what: '安装内容',
  envConfig: '环境变量配置',
  effect: '作用',
  installedComponents: '已安装组件',
  source: '下载源',
  device: '设备',
  proxy: '代理',
  action: '操作',
  operation: '操作名称',
  module: '模块',
  risk: '风险',
  interface: '接口',
  description: '说明',
  params: '参数',
  adbPath: 'ADB 路径',
  currentDevices: '当前设备',
  notice: '注意事项',
};
function detailLabel(k: string) {
  return DETAIL_LABEL[k] || k;
}
function fmtCost(v?: null | number) {
  if (v === null || v === undefined) return '-';
  return v < 1000 ? `${v}ms` : `${(v / 1000).toFixed(1)}s`;
}

async function loadStats() {
  statsLoading.value = true;
  try {
    stats.value = await getAiIncidentStats(statsDays.value);
  } catch {
    // 拦截器已提示
  } finally {
    statsLoading.value = false;
  }
}

async function loadList(resetPage = false) {
  if (resetPage) page.value.current = 1;
  loading.value = true;
  try {
    page.value = await getAiIncidentPage({
      current: page.value.current,
      from: filters.dateRange?.[0] || undefined,
      keyword: filters.keyword.trim() || undefined,
      reasonCategory: filters.reasonCategory || undefined,
      size: page.value.size,
      status: filters.status || undefined,
      to: filters.dateRange?.[1] || undefined,
    });
  } catch {
    // 拦截器已提示
  } finally {
    loading.value = false;
  }
}

async function refreshAll() {
  await Promise.all([loadStats(), loadList()]);
}

async function onDaysChange() {
  await loadStats();
}

function resetFilters() {
  filters.keyword = '';
  filters.status = '';
  filters.reasonCategory = '';
  filters.dateRange = [];
  void loadList(true);
}

async function openDetail(row: AiIncident) {
  detailOpen.value = true;
  detailLoading.value = true;
  detail.value = null;
  detailMode.value = 'simple';
  feedbackCategory.value = row.reasonCategory || '';
  feedbackNote.value = '';
  try {
    detail.value = await getAiIncidentDetail(Number(row.id));
    feedbackCategory.value = detail.value.reasonCategory || '';
  } catch {
    // 拦截器已提示
  } finally {
    detailLoading.value = false;
  }
}

async function decidePending(action: AiIncidentPending, approve: boolean) {
  if (!detail.value || resolving.value) return;
  resolving.value = true;
  try {
    detail.value = await confirmAiIncident(detail.value.id, action.id, approve);
    ElMessage.success(approve ? '已确认执行' : '已取消');
    void refreshAll();
  } catch (error: any) {
    ElMessage.error(
      error?.response?.data?.msg || error?.message || '确认操作失败',
    );
  } finally {
    resolving.value = false;
  }
}

async function sendFeedback(
  type: 'FALSE_POSITIVE' | 'RESOLVED' | 'UNRESOLVED',
) {
  if (!detail.value || feedbackBusy.value) return;
  feedbackBusy.value = true;
  try {
    detail.value = await submitAiIncidentFeedback(detail.value.id, {
      feedback: type,
      note: feedbackNote.value.trim() || undefined,
      reasonCategory: feedbackCategory.value || undefined,
    });
    ElMessage.success('反馈已保存');
    void refreshAll();
  } catch (error: any) {
    ElMessage.error(
      error?.response?.data?.msg || error?.message || '反馈保存失败',
    );
  } finally {
    feedbackBusy.value = false;
  }
}

onMounted(refreshAll);
</script>

<template>
  <div class="ai-incident-page">
    <div class="ai-inc-head">
      <div>
        <h2 class="ai-inc-title">AI 异常处理</h2>
        <p class="ai-inc-desc">
          统计用户在异常提示中「交给 CallFans AI 解决」的处理情况、未解决原因与详细报告；记录保留 7 天，每周自动清理一次。
        </p>
      </div>
      <div class="ai-inc-head-actions">
        <AiModelSelect show-label :width="210" />
        <el-select v-model="statsDays" size="small" style="width: 110px" @change="onDaysChange">
          <el-option label="最近 7 天" :value="7" />
          <el-option label="最近 30 天" :value="30" />
          <el-option label="最近 90 天" :value="90" />
        </el-select>
        <el-button :loading="loading || statsLoading" size="small" @click="refreshAll">
          刷新
        </el-button>
      </div>
    </div>

    <div v-loading="statsLoading" class="overview-grid">
      <div class="overview-card">
        <span class="overview-label">提交总数</span>
        <strong class="overview-value">{{ overview.total }}</strong>
        <span class="overview-sub">今日 {{ overview.today }}</span>
      </div>
      <div class="overview-card success">
        <span class="overview-label">已解决</span>
        <strong class="overview-value">{{ overview.resolved }}</strong>
        <span class="overview-sub">解决率 {{ overview.resolvedRate }}%</span>
      </div>
      <div class="overview-card warning">
        <span class="overview-label">未解决</span>
        <strong class="overview-value">{{ overview.unresolved }}</strong>
        <span class="overview-sub">误报 {{ overview.falsePositive }}</span>
      </div>
      <div class="overview-card danger">
        <span class="overview-label">处理失败</span>
        <strong class="overview-value">{{ overview.failed }}</strong>
        <span class="overview-sub">超时/模型异常</span>
      </div>
      <div class="overview-card">
        <span class="overview-label">等待确认</span>
        <strong class="overview-value">{{ overview.needConfirm }}</strong>
        <span class="overview-sub">高风险操作待确认</span>
      </div>
      <div class="overview-card">
        <span class="overview-label">平均处理耗时</span>
        <strong class="overview-value">{{ fmtCost(overview.avgCostMs) }}</strong>
        <span class="overview-sub">AI 分析到报告生成</span>
      </div>
    </div>

    <div class="stats-grid">
      <el-card shadow="never" class="stats-card">
        <template #header>未解决原因分布</template>
        <el-empty v-if="reasonRows.length === 0" :image-size="46" description="暂无未解决记录" />
        <div v-else class="reason-list">
          <div v-for="r in reasonRows" :key="r.label" class="reason-row">
            <span class="reason-label">{{ r.label }}</span>
            <el-progress :percentage="r.percent" :show-text="false" class="reason-bar" />
            <span class="reason-count">{{ r.count }}</span>
          </div>
        </div>
      </el-card>
      <el-card shadow="never" class="stats-card">
        <template #header>处理状态分布</template>
        <div v-if="statusRows.length === 0" class="empty-tip">暂无数据</div>
        <div v-else class="status-tags">
          <el-tag
            v-for="s in statusRows"
            :key="s.label"
            :type="STATUS_TYPE[Object.keys(STATUS_LABEL).find((k) => STATUS_LABEL[k] === s.label) || ''] || 'info'"
            effect="plain"
            size="large"
          >
            {{ s.label }}：{{ s.count }}
          </el-tag>
        </div>
        <div class="sub-title">最近 {{ statsDays }} 天趋势</div>
        <div v-if="dayRows.length === 0" class="empty-tip">暂无数据</div>
        <div v-else class="day-list">
          <div v-for="d in dayRows" :key="d.date" class="day-row">
            <span>{{ d.date }}</span>
            <span>共 {{ d.count }} 条，已解决 {{ d.resolved }} 条</span>
          </div>
        </div>
      </el-card>
      <el-card shadow="never" class="stats-card">
        <template #header>问题页面分布（Top 20）</template>
        <el-empty v-if="pageRows.length === 0" :image-size="46" description="暂无数据" />
        <div v-else class="page-list">
          <div v-for="p in pageRows" :key="p.page_path" class="page-row">
            <span class="page-path" :title="p.page_path">{{ p.page_path }}</span>
            <span class="page-count">{{ p.count }} 条 / 未解决 {{ p.unresolved }}</span>
          </div>
        </div>
      </el-card>
    </div>

    <el-card shadow="never" class="table-card">
      <div class="filter-bar">
        <el-input
          v-model="filters.keyword"
          clearable
          placeholder="搜索错误信息 / 接口 / 页面 / 请求 ID"
          style="width: 260px"
          @keyup.enter="loadList(true)"
        />
        <el-select v-model="filters.status" clearable placeholder="处理状态" style="width: 130px">
          <el-option
            v-for="(label, key) in STATUS_LABEL"
            :key="key"
            :label="label"
            :value="key"
          />
        </el-select>
        <el-select
          v-model="filters.reasonCategory"
          clearable
          placeholder="未解决原因"
          style="width: 160px"
        >
          <el-option
            v-for="r in REASON_OPTIONS"
            :key="r.value"
            :label="r.label"
            :value="r.value"
          />
        </el-select>
        <el-date-picker
          v-model="filters.dateRange"
          end-placeholder="结束日期"
          start-placeholder="开始日期"
          type="daterange"
          value-format="YYYY-MM-DD"
          style="width: 240px"
        />
        <el-button type="primary" @click="loadList(true)">查询</el-button>
        <el-button @click="resetFilters">重置</el-button>
      </div>

      <el-table v-loading="loading" :data="page.records" stripe style="width: 100%">
        <el-table-column label="时间" prop="createdAt" width="165" />
        <el-table-column label="页面" min-width="170" show-overflow-tooltip>
          <template #default="{ row }">
            {{ row.pagePath || '-' }}
          </template>
        </el-table-column>
        <el-table-column label="接口" min-width="190" show-overflow-tooltip>
          <template #default="{ row }">
            <span v-if="row.apiPath">{{ row.apiMethod }} {{ row.apiPath }}</span>
            <span v-else>-</span>
          </template>
        </el-table-column>
        <el-table-column label="错误摘要" min-width="220" show-overflow-tooltip>
          <template #default="{ row }">
            {{ row.errorMessage }}
          </template>
        </el-table-column>
        <el-table-column label="状态" width="100">
          <template #default="{ row }">
            <el-tag :type="STATUS_TYPE[row.status] || 'info'" size="small">
              {{ statusLabel(row.status) }}
            </el-tag>
          </template>
        </el-table-column>
        <el-table-column label="结论类型" width="140" show-overflow-tooltip>
          <template #default="{ row }">
            <el-tag
              v-if="row.classification"
              :type="CLASSIFICATION_TYPE[row.classification] || 'info'"
              size="small"
              effect="plain"
            >
              {{ classificationLabel(row.classification) }}
            </el-tag>
            <span v-else>-</span>
          </template>
        </el-table-column>
        <el-table-column label="未解决原因" width="150" show-overflow-tooltip>
          <template #default="{ row }">
            {{ row.reasonCategory ? reasonLabel(row.reasonCategory) : '-' }}
          </template>
        </el-table-column>
        <el-table-column label="AI 结论" min-width="180" show-overflow-tooltip>
          <template #default="{ row }">
            {{ row.summary || row.rootCause || '-' }}
          </template>
        </el-table-column>
        <el-table-column label="耗时" width="80">
          <template #default="{ row }">{{ fmtCost(row.costMs) }}</template>
        </el-table-column>
        <el-table-column label="操作人" prop="operatorName" width="100" />
        <el-table-column fixed="right" label="操作" width="90">
          <template #default="{ row }">
            <el-button link type="primary" size="small" @click="openDetail(row)">
              查看报告
            </el-button>
          </template>
        </el-table-column>
      </el-table>

      <div class="pager">
        <el-pagination
          v-model:current-page="page.current"
          v-model:page-size="page.size"
          :page-sizes="[10, 20, 50]"
          :total="page.total"
          layout="total, sizes, prev, pager, next"
          @current-change="loadList()"
          @size-change="loadList(true)"
        />
      </div>
    </el-card>

    <el-drawer v-model="detailOpen" size="720px" title="异常处理报告">
      <div v-loading="detailLoading" class="detail-wrap">
        <template v-if="detail">
          <div class="detail-head">
            <el-tag :type="STATUS_TYPE[detail.status] || 'info'" effect="dark">
              {{ statusLabel(detail.status) }}
            </el-tag>
            <el-tag v-if="detail.reasonCategory" effect="plain" type="warning">
              {{ reasonLabel(detail.reasonCategory) }}
            </el-tag>
            <el-tag
              v-if="detail.report?.classification"
              :type="CLASSIFICATION_TYPE[detail.report.classification] || 'info'"
              effect="plain"
            >
              {{ classificationLabel(detail.report.classification) }}
            </el-tag>
            <span class="detail-meta">提交时间：{{ detail.createdAt }}</span>
            <template v-if="detailMode === 'detailed'">
              <span v-if="detail.modelName" class="detail-meta">
                模型：{{ detail.modelName }}
              </span>
              <span v-if="detail.costMs != null" class="detail-meta">
                耗时：{{ fmtCost(detail.costMs) }}
              </span>
            </template>
            <span class="detail-head-spacer"></span>
            <el-radio-group v-model="detailMode" size="small">
              <el-radio-button value="simple">简洁说明</el-radio-button>
              <el-radio-button value="detailed">精准分析</el-radio-button>
            </el-radio-group>
          </div>

          <div
            v-if="detailCanDirectFix || detail.autoFix?.attempted"
            class="detail-direct"
          >
            <el-alert
              v-if="detail.autoFix?.attempted && detail.autoFix.success"
              :closable="false"
              description="修复操作已执行并验证通过。"
              show-icon
              title="AI 已直接处理完成"
              type="success"
            />
            <el-alert
              v-else-if="detail.autoFix?.attempted && !detail.autoFix.success"
              :closable="false"
              :description="'失败原因：' + detailFixFailureReason"
              show-icon
              title="直接解决失败"
              type="error"
            />
            <el-button
              v-if="detailCanDirectFix"
              :loading="fixingDirect"
              type="primary"
              @click="runDetailDirectFix"
            >
              {{ detail.autoFix?.attempted ? '重新直接解决' : '直接解决（AI 自动处理）' }}
            </el-button>
            <span v-if="detailCanDirectFix" class="detail-direct-hint">
              点击后由 CallFans AI 直接执行修复操作（会自动确认必要的写操作），处理失败会显示原因。
            </span>
          </div>

          <div class="detail-ai-bar">
            <AiModelSelect show-label :width="190" />
            <el-button
              :disabled="resolving || fixingDirect"
              :loading="detailReanalyzing"
              size="small"
              @click="reanalyzeDetail"
            >
              用当前模型重新分析
            </el-button>
            <span class="detail-ai-hint">
              切换当前已配置的模型后，可重新分析这条异常
            </span>
          </div>

          <el-descriptions :column="2" border size="small">
            <el-descriptions-item label="错误信息" :span="2">
              {{ detail.errorMessage }}
            </el-descriptions-item>
            <el-descriptions-item label="页面">
              {{ detail.pagePath || '-' }}
            </el-descriptions-item>
            <el-descriptions-item label="接口">
              {{ detail.apiMethod }} {{ detail.apiPath }}
            </el-descriptions-item>
            <el-descriptions-item label="请求 ID">
              {{ detail.requestId || '-' }}
            </el-descriptions-item>
            <el-descriptions-item label="业务码/HTTP">
              {{ detail.bizCode || '-' }} / {{ detail.httpStatus ?? '-' }}
            </el-descriptions-item>
            <el-descriptions-item label="操作人">
              {{ detail.operatorName || '-' }}
            </el-descriptions-item>
            <el-descriptions-item label="处理来源">
              {{
                detail.resolvedBy === 'AI_VERIFIED'
                  ? 'AI 验证已解决'
                  : detail.resolvedBy === 'USER_CONFIRMED'
                    ? '用户确认已解决'
                    : '-'
              }}
            </el-descriptions-item>
          </el-descriptions>

          <div
            v-for="a in detail.pending || []"
            :key="a.id"
            class="detail-pending"
          >
            <div class="detail-pending-title">需要确认：{{ a.tool }}</div>
            <dl>
              <template v-for="(v, k) in a.details" :key="k">
                <dt>{{ detailLabel(String(k)) }}</dt>
                <dd>{{ v }}</dd>
              </template>
            </dl>
            <div class="detail-pending-actions">
              <el-button
                :disabled="resolving"
                size="small"
                type="primary"
                @click="decidePending(a, true)"
              >
                确认执行
              </el-button>
              <el-button
                :disabled="resolving"
                size="small"
                @click="decidePending(a, false)"
              >
                取消
              </el-button>
            </div>
          </div>

          <template v-if="detailMode === 'simple'">
            <div v-if="detailSimpleSummary" class="detail-simple-summary">
              {{ detailSimpleSummary }}
            </div>
            <div
              v-if="detail.report?.classification === 'CODE_BUG'"
              class="detail-bug-alert"
            >
              这可能是软件代码层面的问题，请把本报告（含请求 ID 和说明）复制反馈给开发人员；可先按建议临时规避。
            </div>
            <div v-if="detailSimpleActions.length > 0" class="detail-recommend">
              <span class="detail-label">建议下一步</span>
              <div
                v-for="(item, i) in detailSimpleActions"
                :key="i"
                class="detail-rec-card"
              >
                <div class="detail-rec-head">
                  <el-tag
                    :type="i === 0 ? 'primary' : 'info'"
                    effect="plain"
                    size="small"
                  >
                    {{ item.tag }}
                  </el-tag>
                  <strong>{{ item.title }}</strong>
                </div>
                <div v-if="item.detail" class="detail-rec-line">
                  {{ item.detail }}
                </div>
              </div>
            </div>
            <div class="detail-mode-hint">
              需要查看根因、日志和排查过程？点击右上角「精准分析」。
            </div>
          </template>

          <template v-else>
            <div
              v-if="detail.simpleReportMarkdown"
              class="detail-markdown ai-md"
              v-html="renderMarkdown(detail.simpleReportMarkdown)"
            ></div>
            <div v-if="detail.report" class="detail-report">
              <div v-if="detail.report.rootCause" class="detail-section">
                <span class="detail-label">根因</span>
                <p>{{ detail.report.rootCause }}</p>
              </div>
              <div v-if="detail.report.reasonDetail" class="detail-section">
                <span class="detail-label">
                  {{ detail.status === 'RESOLVED' ? '验证依据' : '未解决原因' }}
                </span>
                <p>{{ detail.report.reasonDetail }}</p>
              </div>
              <div v-if="detail.report.actions?.length" class="detail-section">
                <span class="detail-label">已执行动作</span>
                <ul>
                  <li v-for="(a, i) in detail.report.actions" :key="i">{{ a }}</li>
                </ul>
              </div>
              <div v-if="detail.report.verification" class="detail-section">
                <span class="detail-label">验证结果</span>
                <p>{{ detail.report.verification }}</p>
              </div>
              <div v-if="detail.report.suggestions?.length" class="detail-section">
                <span class="detail-label">后续建议</span>
                <ul>
                  <li v-for="(s, i) in detail.report.suggestions" :key="i">{{ s }}</li>
                </ul>
              </div>
            </div>

            <div v-if="detail.steps && detail.steps.length > 0" class="detail-steps">
              <span class="detail-label">处理步骤</span>
              <el-tag
                v-for="(s, i) in detail.steps"
                :key="i"
                :type="s.ok ? 'info' : 'danger'"
                effect="plain"
                size="small"
              >
                {{ s.tool }}<template v-if="!s.ok">：{{ s.message }}</template>
              </el-tag>
            </div>

            <div
              v-if="detail.report?.codeBugEvidence"
              class="detail-bug-evidence"
            >
              <span class="detail-label">代码 Bug 证据</span>
              <pre>{{ detail.report.codeBugEvidence }}</pre>
            </div>

            <div v-if="detailRecommendations.length > 0" class="detail-recommend">
              <span class="detail-label">建议方案</span>
              <div
                v-for="(rc, i) in detailRecommendations"
                :key="i"
                class="detail-rec-card"
              >
                <div class="detail-rec-head">
                  <el-tag
                    :type="i === 0 ? 'primary' : 'info'"
                    effect="plain"
                    size="small"
                  >
                    {{ i === 0 ? '首选建议' : '备选建议' }}
                  </el-tag>
                  <el-tag v-if="rc.type" effect="plain" size="small">
                    {{ recTypeLabel(rc.type) }}
                  </el-tag>
                  <strong>{{ rc.title }}</strong>
                </div>
                <div
                  v-if="rc.action && rc.action !== rc.title"
                  class="detail-rec-line"
                >
                  {{ rc.action }}
                </div>
                <div v-if="rc.reason" class="detail-rec-line">
                  依据：{{ rc.reason }}
                </div>
                <div v-if="rc.expected" class="detail-rec-line">
                  预期：{{ rc.expected }}
                </div>
                <div v-if="rc.fallback" class="detail-rec-line">
                  无效时：{{ rc.fallback }}
                </div>
              </div>
            </div>

            <div v-if="detailNextSteps.length > 0" class="detail-next">
              <span class="detail-label">下一步操作</span>
              <ol>
                <li
                  v-for="(st, i) in detailNextSteps"
                  :key="i"
                  class="detail-next-step"
                >
                  <div class="detail-next-title">
                    <el-tag size="small" effect="plain">
                      {{ stepTypeLabel(st.type) }}
                    </el-tag>
                    <strong>{{ st.title }}</strong>
                  </div>
                  <div
                    v-if="st.detail && st.detail !== st.title"
                    class="detail-next-detail"
                  >
                    {{ st.detail }}
                  </div>
                </li>
              </ol>
            </div>

            <div
              v-if="detail.reportMarkdown"
              class="detail-markdown ai-md"
              v-html="renderMarkdown(detail.reportMarkdown)"
            ></div>
          </template>

          <el-card shadow="never" class="feedback-card">
            <template #header>人工反馈 / 纠正</template>
            <el-form label-position="top">
              <el-form-item label="纠正原因分类">
                <el-select v-model="feedbackCategory" clearable style="width: 240px">
                  <el-option
                    v-for="r in REASON_OPTIONS"
                    :key="r.value"
                    :label="r.label"
                    :value="r.value"
                  />
                </el-select>
              </el-form-item>
              <el-form-item label="备注（可选）">
                <el-input v-model="feedbackNote" maxlength="500" placeholder="说明实际情况，方便后续统计" />
              </el-form-item>
            </el-form>
            <div class="feedback-actions">
              <el-button
                :disabled="feedbackBusy"
                type="success"
                plain
                @click="sendFeedback('RESOLVED')"
              >
                标记已解决
              </el-button>
              <el-button
                :disabled="feedbackBusy"
                type="warning"
                plain
                @click="sendFeedback('UNRESOLVED')"
              >
                标记未解决
              </el-button>
              <el-button
                :disabled="feedbackBusy"
                plain
                @click="sendFeedback('FALSE_POSITIVE')"
              >
                标记误报
              </el-button>
              <span v-if="detail.userFeedback" class="feedback-current">
                当前反馈：{{
                  detail.userFeedback === 'RESOLVED'
                    ? '已解决'
                    : detail.userFeedback === 'FALSE_POSITIVE'
                      ? '误报'
                      : '未解决'
                }}
              </span>
            </div>
          </el-card>
        </template>
      </div>
    </el-drawer>
  </div>
</template>

<style scoped>
.ai-incident-page {
  display: flex;
  flex-direction: column;
  gap: 14px;
}
.ai-inc-head {
  display: flex;
  align-items: flex-start;
  justify-content: space-between;
  gap: 12px;
}
.ai-inc-title {
  margin: 0;
  font-size: 18px;
  font-weight: 600;
}
.ai-inc-desc {
  margin: 4px 0 0;
  color: var(--el-text-color-secondary);
  font-size: 13px;
}
.ai-inc-head-actions {
  display: flex;
  gap: 8px;
}
.overview-grid {
  display: grid;
  grid-template-columns: repeat(auto-fit, minmax(150px, 1fr));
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
.overview-card.danger .overview-value {
  color: var(--el-color-danger);
}
.stats-grid {
  display: grid;
  grid-template-columns: repeat(3, minmax(0, 1fr));
  gap: 12px;
}
@media (max-width: 1100px) {
  .stats-grid {
    grid-template-columns: 1fr;
  }
}
.stats-card :deep(.el-card__header) {
  padding: 10px 14px;
  font-size: 13px;
  font-weight: 600;
}
.reason-list {
  display: flex;
  flex-direction: column;
  gap: 10px;
}
.reason-row {
  display: grid;
  grid-template-columns: 120px 1fr 32px;
  gap: 8px;
  align-items: center;
  font-size: 12px;
}
.reason-label {
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}
.reason-count {
  text-align: right;
  font-weight: 600;
}
.status-tags {
  display: flex;
  flex-wrap: wrap;
  gap: 6px;
}
.sub-title {
  margin: 12px 0 6px;
  color: var(--el-text-color-secondary);
  font-size: 12px;
}
.day-list,
.page-list {
  display: flex;
  flex-direction: column;
  gap: 6px;
  max-height: 180px;
  overflow-y: auto;
  font-size: 12px;
}
.day-row,
.page-row {
  display: flex;
  justify-content: space-between;
  gap: 8px;
}
.page-path {
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}
.page-count,
.empty-tip {
  color: var(--el-text-color-secondary);
  font-size: 12px;
}
.filter-bar {
  display: flex;
  flex-wrap: wrap;
  gap: 8px;
  margin-bottom: 12px;
}
.pager {
  display: flex;
  justify-content: flex-end;
  margin-top: 12px;
}
.detail-wrap {
  display: flex;
  flex-direction: column;
  gap: 12px;
}
.detail-head {
  display: flex;
  flex-wrap: wrap;
  gap: 8px;
  align-items: center;
}
.detail-meta {
  color: var(--el-text-color-secondary);
  font-size: 12px;
}
.detail-head-spacer {
  flex: 1;
}
.detail-simple-summary {
  padding: 10px 12px;
  border-radius: 8px;
  background: var(--el-color-primary-light-9);
  font-size: 14px;
  line-height: 1.65;
  word-break: break-word;
}
.detail-mode-hint {
  color: var(--el-text-color-secondary);
  font-size: 12px;
}
.detail-recommend {
  display: flex;
  flex-direction: column;
  gap: 8px;
}
.detail-rec-card {
  padding: 10px 12px;
  border: 1px solid var(--el-border-color-lighter);
  border-radius: 8px;
  background: var(--el-fill-color-lighter);
  display: flex;
  flex-direction: column;
  gap: 4px;
}
.detail-rec-head {
  display: flex;
  flex-wrap: wrap;
  gap: 6px;
  align-items: center;
  font-size: 13px;
}
.detail-rec-line {
  font-size: 13px;
  line-height: 1.55;
  word-break: break-word;
}
.detail-next {
  display: flex;
  flex-direction: column;
  gap: 6px;
}
.detail-next ol {
  padding-left: 20px;
  margin: 0;
  display: flex;
  flex-direction: column;
  gap: 8px;
}
.detail-next-title {
  display: flex;
  flex-wrap: wrap;
  gap: 6px;
  align-items: center;
  font-size: 13px;
}
.detail-next-detail {
  margin-top: 2px;
  color: var(--el-text-color-regular);
  font-size: 13px;
  line-height: 1.55;
  white-space: pre-wrap;
  word-break: break-word;
}
.detail-bug-alert {
  padding: 8px 10px;
  border-radius: 8px;
  background: var(--el-color-danger-light-9);
  color: var(--el-color-danger);
  font-size: 13px;
  line-height: 1.55;
}
.detail-bug-evidence {
  padding: 8px 10px;
  border-radius: 8px;
  background: var(--el-fill-color-lighter);
}
.detail-bug-evidence pre {
  margin: 4px 0 0;
  font-size: 12px;
  white-space: pre-wrap;
  word-break: break-word;
}
.detail-pending {
  padding: 10px 12px;
  background: var(--el-color-warning-light-9);
  border: 1px solid var(--el-color-warning-light-5);
  border-radius: 8px;
  font-size: 13px;
}
.detail-pending-title {
  margin-bottom: 4px;
  font-weight: 600;
}
.detail-pending dl {
  display: grid;
  grid-template-columns: auto 1fr;
  gap: 2px 10px;
  margin: 0;
}
.detail-pending dt {
  color: var(--el-text-color-secondary);
}
.detail-pending dd {
  margin: 0;
  word-break: break-all;
}
.detail-pending-actions {
  display: flex;
  gap: 8px;
  margin-top: 8px;
}
.detail-report {
  display: flex;
  flex-direction: column;
  gap: 8px;
  padding: 10px 12px;
  background: var(--el-fill-color-lighter);
  border-radius: 8px;
}
.detail-label {
  color: var(--el-text-color-secondary);
  font-size: 12px;
  font-weight: 600;
}
.detail-section p {
  margin: 3px 0 0;
  white-space: pre-wrap;
  word-break: break-word;
  font-size: 13px;
  line-height: 1.55;
}
.detail-section ul {
  padding-left: 18px;
  margin: 3px 0 0;
  font-size: 13px;
  line-height: 1.55;
}
.detail-steps {
  display: flex;
  flex-wrap: wrap;
  gap: 6px;
  align-items: center;
}
.detail-markdown {
  padding: 10px 12px;
  overflow: auto;
  border: 1px solid var(--el-border-color-lighter);
  border-radius: 8px;
  font-size: 13px;
  line-height: 1.6;
}
.feedback-card :deep(.el-card__header) {
  padding: 10px 14px;
  font-size: 13px;
  font-weight: 600;
}
.feedback-actions {
  display: flex;
  flex-wrap: wrap;
  gap: 8px;
  align-items: center;
}
.feedback-current {
  color: var(--el-text-color-secondary);
  font-size: 12px;
}

.detail-ai-bar {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: 8px;
}
.detail-ai-hint {
  color: var(--el-text-color-secondary);
  font-size: 12px;
}
.detail-direct {
  display: flex;
  flex-direction: column;
  align-items: flex-start;
  gap: 8px;
}
.detail-direct :deep(.el-alert) {
  width: 100%;
}
.detail-direct-hint {
  color: var(--el-text-color-secondary);
  font-size: 12px;
}
</style>

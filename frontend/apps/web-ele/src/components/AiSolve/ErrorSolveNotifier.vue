<script lang="ts" setup>
/**
 * 全局接口异常提示：把原来的 ElMessage.error 升级成带「交给 CallFans AI 解决」按钮的通知。
 * 点击后弹出独立处理面板：提交异常上下文 → CallFans AI 诊断/修复 → 展示结构化报告与待确认操作。
 */
import type { ErrorSolveContext } from './error-solve-bus';

import type { AiIncident, AiIncidentPending } from '#/api/core/ai-incident';

import { computed, h, onBeforeUnmount, onMounted, ref } from 'vue';
import { useRouter } from 'vue-router';

import { Loading } from '@element-plus/icons-vue';
import { ElButton, ElMessage, ElNotification } from 'element-plus';

import {
  confirmAiIncident,
  directFixAiIncident,
  reanalyzeAiIncident,
  submitAiIncident,
  submitAiIncidentFeedback,
} from '#/api/core/ai-incident';
import AiModelSelect from './AiModelSelect.vue';
import { renderMarkdown } from '#/components/AiBot/markdown';

import {
  registerErrorSolve,
  registerErrorSolveDirect,
} from './error-solve-bus';

const router = useRouter();
const visible = ref(false);
const current = ref<ErrorSolveContext | null>(null);
const incident = ref<AiIncident | null>(null);
const busy = ref(false);
const errorText = ref('');
const resolving = ref(false);
const feedbackBusy = ref(false);
const fixing = ref(false);
/** 默认简洁模式（给非技术用户看），可切换到精准分析（技术细节） */
const viewMode = ref<'detailed' | 'simple'>('simple');
const simpleSummaryText = computed(() => {
  const it = incident.value;
  if (!it) return '';
  return (
    it.simpleSummary ||
    it.summary ||
    it.report?.summary ||
    (it.report?.rootCause ? '' : it.reportMarkdown || '')
  );
});
const recommendations = computed(() => {
  const r = incident.value?.report;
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
const nextSteps = computed(() => {
  const r = incident.value?.report;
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
const simpleActions = computed(() => {
  const r = incident.value?.report;
  if (!r) return [];
  const recs = recommendations.value.slice(0, 3).map((rc, i) => ({
    detail: rc.action && rc.action !== rc.title ? rc.action : '',
    tag: i === 0 ? '首选建议' : '备选建议',
    title: rc.title || rc.action || '',
  }));
  if (recs.length > 0) return recs;
  return nextSteps.value.slice(0, 3).map((st) => ({
    detail: st.detail && st.detail !== st.title ? st.detail : '',
    tag: stepTypeLabel(st.type),
    title: st.title || st.detail || '',
  }));
});
const canDirectFix = computed(() => {
  const it = incident.value;
  if (!it || it.notConfigured) return false;
  if (it.status === 'RESOLVED') return false;
  const cls = it.report?.classification || it.classification || '';
  if (cls === 'PURCHASE_OR_PERMISSION' || cls === 'CODE_BUG') return false;
  if ((it.pending?.length ?? 0) > 0) return true;
  if (['NEED_USER_ACTION', 'WAIT_CONFIRM', 'EXTERNAL_WAIT'].includes(cls))
    return true;
  return recommendations.value.some((r) => r.type === 'AI_ACTION');
});
const fixFailureReason = computed(() => {
  const it = incident.value;
  if (!it) return '';
  return (
    it.autoFix?.reason ||
    it.report?.reasonDetail ||
    it.report?.rootCause ||
    it.rootCause ||
    'AI 未能完成修复，请切换到精准分析查看排查过程'
  );
});
async function runDirectFix() {
  if (!incident.value || fixing.value) return;
  fixing.value = true;
  try {
    const res = await directFixAiIncident(incident.value.id);
    incident.value = res;
    if (res.notConfigured) return;
    if (res.autoFix?.success) {
      ElMessage.success('AI 已直接处理完成');
    } else {
      ElMessage.warning(
        `直接解决失败：${res.autoFix?.reason || res.report?.reasonDetail || '请查看失败原因'}`,
      );
    }
  } catch (error: any) {
    ElMessage.error(
      error?.response?.data?.msg || error?.message || '直接解决请求失败',
    );
  } finally {
    fixing.value = false;
  }
}
async function runReanalyze() {
  if (!incident.value || busy.value || fixing.value) return;
  busy.value = true;
  errorText.value = '';
  try {
    const res = await reanalyzeAiIncident(incident.value.id);
    if ((res as any).notConfigured) {
      incident.value = res;
      return;
    }
    incident.value = res;
    viewMode.value = 'simple';
    ElMessage.success('已用当前模型重新分析');
  } catch (error: any) {
    ElMessage.error(
      error?.response?.data?.msg || error?.message || '重新分析失败',
    );
  } finally {
    busy.value = false;
  }
}
let unregister: (() => void) | null = null;
let unregisterDirect: (() => void) | null = null;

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
const REASON_LABEL: Record<string, string> = {
  PERMISSION: '权限不足',
  PURCHASE: '需要购买/开通',
  CONFIG_OR_DATA: '配置或数据缺失',
  EXTERNAL_SERVICE: '外部服务/网络异常',
  UNSUPPORTED: '平台功能不支持',
  NEED_CONFIRM: '等待用户确认',
  AI_INSUFFICIENT: 'AI 信息不足',
  MODEL_ERROR: '超时/模型失败',
  OTHER: '其他',
};

function statusLabel(s?: string) {
  return STATUS_LABEL[s || ''] || s || '-';
}
function reasonLabel(c?: string) {
  return REASON_LABEL[c || ''] || c || '-';
}
const CLASSIFICATION_LABEL: Record<string, string> = {
  AI_FIXED: '已由 AI 解决',
  NEED_USER_ACTION: '需要你按步骤操作',
  PURCHASE_OR_PERMISSION: '需要购买或开通权限',
  EXTERNAL_WAIT: '外部服务异常，需等待/重试',
  CODE_BUG: '疑似代码问题',
  WAIT_CONFIRM: '等待你确认操作',
  AI_ERROR: 'AI 服务暂时异常',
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
  return CLASSIFICATION_LABEL[c || ''] || c || '';
}
function stepTypeLabel(t?: string) {
  return STEP_TYPE_LABEL[t || 'USER_MANUAL'] || '需要你操作';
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

function handleError(ctx: ErrorSolveContext) {
  let n: any;
  n = ElNotification({
    duration: 12_000,
    message: h(
      'div',
      { style: 'display:flex;flex-direction:column;gap:8px;max-width:360px;' },
      [
        h(
          'div',
          { style: 'word-break:break-word;line-height:1.5;' },
          ctx.message,
        ),
        h('div', {}, [
          h(
            ElButton,
            {
              size: 'small',
              type: 'primary',
              onClick: () => {
                n?.close?.();
                openPanel(ctx);
              },
            },
            { default: () => '交给 CallFans AI 解决' },
          ),
        ]),
      ],
    ),
    title: '操作异常',
    type: 'error',
  });
}

function openPanel(ctx: ErrorSolveContext) {
  current.value = ctx;
  incident.value = null;
  errorText.value = '';
  viewMode.value = 'simple';
  visible.value = true;
  void runSolve();
}

async function runSolve() {
  if (!current.value || busy.value) return;
  busy.value = true;
  errorText.value = '';
  try {
    incident.value = await submitAiIncident({
      apiPath: current.value.apiPath,
      bizCode: current.value.bizCode,
      httpStatus: current.value.httpStatus,
      message: current.value.message,
      method: current.value.method,
      pagePath: current.value.pagePath,
      pageTitle: current.value.pageTitle,
      params: current.value.params,
      requestId: current.value.requestId,
      clientLogs: current.value.clientLogs,
      time: current.value.time,
    });
  } catch (error: any) {
    errorText.value =
      error?.response?.data?.msg || error?.message || 'AI 处理请求失败';
  } finally {
    busy.value = false;
  }
}

async function decidePending(action: AiIncidentPending, approve: boolean) {
  if (!incident.value || resolving.value) return;
  resolving.value = true;
  try {
    incident.value = await confirmAiIncident(
      incident.value.id,
      action.id,
      approve,
    );
  } catch (error: any) {
    ElMessage.error(
      error?.response?.data?.msg || error?.message || '确认操作失败',
    );
  } finally {
    resolving.value = false;
  }
}

async function feedback(type: 'FALSE_POSITIVE' | 'RESOLVED' | 'UNRESOLVED') {
  if (!incident.value || feedbackBusy.value) return;
  feedbackBusy.value = true;
  try {
    incident.value = await submitAiIncidentFeedback(incident.value.id, {
      feedback: type,
    });
    ElMessage.success('反馈已保存');
  } catch (error: any) {
    ElMessage.error(
      error?.response?.data?.msg || error?.message || '反馈保存失败',
    );
  } finally {
    feedbackBusy.value = false;
  }
}

function goRecords() {
  visible.value = false;
  void router.push('/platform/aiIncident');
}

function openPurchase() {
  const url =
    incident.value?.purchaseUrl || 'https://account.callfansai.com/#/api-key';
  window.open(url, '_blank', 'noopener');
}

onMounted(() => {
  unregister = registerErrorSolve(handleError);
  unregisterDirect = registerErrorSolveDirect(openPanel);
});
onBeforeUnmount(() => {
  unregister?.();
  unregisterDirect?.();
});
</script>

<template>
  <el-dialog
    v-model="visible"
    append-to-body
    class="ai-solve-dialog"
    :close-on-click-modal="false"
    title="CallFans AI 异常处理"
    width="760px"
  >
    <div v-if="current" class="solve-wrap">
      <div class="solve-ctx">
        <div class="solve-ctx-msg"><b>异常：</b>{{ current.message }}</div>
        <div class="solve-ctx-meta">
          <span v-if="current.pagePath">页面：{{ current.pagePath }}</span>
          <template v-if="viewMode === 'detailed'">
            <span v-if="current.apiPath">
              {{ current.method }} {{ current.apiPath }}
            </span>
            <span v-if="current.requestId">
              请求 ID：{{ current.requestId }}
            </span>
          </template>
        </div>
      </div>

      <div v-if="busy" class="solve-progress">
        <el-steps align-center :active="1" finish-status="success">
          <el-step title="收集异常上下文" />
          <el-step description="正在查询平台状态并诊断" title="CallFans AI 分析处理" />
          <el-step title="生成处理报告" />
        </el-steps>
        <div class="solve-busy">
          <el-icon class="is-loading"><Loading /></el-icon>
          CallFans AI 正在处理，请稍候…
        </div>
      </div>

      <el-alert
        v-else-if="errorText && !incident"
        :closable="false"
        :title="errorText"
        show-icon
        type="error"
      />

      <div v-else-if="incident?.notConfigured" class="solve-purchase">
        <el-result
          icon="warning"
          sub-title="没有检测到可用的 CallFans AI 服务，暂时无法让 AI 自动处理这个异常。"
          title="需要先购买 CallFans AI"
        >
          <template #extra>
            <el-button type="primary" @click="openPurchase">
              去 CallFans 平台购买
            </el-button>
            <el-button @click="visible = false">关闭</el-button>
          </template>
        </el-result>
        <div class="solve-purchase-tip">
          <p>{{ incident.message }}</p>
          <p>
            购买/开通后，请打开右下角 AI 机器人 → 齿轮「模型配置」，填写 CallFans AI 的
            API Key 并选择模型；企业账号请确认平台已分配可用模型。完成后重新点击「交给
            CallFans AI 解决」即可。
          </p>
        </div>
      </div>

      <template v-else-if="incident">
        <div class="solve-result-head">
          <el-tag :type="STATUS_TYPE[incident.status] || 'info'" effect="dark">
            {{ statusLabel(incident.status) }}
          </el-tag>
          <el-tag v-if="incident.reasonCategory" effect="plain" type="warning">
            {{ reasonLabel(incident.reasonCategory) }}
          </el-tag>
          <el-tag
            v-if="incident.report?.classification"
            :type="CLASSIFICATION_TYPE[incident.report.classification] || 'info'"
            effect="plain"
          >
            {{ classificationLabel(incident.report.classification) }}
          </el-tag>
          <template v-if="viewMode === 'detailed'">
            <span v-if="incident.modelName" class="solve-meta">
              模型：{{ incident.modelName }}
            </span>
            <span v-if="incident.costMs != null" class="solve-meta">
              耗时：{{ (incident.costMs / 1000).toFixed(1) }}s
            </span>
          </template>
          <span class="solve-mode-spacer"></span>
          <el-radio-group v-model="viewMode" size="small">
            <el-radio-button value="simple">简洁说明</el-radio-button>
            <el-radio-button value="detailed">精准分析</el-radio-button>
          </el-radio-group>
        </div>

        <div class="solve-ai-bar">
          <AiModelSelect show-label :width="190" />
          <el-button
            :disabled="busy || fixing"
            size="small"
            @click="runReanalyze"
          >
            用当前模型重新分析
          </el-button>
          <span class="solve-ai-hint">
            切换模型后可重新分析这个异常，报告随后更新
          </span>
        </div>

        <div
          v-if="canDirectFix || incident.autoFix?.attempted"
          class="solve-direct"
        >
          <el-alert
            v-if="incident.autoFix?.attempted && incident.autoFix.success"
            :closable="false"
            description="修复操作已执行并验证通过。"
            show-icon
            title="AI 已直接处理完成"
            type="success"
          />
          <el-alert
            v-else-if="incident.autoFix?.attempted && !incident.autoFix.success"
            :closable="false"
            :description="'失败原因：' + fixFailureReason"
            show-icon
            title="直接解决失败"
            type="error"
          />
          <el-button
            v-if="canDirectFix"
            :loading="fixing"
            type="primary"
            @click="runDirectFix"
          >
            {{ incident.autoFix?.attempted ? '重新直接解决' : '直接解决（AI 自动处理）' }}
          </el-button>
          <span v-if="canDirectFix" class="solve-direct-hint">
            点击后由 CallFans AI 直接执行修复操作（会自动确认必要的写操作），处理失败会显示原因。
          </span>
        </div>

        <template v-if="viewMode === 'simple'">
          <div v-if="simpleSummaryText" class="solve-simple-summary">
            {{ simpleSummaryText }}
          </div>
          <div
            v-if="incident.report?.classification === 'CODE_BUG'"
            class="solve-bug-alert"
          >
            这可能是软件代码层面的问题，请把本报告（含请求 ID 和说明）复制反馈给开发人员；可先按建议临时规避。
          </div>
          <div v-if="simpleActions.length > 0" class="solve-recommend">
            <span class="solve-label">建议下一步</span>
            <div
              v-for="(item, i) in simpleActions"
              :key="i"
              class="solve-rec-card"
            >
              <div class="solve-rec-head">
                <el-tag
                  :type="i === 0 ? 'primary' : 'info'"
                  effect="plain"
                  size="small"
                >
                  {{ item.tag }}
                </el-tag>
                <strong>{{ item.title }}</strong>
              </div>
              <div v-if="item.detail" class="solve-rec-line">
                {{ item.detail }}
              </div>
            </div>
          </div>
          <div class="solve-mode-hint">
            需要查看根因、日志和排查过程？点击右上角「精准分析」。
          </div>
        </template>

        <template v-else>
          <div
            v-if="incident.simpleReportMarkdown"
            class="solve-markdown ai-md"
            v-html="renderMarkdown(incident.simpleReportMarkdown)"
          ></div>
          <div v-if="incident.steps && incident.steps.length > 0" class="solve-steps">
            <span class="solve-label">处理步骤</span>
            <el-tag
              v-for="(s, i) in incident.steps"
              :key="i"
              :type="s.ok ? 'info' : 'danger'"
              effect="plain"
              size="small"
            >
              {{ s.tool }}<template v-if="!s.ok">：{{ s.message }}</template>
            </el-tag>
          </div>

          <div v-if="incident.report" class="solve-structured">
            <div v-if="incident.report.rootCause" class="solve-section">
              <span class="solve-label">根因</span>
              <p>{{ incident.report.rootCause }}</p>
            </div>
            <div v-if="incident.report.reasonDetail" class="solve-section">
              <span class="solve-label">
                {{ incident.status === 'RESOLVED' ? '验证依据' : '未解决原因' }}
              </span>
              <p>{{ incident.report.reasonDetail }}</p>
            </div>
            <div v-if="incident.report.actions?.length" class="solve-section">
              <span class="solve-label">已执行动作</span>
              <ul>
                <li v-for="(a, i) in incident.report.actions" :key="i">{{ a }}</li>
              </ul>
            </div>
            <div v-if="incident.report.verification" class="solve-section">
              <span class="solve-label">验证结果</span>
              <p>{{ incident.report.verification }}</p>
            </div>
            <div v-if="incident.report.suggestions?.length" class="solve-section">
              <span class="solve-label">后续建议</span>
              <ul>
                <li v-for="(s, i) in incident.report.suggestions" :key="i">{{ s }}</li>
              </ul>
            </div>
          </div>

          <div
            v-if="incident.report?.codeBugEvidence"
            class="solve-bug-evidence"
          >
            <span class="solve-label">代码 Bug 证据</span>
            <pre>{{ incident.report.codeBugEvidence }}</pre>
          </div>

          <div v-if="recommendations.length > 0" class="solve-recommend">
            <span class="solve-label">建议方案</span>
            <div
              v-for="(rc, i) in recommendations"
              :key="i"
              class="solve-rec-card"
            >
              <div class="solve-rec-head">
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
                class="solve-rec-line"
              >
                {{ rc.action }}
              </div>
              <div v-if="rc.reason" class="solve-rec-line">
                依据：{{ rc.reason }}
              </div>
              <div v-if="rc.expected" class="solve-rec-line">
                预期：{{ rc.expected }}
              </div>
              <div v-if="rc.fallback" class="solve-rec-line">
                无效时：{{ rc.fallback }}
              </div>
            </div>
          </div>

          <div v-if="nextSteps.length > 0" class="solve-next">
            <span class="solve-label">下一步操作</span>
            <ol>
              <li v-for="(st, i) in nextSteps" :key="i" class="solve-next-step">
                <div class="solve-next-title">
                  <el-tag size="small" effect="plain">{{ stepTypeLabel(st.type) }}</el-tag>
                  <strong>{{ st.title }}</strong>
                </div>
                <div v-if="st.detail && st.detail !== st.title" class="solve-next-detail">
                  {{ st.detail }}
                </div>
              </li>
            </ol>
          </div>

          <div
            v-if="incident.reportMarkdown"
            class="solve-markdown ai-md"
            v-html="renderMarkdown(incident.reportMarkdown)"
          ></div>
        </template>

        <div
          v-for="a in incident.pending || []"
          :key="a.id"
          class="solve-pending"
        >
          <div class="solve-pending-title">
            需要你确认：{{ a.tool }}
          </div>
          <dl>
            <template v-for="(v, k) in a.details" :key="k">
              <dt>{{ detailLabel(String(k)) }}</dt>
              <dd>{{ v }}</dd>
            </template>
          </dl>
          <details class="solve-args">
            <summary>查看参数</summary>
            <pre>{{ JSON.stringify(a.args, null, 2) }}</pre>
          </details>
          <div class="solve-pending-actions">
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



        <div class="solve-feedback">
          <span class="solve-label">这个结果正确吗？</span>
          <el-tag v-if="incident.userFeedback" effect="plain" type="info">
            已反馈：{{
              incident.userFeedback === 'RESOLVED'
                ? '已解决'
                : incident.userFeedback === 'FALSE_POSITIVE'
                  ? '误报'
                  : '未解决'
            }}
          </el-tag>
          <template v-else>
            <el-button
              :disabled="feedbackBusy"
              size="small"
              type="success"
              plain
              @click="feedback('RESOLVED')"
            >
              标记已解决
            </el-button>
            <el-button
              :disabled="feedbackBusy"
              size="small"
              type="warning"
              plain
              @click="feedback('UNRESOLVED')"
            >
              标记未解决
            </el-button>
            <el-button
              :disabled="feedbackBusy"
              size="small"
              plain
              @click="feedback('FALSE_POSITIVE')"
            >
              标记误报
            </el-button>
          </template>
        </div>
      </template>
    </div>

    <template #footer>
      <el-button v-if="!incident?.notConfigured" @click="goRecords">
        查看全部处理记录
      </el-button>
      <el-button type="primary" @click="visible = false">关闭</el-button>
    </template>
  </el-dialog>
</template>

<style scoped>
.solve-wrap {
  display: flex;
  flex-direction: column;
  gap: 12px;
}
.solve-purchase {
  display: flex;
  flex-direction: column;
  gap: 8px;
}
.solve-purchase-tip {
  padding: 10px 12px;
  border-radius: 8px;
  background: var(--el-fill-color-light);
  color: var(--el-text-color-secondary);
  font-size: 13px;
  line-height: 1.6;
}
.solve-purchase-tip p {
  margin: 0 0 4px;
}
.solve-ctx {
  padding: 10px 12px;
  background: var(--el-fill-color-light);
  border-radius: 8px;
  font-size: 13px;
}
.solve-ctx-msg {
  line-height: 1.5;
  word-break: break-word;
}
.solve-ctx-meta {
  display: flex;
  flex-wrap: wrap;
  gap: 4px 14px;
  margin-top: 4px;
  color: var(--el-text-color-secondary);
  font-size: 12px;
  word-break: break-all;
}
.solve-progress {
  padding: 18px 0 6px;
}
.solve-busy {
  display: flex;
  gap: 8px;
  align-items: center;
  justify-content: center;
  margin-top: 18px;
  color: var(--el-text-color-secondary);
  font-size: 13px;
}
.solve-result-head {
  display: flex;
  flex-wrap: wrap;
  gap: 8px;
  align-items: center;
}
.solve-meta {
  color: var(--el-text-color-secondary);
  font-size: 12px;
}
.solve-mode-spacer {
  flex: 1;
}
.solve-simple-summary {
  padding: 10px 12px;
  border-radius: 8px;
  background: var(--el-color-primary-light-9);
  font-size: 14px;
  line-height: 1.65;
  word-break: break-word;
}
.solve-mode-hint {
  color: var(--el-text-color-secondary);
  font-size: 12px;
}
.solve-recommend {
  display: flex;
  flex-direction: column;
  gap: 8px;
}
.solve-rec-card {
  padding: 10px 12px;
  border: 1px solid var(--el-border-color-lighter);
  border-radius: 8px;
  background: var(--el-fill-color-lighter);
  display: flex;
  flex-direction: column;
  gap: 4px;
}
.solve-rec-head {
  display: flex;
  flex-wrap: wrap;
  gap: 6px;
  align-items: center;
  font-size: 13px;
}
.solve-rec-line {
  font-size: 13px;
  line-height: 1.55;
  word-break: break-word;
}
.solve-next {
  display: flex;
  flex-direction: column;
  gap: 6px;
}
.solve-next ol {
  padding-left: 20px;
  margin: 0;
  display: flex;
  flex-direction: column;
  gap: 8px;
}
.solve-next-title {
  display: flex;
  flex-wrap: wrap;
  gap: 6px;
  align-items: center;
  font-size: 13px;
}
.solve-next-detail {
  margin-top: 2px;
  color: var(--el-text-color-regular);
  font-size: 13px;
  line-height: 1.55;
  white-space: pre-wrap;
  word-break: break-word;
}
.solve-bug-alert {
  padding: 8px 10px;
  border-radius: 8px;
  background: var(--el-color-danger-light-9);
  color: var(--el-color-danger);
  font-size: 13px;
  line-height: 1.55;
}
.solve-bug-evidence {
  padding: 8px 10px;
  border-radius: 8px;
  background: var(--el-fill-color-lighter);
}
.solve-bug-evidence pre {
  margin: 4px 0 0;
  font-size: 12px;
  white-space: pre-wrap;
  word-break: break-word;
}
.solve-label {
  color: var(--el-text-color-secondary);
  font-size: 12px;
  font-weight: 600;
}
.solve-steps {
  display: flex;
  flex-wrap: wrap;
  gap: 6px;
  align-items: center;
}
.solve-structured {
  display: flex;
  flex-direction: column;
  gap: 8px;
  padding: 10px 12px;
  background: var(--el-fill-color-lighter);
  border-radius: 8px;
}
.solve-section p {
  margin: 3px 0 0;
  white-space: pre-wrap;
  word-break: break-word;
  font-size: 13px;
  line-height: 1.55;
}
.solve-section ul {
  padding-left: 18px;
  margin: 3px 0 0;
  font-size: 13px;
  line-height: 1.55;
}
.solve-pending {
  padding: 10px 12px;
  background: var(--el-color-warning-light-9);
  border: 1px solid var(--el-color-warning-light-5);
  border-radius: 8px;
  font-size: 13px;
}
.solve-pending-title {
  margin-bottom: 4px;
  font-weight: 600;
}
.solve-pending dl {
  display: grid;
  grid-template-columns: auto 1fr;
  gap: 2px 10px;
  margin: 0;
}
.solve-pending dt {
  color: var(--el-text-color-secondary);
}
.solve-pending dd {
  margin: 0;
  word-break: break-all;
}
.solve-args {
  margin-top: 6px;
  color: var(--el-text-color-secondary);
  font-size: 12px;
}
.solve-args pre {
  margin: 4px 0 0;
  white-space: pre-wrap;
}
.solve-pending-actions {
  display: flex;
  gap: 8px;
  margin-top: 8px;
}
.solve-markdown {
  padding: 10px 12px;
  overflow: auto;
  background: var(--el-bg-color);
  border: 1px solid var(--el-border-color-lighter);
  border-radius: 8px;
  font-size: 13px;
  line-height: 1.6;
}
.solve-feedback {
  display: flex;
  flex-wrap: wrap;
  gap: 8px;
  align-items: center;
  padding-top: 4px;
}

.solve-ai-bar {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: 8px;
}
.solve-ai-hint {
  color: var(--el-text-color-secondary);
  font-size: 12px;
}
.solve-direct {
  display: flex;
  flex-direction: column;
  align-items: flex-start;
  gap: 8px;
}
.solve-direct :deep(.el-alert) {
  width: 100%;
}
.solve-direct-hint {
  color: var(--el-text-color-secondary);
  font-size: 12px;
}
</style>

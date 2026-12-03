<script lang="ts" setup>
/**
 * 飞书管理（对应 platform「配置中心 · 飞书通知」）：
 * 渠道通知 = 左侧渠道列表 + 渠道配置 / 事件与规则 / 发送记录；应用配置 = 飞书应用凭证。
 * 数据全部存本机；Webhook、签名密钥、App Secret 保存后不可查看，只能覆盖。
 * 「发送消息」「重发」会真的向飞书群发消息，只在用户点击并确认后才执行。
 */
import type {
  NotifyAppConfig,
  NotifyChannel,
  NotifyEventDef,
  NotifyLog,
  NotifyLogStatus,
  NotifyRetryPolicy,
} from '#/api';

import { computed, onMounted, reactive, ref, watch } from 'vue';

import { Delete, Promotion } from '@element-plus/icons-vue';
import { ElMessage, ElMessageBox } from 'element-plus';

import {
  deleteNotifyChannelApi,
  getNotifyAppConfigApi,
  getNotifyChannelsApi,
  getNotifyEventsApi,
  getNotifyLogPageApi,
  resendNotifyLogApi,
  saveNotifyAppConfigApi,
  saveNotifyChannelApi,
  saveNotifyRulesApi,
  testNotifyChannelApi,
} from '#/api';

defineOptions({ name: 'PlatformFeishu' });

const WEBHOOK_PREFIX = 'https://open.feishu.cn/open-apis/bot/v2/hook/';
const THROTTLE_OPTIONS = [
  { label: '不聚合', value: 0 },
  { label: '5 分钟内同类事件合并', value: 300 },
  { label: '30 分钟', value: 1800 },
];
const RETRY_OPTIONS: { label: string; value: NotifyRetryPolicy }[] = [
  { label: '不重试', value: 'NONE' },
  { label: '指数退避 3 次', value: 'BACKOFF_3' },
];
const LOG_STATUS: Record<
  number,
  { label: string; type: 'danger' | 'info' | 'success' | 'warning' }
> = {
  0: { label: '待发送', type: 'info' },
  1: { label: '成功', type: 'success' },
  2: { label: '失败', type: 'danger' },
  3: { label: '静默丢弃', type: 'warning' },
};
/** 卡片预览用的示例值（仅示意，真实卡片由后端按模板渲染） */
const SAMPLE: Record<string, string> = {
  cost: '¥86.40',
  deviceNo: 'CP-0231',
  digestDate: '2026-11-25',
  errorCode: '401 invalid_api_key',
  missingItem: '模型凭证',
  occurredAt: '2026-11-25 14:02:11',
  reason: '脚本超时',
  scriptName: 'AI 文案生成',
  successRate: '97.2%',
  taskCount: '1,284',
  taskId: '#88213',
};

const topTab = ref('channelNotify');
const mainTab = ref('channel');
const events = ref<NotifyEventDef[]>([]);
const channels = ref<NotifyChannel[]>([]);
const listLoading = ref(false);
const selectedId = ref('');
const dirty = ref(false);
const testingId = ref('');
const createVisible = ref(false);

const selected = computed(
  () => channels.value.find((c) => c.id === selectedId.value) ?? null,
);
const previewCode = ref('');
const previewEvent = computed(
  () =>
    events.value.find((e) => e.code === previewCode.value) ??
    events.value[0] ??
    null,
);
function levelTag(l: string) {
  if (l === 'P0') return 'danger';
  return l === 'P1' ? 'warning' : 'info';
}

async function loadEvents() {
  try {
    events.value = await getNotifyEventsApi();
  } catch {
    events.value = [];
  }
}

async function loadChannels() {
  listLoading.value = true;
  try {
    channels.value = await getNotifyChannelsApi();
    if (!channels.value.some((c) => c.id === selectedId.value)) {
      selectedId.value = channels.value[0]?.id ?? '';
    }
  } catch {
    channels.value = [];
  } finally {
    listLoading.value = false;
  }
}

async function confirmLeave() {
  if (!dirty.value) return true;
  try {
    await ElMessageBox.confirm('当前修改尚未保存，确定离开？', '提示', {
      type: 'warning',
    });
    dirty.value = false;
    return true;
  } catch {
    return false;
  }
}

async function pick(id: string) {
  if (id === selectedId.value) {
    mainTab.value = 'channel';
    return;
  }
  if (!(await confirmLeave())) return;
  selectedId.value = id;
  mainTab.value = 'channel';
}

// ---------------- 渠道表单 ----------------
const formRef = ref();
const form = reactive({
  id: '',
  name: '',
  webhookUrl: '',
  signSecret: '',
  status: 1 as 0 | 1,
});
const showWebhook = ref(false);
const saving = ref(false);
let syncing = false;

const formRules = {
  name: [
    { message: '请输入渠道名称', required: true, trigger: 'blur' },
    { max: 30, message: '最多 30 个字', trigger: 'blur' },
  ],
  signSecret: [{ max: 64, message: '最多 64 个字符', trigger: 'blur' }],
  webhookUrl: [
    {
      trigger: 'blur',
      validator: (_r: unknown, v: string, cb: (e?: Error) => void) => {
        const t = (v || '').trim();
        if (!form.id && !t) return cb(new Error('请粘贴 Webhook 地址'));
        if (t && !t.startsWith(WEBHOOK_PREFIX))
          return cb(new Error('地址不像飞书机器人 Webhook，请检查'));
        cb();
      },
    },
  ],
};

function fillForm(c: NotifyChannel | null) {
  syncing = true;
  form.id = c?.id ?? '';
  form.name = c?.name ?? '';
  form.webhookUrl = '';
  form.signSecret = '';
  form.status = c?.status ?? 1;
  showWebhook.value = false;
  formRef.value?.clearValidate?.();
  void Promise.resolve().then(() => {
    syncing = false;
  });
}
watch(selected, (c) => fillForm(c), { immediate: true });
watch(
  form,
  () => {
    if (!syncing && !createVisible.value) dirty.value = true;
  },
  { deep: true },
);

async function saveChannel() {
  const ok = await formRef.value?.validate().catch(() => false);
  if (!ok) return;
  saving.value = true;
  try {
    const id = await saveNotifyChannelApi({
      id: form.id || undefined,
      name: form.name.trim(),
      scope: 'INTERNAL',
      signSecret: form.signSecret || undefined,
      status: form.status,
      webhookUrl: form.webhookUrl.trim() || undefined,
    });
    ElMessage.success('渠道已保存');
    dirty.value = false;
    selectedId.value = id;
    await loadChannels();
    fillForm(selected.value);
  } catch {
    // 业务错误已由请求拦截器提示
  } finally {
    saving.value = false;
  }
}

async function removeChannel(c: NotifyChannel) {
  try {
    await ElMessageBox.confirm('删除该渠道？规则将一并失效。', '删除渠道', {
      confirmButtonText: '删除',
      type: 'warning',
    });
  } catch {
    return;
  }
  try {
    await deleteNotifyChannelApi(c.id);
    ElMessage.success('已删除');
    dirty.value = false;
    if (selectedId.value === c.id) selectedId.value = '';
    await loadChannels();
  } catch {
    // 已提示
  }
}

async function testSend(c: NotifyChannel) {
  if (testingId.value) return;
  try {
    await ElMessageBox.confirm(
      `将向飞书群「${c.name}」真实发送一条测试消息，确认发送？`,
      '发送测试消息',
      { confirmButtonText: '发送', type: 'info' },
    );
  } catch {
    return;
  }
  testingId.value = c.id;
  try {
    await testNotifyChannelApi(c.id);
    ElMessage.success('测试消息已发送，请查看飞书群');
  } catch {
    // 失败原因（含飞书原文）已由拦截器提示
  } finally {
    testingId.value = '';
    await loadChannels();
    if (mainTab.value === 'log' && selectedId.value === c.id) void loadLogs();
  }
}

// ---------------- 新建渠道 ----------------
const createRef = ref();
const createForm = reactive({
  name: '',
  webhookUrl: '',
  signSecret: '',
  status: 1 as 0 | 1,
});
const createShow = ref(false);
const creating = ref(false);

function openCreate() {
  createForm.name = '';
  createForm.webhookUrl = '';
  createForm.signSecret = '';
  createForm.status = 1;
  createShow.value = false;
  createVisible.value = true;
  void Promise.resolve().then(() => createRef.value?.clearValidate?.());
}

const createRules = {
  name: formRules.name,
  signSecret: formRules.signSecret,
  webhookUrl: [
    {
      trigger: 'blur',
      validator: (_r: unknown, v: string, cb: (e?: Error) => void) => {
        const t = (v || '').trim();
        if (!t) return cb(new Error('请粘贴 Webhook 地址'));
        if (!t.startsWith(WEBHOOK_PREFIX))
          return cb(new Error('地址不像飞书机器人 Webhook，请检查'));
        cb();
      },
    },
  ],
};

async function createChannel() {
  const ok = await createRef.value?.validate().catch(() => false);
  if (!ok) return;
  creating.value = true;
  try {
    const id = await saveNotifyChannelApi({
      name: createForm.name.trim(),
      scope: 'INTERNAL',
      signSecret: createForm.signSecret || undefined,
      status: createForm.status,
      webhookUrl: createForm.webhookUrl.trim(),
    });
    ElMessage.success('渠道已保存');
    createVisible.value = false;
    dirty.value = false;
    selectedId.value = id;
    await loadChannels();
    mainTab.value = 'rule';
  } catch {
    // 已提示
  } finally {
    creating.value = false;
  }
}

// ---------------- 事件与规则 ----------------
const rule = reactive({
  eventCodes: [] as string[],
  quietHours: '',
  retryPolicy: 'BACKOFF_3' as NotifyRetryPolicy,
  throttleSeconds: 300,
});
const ruleSaving = ref(false);
let ruleSyncing = false;

watch(
  selected,
  (c) => {
    ruleSyncing = true;
    rule.eventCodes = [...(c?.eventCodes ?? [])];
    rule.retryPolicy = c?.retryPolicy ?? 'BACKOFF_3';
    rule.throttleSeconds = c?.throttleSeconds ?? 300;
    rule.quietHours = c?.quietHours ?? '';
    void Promise.resolve().then(() => {
      ruleSyncing = false;
    });
  },
  { immediate: true },
);
watch(
  rule,
  () => {
    if (!ruleSyncing) dirty.value = true;
  },
  { deep: true },
);

async function saveRules() {
  const c = selected.value;
  if (!c) return ElMessage.warning('请先保存渠道');
  if (rule.eventCodes.length === 0)
    return ElMessage.warning('请至少订阅一个事件');
  const quiet = rule.quietHours.trim();
  if (
    quiet &&
    !/^(?:[01]\d|2[0-3]):[0-5]\d-(?:[01]\d|2[0-3]):[0-5]\d$/.test(quiet)
  ) {
    return ElMessage.warning('静默时段格式应为 HH:mm-HH:mm，例如 23:00-08:00');
  }
  ruleSaving.value = true;
  try {
    await saveNotifyRulesApi({
      channelId: c.id,
      eventCodes: [...rule.eventCodes],
      quietHours: quiet || null,
      retryPolicy: rule.retryPolicy,
      throttleSeconds: Number(rule.throttleSeconds),
    });
    ElMessage.success('规则已保存');
    dirty.value = false;
    await loadChannels();
  } catch {
    // 已提示
  } finally {
    ruleSaving.value = false;
  }
}

// ---------------- 发送记录 ----------------
const logs = ref<NotifyLog[]>([]);
const logTotal = ref(0);
const logLoading = ref(false);
const logQuery = reactive({
  current: 1,
  eventCode: undefined as string | undefined,
  range: [] as string[],
  size: 20,
  status: undefined as NotifyLogStatus | undefined,
});

async function loadLogs() {
  if (!selectedId.value) {
    logs.value = [];
    logTotal.value = 0;
    return;
  }
  logLoading.value = true;
  try {
    const page = await getNotifyLogPageApi({
      channelId: selectedId.value,
      current: logQuery.current,
      endTime: logQuery.range?.[1],
      eventCode: logQuery.eventCode,
      size: logQuery.size,
      startTime: logQuery.range?.[0],
      status: logQuery.status,
    });
    logs.value = page?.records ?? [];
    logTotal.value = page?.total ?? 0;
  } catch {
    logs.value = [];
    logTotal.value = 0;
  } finally {
    logLoading.value = false;
  }
}
function searchLogs() {
  logQuery.current = 1;
  void loadLogs();
}
function resetLogs() {
  logQuery.eventCode = undefined;
  logQuery.status = undefined;
  logQuery.range = [];
  searchLogs();
}
async function resend(row: NotifyLog) {
  try {
    await ElMessageBox.confirm(
      '将向飞书群重新发送这条消息，确认重发？',
      '重发',
      { confirmButtonText: '重发', type: 'info' },
    );
  } catch {
    return;
  }
  try {
    await resendNotifyLogApi(row.id);
    ElMessage.success('已重新发送');
  } catch {
    // 已提示
  } finally {
    void loadLogs();
  }
}
watch(selectedId, () => {
  logQuery.current = 1;
  if (mainTab.value === 'log') void loadLogs();
});
watch(mainTab, (t) => {
  if (t === 'log') void loadLogs();
});

// ---------------- 应用配置 ----------------
const app = ref<NotifyAppConfig>({
  appId: '',
  appSecretMask: '',
  hasAppSecret: false,
});
const appForm = reactive({ appId: '', appSecret: '' });
const appSaving = ref(false);

async function loadApp() {
  try {
    app.value = await getNotifyAppConfigApi();
    appForm.appId = app.value.appId;
    appForm.appSecret = '';
  } catch {
    // 已提示
  }
}
async function saveApp() {
  appSaving.value = true;
  try {
    await saveNotifyAppConfigApi({
      appId: appForm.appId.trim(),
      appSecret: appForm.appSecret.trim() || undefined,
    });
    ElMessage.success('已保存');
    await loadApp();
  } catch {
    // 已提示
  } finally {
    appSaving.value = false;
  }
}

onMounted(() => {
  void loadEvents();
  void loadChannels();
  void loadApp();
});
</script>

<template>
  <div class="fs">
    <el-tabs v-model="topTab" type="card">
      <el-tab-pane label="渠道通知" name="channelNotify">
        <div class="fs-body">
          <aside class="side">
            <div class="side-head">
              <span>通知渠道</span>
              <el-button link type="primary" @click="openCreate">
                + 新建
              </el-button>
            </div>
            <div v-loading="listLoading" class="side-list">
              <div
                v-for="c in channels"
                :key="c.id"
                class="side-item"
                :class="[{ active: c.id === selectedId }]"
                @click="pick(c.id)"
              >
                <span class="dot" :class="[{ off: c.status === 0 }]"></span>
                <div class="side-meta">
                  <div class="side-name">{{ c.name }}</div>
                  <div class="side-sub">
                    {{ c.eventCodes?.length ?? 0 }} 个事件 · 今日
                    {{ c.todayCount ?? 0 }} 条
                  </div>
                </div>
                <div class="side-actions" @click.stop>
                  <el-tooltip
                    content="发送消息"
                    placement="top"
                    :show-after="300"
                  >
                    <el-button
                      link
                      :icon="Promotion"
                      aria-label="发送消息"
                      :loading="testingId === c.id"
                      @click="testSend(c)"
                    />
                  </el-tooltip>
                  <el-tooltip
                    content="删除渠道"
                    placement="top"
                    :show-after="300"
                  >
                    <el-button
                      link
                      type="danger"
                      :icon="Delete"
                      aria-label="删除渠道"
                      @click="removeChannel(c)"
                    />
                  </el-tooltip>
                </div>
              </div>
              <el-empty
                v-if="!listLoading && channels.length === 0"
                :image-size="60"
                description="还没有通知渠道"
              >
                <el-button type="primary" @click="openCreate">
                  新建渠道
                </el-button>
              </el-empty>
            </div>
          </aside>

          <section class="main">
            <el-tabs v-model="mainTab">
              <el-tab-pane label="渠道配置" name="channel">
                <div class="pane">
                  <div class="panel">
                    <el-form
                      v-if="selected"
                      ref="formRef"
                      :model="form"
                      :rules="formRules"
                      label-width="auto"
                    >
                      <el-form-item label="渠道名称" prop="name">
                        <el-input
                          v-model="form.name"
                          maxlength="30"
                          placeholder="如：内部告警群"
                        />
                      </el-form-item>
                      <el-form-item label="Webhook" prop="webhookUrl">
                        <el-input
                          v-model="form.webhookUrl"
                          :type="showWebhook ? 'text' : 'password'"
                          autocomplete="new-password"
                          name="feishu-webhook-url"
                          :placeholder="`留空表示不修改（当前：${selected.webhookMask}）`"
                        >
                          <template #append>
                            <el-button @click="showWebhook = !showWebhook">
                              {{ showWebhook ? '隐藏' : '显示' }}
                            </el-button>
                          </template>
                        </el-input>
                        <div class="hint">
                          群设置 → 群机器人 → 添加机器人 → 自定义机器人，复制
                          Webhook 地址。保存后旧地址不可恢复。
                        </div>
                      </el-form-item>
                      <el-form-item label="签名密钥" prop="signSecret">
                        <el-input
                          v-model="form.signSecret"
                          type="password"
                          autocomplete="new-password"
                          name="feishu-sign-secret"
                          :placeholder="
                            selected.hasSignSecret
                              ? '已配置，留空表示不修改'
                              : '可选，机器人开启签名校验时必填'
                          "
                        />
                        <div class="hint">
                          密钥不会被接口返回，只能覆盖不能查看；开启「签名校验」的机器人必须配置，否则消息会被拒绝。
                        </div>
                      </el-form-item>
                      <el-form-item label="用途">
                        <el-radio-group model-value="INTERNAL" disabled>
                          <el-radio value="INTERNAL">内部运营群</el-radio>
                        </el-radio-group>
                      </el-form-item>
                      <el-form-item label="启用状态">
                        <el-switch
                          v-model="form.status"
                          :active-value="1"
                          :inactive-value="0"
                        />
                        <div class="hint inline">停用后规则保留，但不发送</div>
                      </el-form-item>
                      <div class="footer">
                        <el-button
                          :loading="testingId === selected.id"
                          @click="testSend(selected)"
                        >
                          发送消息
                        </el-button>
                        <el-button
                          type="primary"
                          :loading="saving"
                          @click="saveChannel"
                        >
                          保存
                        </el-button>
                      </div>
                    </el-form>
                    <el-empty
                      v-else
                      :image-size="70"
                      description="在左侧选择一个渠道，或新建"
                    >
                      <el-button type="primary" @click="openCreate">
                        新建渠道
                      </el-button>
                    </el-empty>
                  </div>

                  <div class="panel">
                    <div class="panel-title">消息卡片预览</div>
                    <template v-if="previewEvent">
                      <div class="tip">
                        示例数据，实际发送时由后端按模板渲染
                      </div>
                      <el-select
                        v-model="previewCode"
                        size="small"
                        class="ev-select"
                        placeholder="选择事件"
                      >
                        <el-option
                          v-for="e in events"
                          :key="e.code"
                          :label="e.name"
                          :value="e.code"
                        />
                      </el-select>
                      <div class="fcard">
                        <div class="hd">
                          <span>{{ previewEvent.name }}</span>
                          <span class="lvl" :class="[previewEvent.level]">{{
                            previewEvent.level
                          }}</span>
                        </div>
                        <div class="bd">
                          <div
                            v-for="f in previewEvent.fields"
                            :key="f.key"
                            class="kv"
                          >
                            <span class="k">{{ f.label }}</span>
                            <span class="v">{{ SAMPLE[f.key] ?? '—' }}</span>
                          </div>
                        </div>
                      </div>
                    </template>
                  </div>
                </div>
              </el-tab-pane>

              <el-tab-pane label="事件与规则" name="rule">
                <div class="panel">
                  <el-empty
                    v-if="!selected"
                    :image-size="70"
                    description="请先在左侧选择或新建渠道"
                  />
                  <template v-else>
                    <div class="section-title">订阅事件</div>
                    <div class="section-desc">
                      勾选后会推送到当前渠道。默认不勾选，避免一上线就刷屏。
                    </div>
                    <el-checkbox-group
                      v-model="rule.eventCodes"
                      class="event-group"
                    >
                      <div v-for="e in events" :key="e.code" class="event-item">
                        <el-checkbox :value="e.code" />
                        <div class="event-meta">
                          <div class="event-name">
                            {{ e.name }}
                            <el-tag size="small" :type="levelTag(e.level)">
                              {{ e.level }}
                            </el-tag>
                          </div>
                          <div class="event-desc">{{ e.description }}</div>
                          <div class="event-code">{{ e.code }}</div>
                        </div>
                      </div>
                    </el-checkbox-group>

                    <div class="section-title mt">发送策略</div>
                    <div class="section-desc">
                      故障时最容易把群刷爆，聚合与静默是必需品。
                    </div>
                    <el-form label-width="auto">
                      <el-form-item label="聚合窗口">
                        <el-select
                          v-model="rule.throttleSeconds"
                          style="width: 280px"
                        >
                          <el-option
                            v-for="o in THROTTLE_OPTIONS"
                            :key="o.value"
                            :label="o.label"
                            :value="o.value"
                          />
                        </el-select>
                        <div class="hint">
                          同一渠道、同一事件在窗口内只发一条，窗口内的后续事件记为「静默丢弃」。
                        </div>
                      </el-form-item>
                      <el-form-item label="静默时段">
                        <el-input
                          v-model="rule.quietHours"
                          placeholder="如 23:00-08:00，留空表示不静默"
                          style="width: 280px"
                        />
                        <div class="hint">该时段只放行 P0 事件。</div>
                      </el-form-item>
                      <el-form-item label="失败重试">
                        <el-select
                          v-model="rule.retryPolicy"
                          style="width: 280px"
                        >
                          <el-option
                            v-for="o in RETRY_OPTIONS"
                            :key="o.value"
                            :label="o.label"
                            :value="o.value"
                          />
                        </el-select>
                        <div class="hint">
                          仅网络类失败重试；签名错误不重试，直接置失败。
                        </div>
                      </el-form-item>
                    </el-form>
                    <div class="footer">
                      <el-button
                        type="primary"
                        :loading="ruleSaving"
                        @click="saveRules"
                      >
                        保存规则
                      </el-button>
                    </div>
                  </template>
                </div>
              </el-tab-pane>

              <el-tab-pane label="发送记录" name="log">
                <div class="panel">
                  <el-empty
                    v-if="!selectedId"
                    :image-size="80"
                    description="请先在左侧选择一个渠道"
                  />
                  <template v-else>
                    <el-form inline class="filters">
                      <el-form-item label="事件">
                        <el-select
                          v-model="logQuery.eventCode"
                          clearable
                          placeholder="全部"
                          style="width: 160px"
                          @change="searchLogs"
                        >
                          <el-option
                            v-for="e in events"
                            :key="e.code"
                            :label="e.name"
                            :value="e.code"
                          />
                        </el-select>
                      </el-form-item>
                      <el-form-item label="结果">
                        <el-select
                          v-model="logQuery.status"
                          clearable
                          placeholder="全部"
                          style="width: 130px"
                          @change="searchLogs"
                        >
                          <el-option
                            v-for="(s, k) in LOG_STATUS"
                            :key="k"
                            :label="s.label"
                            :value="Number(k)"
                          />
                        </el-select>
                      </el-form-item>
                      <el-form-item label="时间">
                        <el-date-picker
                          v-model="logQuery.range"
                          type="datetimerange"
                          value-format="YYYY-MM-DD HH:mm:ss"
                          start-placeholder="开始"
                          end-placeholder="结束"
                          style="width: 340px"
                          @change="searchLogs"
                        />
                      </el-form-item>
                      <el-form-item>
                        <el-button type="primary" @click="searchLogs">
                          查询
                        </el-button>
                        <el-button @click="resetLogs">重置</el-button>
                      </el-form-item>
                    </el-form>
                    <el-table
                      v-loading="logLoading"
                      :data="logs"
                      border
                      size="small"
                      style="width: 100%"
                    >
                      <el-table-column
                        prop="createdAt"
                        label="时间"
                        width="160"
                      />
                      <el-table-column
                        prop="eventName"
                        label="事件"
                        width="130"
                      />
                      <el-table-column label="HTTP" width="70">
                        <template #default="{ row }">
                          {{ row.httpStatus ?? '—' }}
                        </template>
                      </el-table-column>
                      <el-table-column label="飞书码" width="90">
                        <template #default="{ row }">
                          {{ row.respCode ?? '—' }}
                        </template>
                      </el-table-column>
                      <el-table-column label="结果" width="110">
                        <template #default="{ row }">
                          <el-tag
                            size="small"
                            :type="LOG_STATUS[row.status]?.type"
                          >
                            {{ LOG_STATUS[row.status]?.label }}
                          </el-tag>
                        </template>
                      </el-table-column>
                      <el-table-column
                        label="说明"
                        min-width="160"
                        show-overflow-tooltip
                      >
                        <template #default="{ row }">
                          {{ row.respMsg || '—' }}
                        </template>
                      </el-table-column>
                      <el-table-column label="重试" width="70">
                        <template #default="{ row }">
                          {{ row.retryCount ?? 0 }}
                        </template>
                      </el-table-column>
                      <el-table-column label="耗时" width="80">
                        <template #default="{ row }">
                          {{ row.costMs ? `${row.costMs}ms` : '—' }}
                        </template>
                      </el-table-column>
                      <el-table-column label="操作" width="100" fixed="right">
                        <template #default="{ row }">
                          <el-button
                            v-if="row.status === 2"
                            link
                            type="primary"
                            @click="resend(row)"
                          >
                            重发
                          </el-button>
                          <span v-else class="muted">—</span>
                        </template>
                      </el-table-column>
                    </el-table>
                    <div class="pager">
                      <el-pagination
                        v-model:current-page="logQuery.current"
                        v-model:page-size="logQuery.size"
                        :total="logTotal"
                        :page-sizes="[10, 20, 50, 100]"
                        layout="total, sizes, prev, pager, next"
                        background
                        @current-change="loadLogs"
                        @size-change="searchLogs"
                      />
                    </div>
                  </template>
                </div>
              </el-tab-pane>
            </el-tabs>
          </section>
        </div>
      </el-tab-pane>

      <el-tab-pane label="应用配置" name="appConfig">
        <div class="panel app">
          <div class="panel-title">应用凭证</div>
          <el-form label-width="110px" @submit.prevent>
            <el-form-item label="App ID">
              <el-input
                v-model="appForm.appId"
                maxlength="64"
                placeholder="未配置"
              />
            </el-form-item>
            <el-form-item label="App Secret">
              <el-input
                v-model="appForm.appSecret"
                type="password"
                autocomplete="new-password"
                name="feishu-app-secret"
                maxlength="128"
                :placeholder="
                  app.hasAppSecret
                    ? `已配置（${app.appSecretMask}），留空表示不修改`
                    : '未配置'
                "
              />
              <div class="hint">
                用于获取
                tenant_access_token，请勿泄露；保存后不可查看，只能覆盖。
              </div>
            </el-form-item>
            <div class="footer">
              <el-button type="primary" :loading="appSaving" @click="saveApp">
                保存
              </el-button>
            </div>
          </el-form>
        </div>
      </el-tab-pane>

      <el-tab-pane label="模型配置" name="modelConfig">
        <el-empty :image-size="80" description="待配置，功能尚未接入" />
      </el-tab-pane>
    </el-tabs>

    <el-dialog
      v-model="createVisible"
      title="新建渠道"
      width="620px"
      destroy-on-close
      :close-on-click-modal="false"
    >
      <el-form
        ref="createRef"
        :model="createForm"
        :rules="createRules"
        label-width="auto"
      >
        <el-form-item label="渠道名称" prop="name">
          <el-input
            v-model="createForm.name"
            maxlength="30"
            placeholder="如：内部告警群"
          />
        </el-form-item>
        <el-form-item label="Webhook" prop="webhookUrl">
          <el-input
            v-model="createForm.webhookUrl"
            :type="createShow ? 'text' : 'password'"
            autocomplete="new-password"
            name="feishu-webhook-url-new"
            placeholder="粘贴飞书机器人 Webhook 地址"
          >
            <template #append>
              <el-button @click="createShow = !createShow">
                {{ createShow ? '隐藏' : '显示' }}
              </el-button>
            </template>
          </el-input>
          <div class="hint">
            群设置 → 群机器人 → 添加机器人 → 自定义机器人，复制 Webhook
            地址。保存后旧地址不可恢复。
          </div>
        </el-form-item>
        <el-form-item label="签名密钥" prop="signSecret">
          <el-input
            v-model="createForm.signSecret"
            type="password"
            autocomplete="new-password"
            name="feishu-sign-secret-new"
            placeholder="可选，机器人开启签名校验时必填"
          />
        </el-form-item>
        <el-form-item label="启用状态">
          <el-switch
            v-model="createForm.status"
            :active-value="1"
            :inactive-value="0"
          />
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="createVisible = false">取消</el-button>
        <el-button type="primary" :loading="creating" @click="createChannel">
          创建
        </el-button>
      </template>
    </el-dialog>
  </div>
</template>

<style scoped>
.fs {
  min-height: 480px;
}
.fs-body {
  display: flex;
  gap: 12px;
  align-items: flex-start;
}
.side {
  flex: 0 0 260px;
  border: 1px solid var(--el-border-color-lighter);
  border-radius: 6px;
  background: var(--el-bg-color);
}
.side-head {
  display: flex;
  justify-content: space-between;
  align-items: center;
  padding: 10px 12px;
  font-weight: 600;
  border-bottom: 1px solid var(--el-border-color-lighter);
}
.side-list {
  min-height: 120px;
  max-height: 70vh;
  overflow: auto;
}
.side-item {
  display: flex;
  align-items: center;
  gap: 8px;
  padding: 10px 12px;
  cursor: pointer;
  border-bottom: 1px solid var(--el-border-color-extra-light);
}
.side-item:hover {
  background: var(--el-fill-color-light);
}
.side-item.active {
  background: var(--el-color-primary-light-9);
}
.dot {
  width: 8px;
  height: 8px;
  border-radius: 50%;
  background: var(--el-color-success);
  flex: none;
}
.dot.off {
  background: var(--el-text-color-placeholder);
}
.side-meta {
  flex: 1;
  min-width: 0;
}
.side-name {
  font-size: 14px;
  white-space: nowrap;
  overflow: hidden;
  text-overflow: ellipsis;
}
.side-sub {
  font-size: 12px;
  color: var(--el-text-color-secondary);
  margin-top: 2px;
}
.side-actions {
  display: flex;
  flex: none;
}
.main {
  flex: 1;
  min-width: 0;
}
.pane {
  display: grid;
  grid-template-columns: minmax(0, 3fr) minmax(0, 2fr);
  gap: 12px;
}
.panel {
  border: 1px solid var(--el-border-color-lighter);
  border-radius: 6px;
  padding: 16px;
  background: var(--el-bg-color);
}
.panel.app {
  max-width: 640px;
}
.panel-title,
.section-title {
  font-weight: 600;
  margin-bottom: 8px;
}
.section-title.mt {
  margin-top: 22px;
}
.section-desc,
.tip {
  font-size: 12px;
  color: var(--el-text-color-secondary);
  margin-bottom: 10px;
}
.hint {
  font-size: 12px;
  line-height: 1.5;
  color: var(--el-text-color-secondary);
  margin-top: 4px;
  width: 100%;
}
.hint.inline {
  width: auto;
  margin: 0 0 0 12px;
}
.footer {
  display: flex;
  justify-content: flex-end;
  gap: 8px;
  margin-top: 12px;
}
.ev-select {
  width: 180px;
  margin-bottom: 12px;
}
.fcard {
  border: 1px solid var(--el-border-color);
  border-radius: 8px;
  overflow: hidden;
  max-width: 360px;
}
.fcard .hd {
  display: flex;
  justify-content: space-between;
  padding: 8px 12px;
  color: #fff;
  background: var(--el-color-info);
}
.fcard .lvl.P0 {
  font-weight: 700;
}
.fcard .bd {
  padding: 10px 12px;
  display: grid;
  grid-template-columns: 1fr 1fr;
  gap: 8px 12px;
}
.kv {
  display: flex;
  flex-direction: column;
  font-size: 12px;
}
.kv .k {
  font-weight: 600;
}
.kv .v {
  color: var(--el-text-color-regular);
}
.event-group {
  display: flex;
  flex-direction: column;
  gap: 10px;
  width: 100%;
}
.event-item {
  display: flex;
  align-items: flex-start;
  gap: 6px;
}
.event-name {
  display: flex;
  align-items: center;
  gap: 6px;
}
.event-desc {
  font-size: 12px;
  color: var(--el-text-color-secondary);
}
.event-code {
  font-size: 11px;
  font-family: monospace;
  color: var(--el-text-color-placeholder);
}
.filters {
  margin-bottom: 8px;
}
.pager {
  display: flex;
  justify-content: flex-end;
  margin-top: 12px;
}
.muted {
  color: var(--el-text-color-placeholder);
}
</style>

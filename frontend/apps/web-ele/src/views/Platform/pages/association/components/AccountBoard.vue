<script lang="ts" setup>
import { onMounted, reactive, ref } from 'vue';

import { ElMessage } from 'element-plus';

import {
  getAssetAccountPageApi,
  getAssetAppListApi,
} from '#/api/core/platform-asset';

import { colorClass, logoUrl, useCardPager } from './common';

const props = defineProps<{
  groupOptions: any[];
  sortOptions: Array<{ label: string; value: string }>;
}>();
const emit = defineEmits<{ jump: []; selectionChange: [n: number] }>();

const filter = reactive<{
  accountGroup: string[];
  accountSearch: string;
  platform: string[];
  sortType: string;
}>({
  accountGroup: [],
  accountSearch: '',
  platform: [],
  sortType: '',
});
const platforms = ref<Array<{ label: string; value: string }>>([]);
const selected = ref<string[]>([]);
const lastKey = ref('');

const pager = useCardPager<any>(async (current, size) => {
  const p: Record<string, any> = { current, size };
  if (filter.accountSearch) p.accountName = filter.accountSearch;
  if (filter.accountGroup.length > 0) p.suiteIds = filter.accountGroup;
  if (filter.platform.length > 0) p.appIds = filter.platform;
  if (filter.sortType) p.sortType = filter.sortType;
  const r = await getAssetAccountPageApi(p);
  return { records: r.records, total: r.total };
});
const { list, loading, finished, el } = pager;

const key = (a: any) => String(a.accountId ?? a.id ?? '');
const isBound = (a: any) => {
  const ip = String(a.deviceIp ?? '').trim();
  return !!ip && ip !== '-';
};
const changed = () => emit('selectionChange', selected.value.length);

function toggle(a: any, ev: MouseEvent) {
  if (a.isLock) return;
  const k = key(a);
  if (ev.shiftKey && lastKey.value) {
    const i = list.value.findIndex((x) => key(x) === lastKey.value);
    const j = list.value.findIndex((x) => key(x) === k);
    if (i !== -1 && j !== -1) {
      const set = new Set(selected.value);
      for (let n = Math.min(i, j); n <= Math.max(i, j); n++) {
        const x = list.value[n];
        if (x && !x.isLock) set.add(key(x));
      }
      selected.value = [...set];
      lastKey.value = k;
      changed();
      return;
    }
  }
  const idx = selected.value.indexOf(k);
  if (idx === -1) {
    selected.value.push(k);
  } else {
    selected.value.splice(idx, 1);
  }
  lastKey.value = idx === -1 ? k : '';
  changed();
}

function onDragStart(ev: DragEvent, a: any) {
  if (a.isLock || !ev.dataTransfer) {
    ev.preventDefault();
    return;
  }
  const keys = new Set(selected.value);
  keys.add(key(a));
  const items = list.value.filter((x) => keys.has(key(x)) && !x.isLock);
  const seen = new Set<string>();
  for (const it of items) {
    if (it.appId) {
      if (seen.has(it.appId)) {
        ElMessage.error('同一设备内，每个社媒平台只能绑定一个账号');
        ev.preventDefault();
        return;
      }
      seen.add(it.appId);
    }
  }
  ev.dataTransfer.effectAllowed = 'copy';
  ev.dataTransfer.setData(
    'application/x-account-items',
    JSON.stringify(
      items.map((o) => ({
        account: o.account ?? o.userAccount,
        accountId: o.accountId,
        appId: o.appId,
        logoPath: o.logoPath,
        platform: o.platform,
        userAccount: o.userAccount,
      })),
    ),
  );
}

async function loadPlatforms() {
  try {
    const r = await getAssetAppListApi({
      applicationStatus: 0,
      current: 1,
      size: 200,
    });
    platforms.value = r.records.map((e: any) => ({
      label: e.applicationName ?? '',
      value: String(e.id ?? ''),
    }));
  } catch {
    ElMessage.error('平台筛选项加载失败');
  }
}

async function refresh() {
  selected.value = [];
  lastKey.value = '';
  changed();
  await pager.reset();
}
function resetFilter() {
  filter.accountGroup = [];
  filter.accountSearch = '';
  filter.platform = [];
  filter.sortType = '';
  void refresh();
}

defineExpose({
  applyReverseQueryAccounts(rows: any[]) {
    pager.replace(Array.isArray(rows) ? rows : []);
    selected.value = [];
    changed();
  },
  clearSelectedAccounts() {
    selected.value = [];
    lastKey.value = '';
    changed();
  },
  getSelectedAccounts: () => {
    const m = new Map(list.value.map((x) => [key(x), x]));
    return selected.value.map((k) => m.get(k)).filter((x) => !!x && !x.isLock);
  },
  refreshAccountList: refresh,
  selectAllAccounts() {
    selected.value = list.value.filter((x) => !x.isLock).map((x) => key(x));
    changed();
  },
});

onMounted(() => {
  void loadPlatforms();
  void pager.loadMore();
});
</script>

<template>
  <div class="ac-board">
    <div class="ac-filter">
      <div class="ac-item">
        <span class="ac-label">平台筛选</span>
        <el-select
          v-model="filter.platform"
          class="ac-input"
          clearable
          collapse-tags
          collapse-tags-tooltip
          filterable
          multiple
          placeholder="社媒平台"
        >
          <el-option
            v-for="o in platforms"
            :key="o.value"
            :label="o.label"
            :value="o.value"
          />
        </el-select>
      </div>
      <div class="ac-item">
        <span class="ac-label">账号搜索</span>
        <el-input
          v-model="filter.accountSearch"
          class="ac-input"
          clearable
          placeholder="账号搜索"
          @keyup.enter="refresh"
        />
      </div>
      <div class="ac-item">
        <span class="ac-label">账号分组</span>
        <el-select
          v-model="filter.accountGroup"
          class="ac-input"
          clearable
          collapse-tags
          collapse-tags-tooltip
          filterable
          multiple
          placeholder="账号分组"
          @change="refresh"
        >
          <el-option
            v-for="g in props.groupOptions"
            :key="g.id"
            :label="g.suiteName"
            :value="g.id"
          />
        </el-select>
      </div>
      <div class="ac-item">
        <span class="ac-label">排序条件</span>
        <el-select
          v-model="filter.sortType"
          class="ac-input"
          clearable
          placeholder="排序条件"
        >
          <el-option
            v-for="o in props.sortOptions"
            :key="o.value"
            :label="o.label"
            :value="o.value"
          />
        </el-select>
      </div>
      <span class="ac-summary">已选 {{ selected.length }}</span>
      <el-button @click="resetFilter">重置</el-button>
      <el-button type="primary" @click="refresh">搜索</el-button>
    </div>
    <div
      :ref="(e) => (el = e as HTMLElement)"
      class="ac-content"
      @scroll="pager.onScroll"
    >
      <div v-if="list.length > 0" class="ac-list">
        <div
          v-for="(a, i) in list"
          :key="key(a) || i"
          class="ac-account"
          :class="{ selected: selected.includes(key(a)), disabled: a.isLock }"
          :draggable="!a.isLock"
          @click.stop="toggle(a, $event)"
          @dragstart="onDragStart($event, a)"
        >
          <img
            v-if="a.logoPath"
            class="ac-logo"
            :src="logoUrl(a.logoPath)"
            :title="a.platform"
          />
          <div class="main">
            <div class="id" :title="a.account ?? a.userAccount">
              {{ a.account ?? a.userAccount }}
            </div>
            <div class="name" :title="a.nickName">{{ a.nickName }}</div>
          </div>
          <span
            class="ac-bar"
            :class="colorClass(a.color)"
            style="width: 4px; height: 28px"
          ></span>
          <span
            class="ac-tag"
            :class="isBound(a) ? 'is-bound' : 'is-unbound'"
            >{{ isBound(a) ? '已绑' : '未绑' }}</span
          >
        </div>
      </div>
      <el-empty
        v-else-if="!loading && finished"
        description="暂无账号数据"
        :image-size="90"
      />
      <div v-if="loading" class="ac-tip">加载更多...</div>
      <div v-else-if="finished && list.length > 0" class="ac-tip">
        没有更多了
      </div>
    </div>
  </div>
</template>

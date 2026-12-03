<script lang="ts" setup>
import { onMounted, reactive, ref } from 'vue';

import { ElMessage } from 'element-plus';

import {
  getAssetProxyPageApi,
  getAssetProxyRegionTreeApi,
} from '#/api/core/platform-asset';

import { colorClass, useCardPager } from './common';

const props = defineProps<{
  groupOptions: any[];
  sortOptions: Array<{ label: string; value: string }>;
}>();
const emit = defineEmits<{ jump: []; selectionChange: [n: number] }>();

const filter = reactive<{
  area: string[];
  areaPath: string[][];
  expireStatus: string;
  proxyGroup: string[];
  proxySearch: string;
  sortType: string;
}>({
  area: [],
  areaPath: [],
  expireStatus: '',
  proxyGroup: [],
  proxySearch: '',
  sortType: '',
});
const regionTree = ref<any[]>([]);
const selected = ref<string[]>([]);
const lastKey = ref('');
const cascaderProps = { checkStrictly: false, emitPath: true, multiple: true };

const pager = useCardPager<any>(async (current, size) => {
  const p: Record<string, any> = {
    current,
    size,
    proxy: filter.proxySearch,
    sortType: filter.sortType,
  };
  if (filter.area.length > 0) p.area = filter.area;
  if (filter.proxyGroup.length > 0) p.suiteIds = filter.proxyGroup;
  if (filter.expireStatus === 'expired') p.expired = true;
  if (filter.expireStatus === 'notExpired') p.expired = false;
  const r = await getAssetProxyPageApi(p);
  return { records: r.records, total: r.total };
});
const { list, loading, finished, el } = pager;

const key = (p: any, i: number) =>
  String(p.proxyId || p.id || p.ip || `proxy-${i}`);
const expired = (p: any) => {
  const n = Number(p?.surplusDays);
  return Number.isFinite(n) && n < 0;
};
const changed = () => emit('selectionChange', selected.value.length);

function toggle(p: any, i: number, ev: MouseEvent) {
  const k = key(p, i);
  if (ev.shiftKey && lastKey.value) {
    const a = list.value.findIndex((x, n) => key(x, n) === lastKey.value);
    if (a !== -1) {
      const set = new Set(selected.value);
      for (let n = Math.min(a, i); n <= Math.max(a, i); n++)
        set.add(key(list.value[n], n));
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

function onDragStart(ev: DragEvent, p: any) {
  if (!ev.dataTransfer) return;
  ev.dataTransfer.effectAllowed = 'copy';
  ev.dataTransfer.setData(
    'application/x-proxy-item',
    JSON.stringify({
      area: p.area,
      id: p.id,
      ip: p.ip,
      proxy: p.proxy,
      proxyId: p.proxyId,
    }),
  );
}

const toOptions = (arr: any): any[] =>
  Array.isArray(arr)
    ? arr
        .filter((e) => e?.name)
        .map((e) => ({
          children: toOptions(e.children),
          label: e.name,
          value: e.name,
        }))
    : [];

async function loadRegions() {
  try {
    const r: any = await getAssetProxyRegionTreeApi();
    regionTree.value = toOptions(r?.data);
  } catch {
    ElMessage.error('加载失败');
  }
}
function onAreaChange(paths: string[][]) {
  filter.areaPath = (paths || []).map((x) => [...x]);
  filter.area = (paths || []).map((x) => x?.[x.length - 1] as string).filter(Boolean);
  void refresh();
}
async function refresh() {
  selected.value = [];
  lastKey.value = '';
  changed();
  await pager.reset();
}
function resetFilter() {
  filter.area = [];
  filter.areaPath = [];
  filter.expireStatus = '';
  filter.proxyGroup = [];
  filter.proxySearch = '';
  filter.sortType = '';
  void refresh();
}

defineExpose({
  applyReverseQueryProxies(rows: any[]) {
    pager.replace(Array.isArray(rows) ? rows : []);
    selected.value = [];
    changed();
  },
  clearSelectedProxies() {
    selected.value = [];
    lastKey.value = '';
    changed();
  },
  getSelectedProxies: () => {
    const m = new Map(list.value.map((x, i) => [key(x, i), x]));
    return selected.value.map((k) => m.get(k)).filter(Boolean);
  },
  refreshProxyList: refresh,
  selectAllProxies() {
    selected.value = list.value.map((x, i) => key(x, i));
    changed();
  },
});

onMounted(() => {
  void loadRegions();
  void pager.loadMore();
});
</script>

<template>
  <div class="ac-board">
    <div class="ac-filter">
      <div class="ac-item">
        <span class="ac-label">地区筛选</span>
        <el-cascader
          v-model="filter.areaPath"
          class="ac-input"
          clearable
          collapse-tags
          collapse-tags-tooltip
          :options="regionTree"
          placeholder="地区筛选"
          :props="cascaderProps"
          :show-all-levels="false"
          @change="onAreaChange as any"
        />
      </div>
      <div class="ac-item">
        <span class="ac-label">代理搜索</span>
        <el-input
          v-model="filter.proxySearch"
          class="ac-input"
          clearable
          placeholder="代理搜索"
          @keyup.enter="refresh"
        />
      </div>
      <div class="ac-item">
        <span class="ac-label">代理分组</span>
        <el-select
          v-model="filter.proxyGroup"
          class="ac-input"
          clearable
          collapse-tags
          collapse-tags-tooltip
          filterable
          multiple
          placeholder="代理分组"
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
      <div class="ac-item">
        <span class="ac-label">过期状态</span>
        <el-select
          v-model="filter.expireStatus"
          class="ac-input"
          clearable
          placeholder="过期状态"
        >
          <el-option label="全部" value="" />
          <el-option label="已过期" value="expired" />
          <el-option label="未过期" value="notExpired" />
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
      <div v-if="list.length > 0" class="ac-grid">
        <div
          v-for="(p, i) in list"
          :key="key(p, i)"
          class="ac-proxy"
          :class="{ selected: selected.includes(key(p, i)) }"
          draggable="true"
          @click.stop="toggle(p, i, $event)"
          @dragstart="onDragStart($event, p)"
        >
          <span class="ac-bar" :class="colorClass(p.color)"></span>
          <span v-if="expired(p)" class="expired">已过期</span>
          <div class="row">
            <span class="ip" :title="p.ip">{{ p.ip }}</span
            ><span
              class="ac-tag"
              :class="[colorClass(p.surplusDaysColor)]"
              style="color: #fff"
              v-if="p.surplusDays != null"
              >{{ p.surplusDays }}天</span
            >
          </div>
          <div class="row">
            <span :title="p.area">{{ p.area }}</span
            ><span>{{ p.bandingCount ?? 0 }}</span>
          </div>
        </div>
      </div>
      <el-empty
        v-else-if="!loading && finished"
        description="暂无代理数据"
        :image-size="90"
      />
      <div v-if="loading" class="ac-tip">加载更多...</div>
      <div v-else-if="finished && list.length > 0" class="ac-tip">
        没有更多了
      </div>
    </div>
  </div>
</template>

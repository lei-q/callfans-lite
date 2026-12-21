<script setup lang="ts">
import { computed, nextTick, onMounted, ref } from 'vue';

import { $t } from '@vben/locales';

import AppIcon from '#/components/AppIcon/index.vue';
import { useDictStore, useSourceMaterialStore } from '#/store';

type TypeColumn = {
  content?: string;
  icon?: string;
  label?: string;
  labelKey?: string;
  name?: string;
  prop: string;
  type?: string;
};

const dictStore = useDictStore();
const store = useSourceMaterialStore();

const typeColumns = ref<TypeColumn[]>([]);

const materialTypeTotal = computed(() => store.materialTypeTotal);
const folderActive = computed(() => store.folderActive);
const activeMaterialClassify = computed({
  get: () => store.activeMaterialClassify,
  set: (val: string) => store.setActiveMaterialClassify(val),
});

function isCategoryActive(prop: string) {
  return activeMaterialClassify.value === prop && !folderActive.value?.id;
}

const defaultColumns: TypeColumn[] = [
  {
    labelKey: 'sourceMaterial.header.tagManage',
    prop: 'TagManage',
    icon: 'icon-biaoqian',
  },
  {
    labelKey: 'sourceMaterial.header.uploadMaterial',
    prop: 'Upload',
    icon: 'icon-daoru',
  },
];

const iconMap: Record<string, string> = {
  ALL: 'icon-quanbu',
  RECYCLE_BIN: 'icon-huishouzhan',
  UNCLASSIFIED: 'icon-weifenleiwenjianjia',
  UNLABELED: 'icon-weibiaoqian1',
  UNSCORED: 'icon-weidafen',
};

async function initFn() {
  const materialLibrary = dictStore.getDictOptions('MATERIAL_LIBRARY');
  const dictColumns: TypeColumn[] = materialLibrary.map((el) => ({
    ...el,
    type: 'search',
    label: el.content,
    prop: el.name,
    icon: iconMap[el.name] || '',
  }));

  const columns = [...dictColumns, ...defaultColumns];
  const unclassified =
    columns.find((item) => item.prop === 'UNCLASSIFIED') || columns[0];
  typeColumns.value = columns;

  if (unclassified) {
    activeMaterialClassify.value = unclassified.prop;
    await nextTick();
    liClickEvent(unclassified);
  }
}

function getItemLabel(item: TypeColumn) {
  if (item.labelKey) {
    return $t(item.labelKey as never);
  }
  return item.label || '';
}

function liClickEvent(item: TypeColumn) {
  if (!['TagManage', 'Upload'].includes(item.prop)) {
    store.setMaterialType({
      ...item,
      name: item.name || item.prop,
    });
  } else {
    activeMaterialClassify.value = item.prop;
  }
  store.setFolderActive({});
  void store.getMaterialTypeTotal();
}

onMounted(async () => {
  await initFn();
  await store.getMaterialTypeTotal();
});
</script>

<template>
  <ul class="header-type-list">
    <li
      v-for="item in typeColumns"
      :key="item.prop"
      :class="{ active: isCategoryActive(item.prop) }"
    >
      <div class="content" @click="liClickEvent(item)">
        <div class="label">
          <AppIcon v-if="item.icon" class="icon iconfont" :name="item.icon" />
          <span>{{ getItemLabel(item) }}</span>
        </div>
        <div v-if="(materialTypeTotal[item.prop] || 0) > 0" class="value">
          {{ materialTypeTotal[item.prop] }}
        </div>
      </div>
    </li>
  </ul>
</template>

<style scoped lang="less">
.header-type-list {
  padding: 5px 8px 2px;
  list-style: none;
  margin: 0;
}

.header-type-list li {
  padding: 0 0 5px;
}

.content {
  position: relative;
  display: flex;
  align-items: center;
  justify-content: space-between;
  padding: 4px 10px;
  font-size: 15px;
  font-weight: 600;
  color: var(--el-text-color-regular);
  cursor: pointer;
  border-radius: 6px;
  overflow: hidden;
  isolation: isolate;
  transition:
    color 0.25s ease,
    transform 0.25s cubic-bezier(0.22, 1, 0.36, 1);

  &::before {
    position: absolute;
    inset: 0;
    z-index: 0;
    content: '';
    border-radius: inherit;
    background: var(--el-color-primary-light-9);
    opacity: 0;
    transform: translateX(-10px);
    transition:
      opacity 0.28s ease,
      transform 0.28s cubic-bezier(0.22, 1, 0.36, 1);
  }

  &::after {
    position: absolute;
    top: 50%;
    left: 0;
    z-index: 1;
    width: 3px;
    height: 0;
    content: '';
    border-radius: 0 3px 3px 0;
    background: var(--el-color-primary);
    transform: translateY(-50%);
    transition: height 0.25s cubic-bezier(0.22, 1, 0.36, 1);
  }
}

.header-type-list li .content:hover {
  color: var(--el-color-primary);
  transform: translateX(2px);

  &::before {
    opacity: 1;
    transform: translateX(0);
  }
}

.header-type-list li.active .content {
  color: var(--el-color-primary);
  transform: translateX(2px);

  &::before {
    opacity: 1;
    transform: translateX(0);
  }

  &::after {
    height: 58%;
  }
}

.label,
.value {
  position: relative;
  z-index: 2;
  color: inherit;
  transition: color 0.25s ease;
}

.iconfont {
  margin-right: 5px;
  color: inherit;
  transition: transform 0.25s cubic-bezier(0.22, 1, 0.36, 1);
}

.header-type-list li .content:hover .iconfont,
.header-type-list li.active .content .iconfont {
  transform: scale(1.08);
}

.icon-weifenleiwenjianjia {
  font-size: 15px;
}

html.dark .header-type-list .content::before {
  background: color-mix(
    in srgb,
    var(--el-color-primary) 18%,
    var(--el-bg-color)
  );
}
</style>

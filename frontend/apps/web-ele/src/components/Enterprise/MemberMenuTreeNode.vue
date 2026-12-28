<script setup lang="ts">
import type { MenuTreeNode } from './member-menu-utils';

import { computed } from 'vue';

import { $t } from '@vben/locales';

import { riskType } from './member-menu-utils';

defineOptions({ name: 'MemberMenuTreeNode' });

const props = defineProps<{
  node: MenuTreeNode;
  selected: Set<string>;
}>();

const emit = defineEmits<{
  toggle: [codes: string[], checked: boolean];
}>();

const checked = computed(
  () =>
    props.node.allCodes.length > 0 &&
    props.node.allCodes.every((code) => props.selected.has(code)),
);
const indeterminate = computed(
  () =>
    !checked.value &&
    props.node.allCodes.some((code) => props.selected.has(code)),
);
const disabled = computed(() => props.node.allCodes.length === 0);

function onChange(value: string | number | boolean) {
  if (disabled.value) return;
  emit('toggle', props.node.allCodes, Boolean(value));
}

function onChildToggle(codes: string[], value: boolean) {
  emit('toggle', codes, value);
}
</script>

<template>
  <div class="menu-node">
    <div class="menu-node__row">
      <el-checkbox
        :disabled="disabled"
        :indeterminate="indeterminate"
        :model-value="checked"
        @change="onChange"
      />
      <div class="menu-node__body">
        <div class="menu-node__title">
          <span class="menu-node__name">{{ node.menu.menuName }}</span>
          <el-tag
            v-if="node.menu.menuType === 'F'"
            size="small"
            type="info"
            effect="plain"
          >
            {{ $t('memberMenus.buttonPermission') }}
          </el-tag>
          <el-tag
            v-for="perm in node.permissions.filter((p) => p.risk)"
            :key="`risk-${perm.code}`"
            size="small"
            :type="riskType(perm.risk)"
            effect="plain"
          >
            {{ perm.risk }}
          </el-tag>
        </div>
        <div
          v-for="perm in node.permissions"
          :key="perm.code"
          class="menu-node__code-line"
        >
          <code class="menu-node__code">{{ perm.code }}</code>
          <span v-if="perm.description" class="menu-node__desc">
            {{ perm.description }}
          </span>
        </div>
      </div>
    </div>
    <div v-if="node.children.length > 0" class="menu-node__children">
      <MemberMenuTreeNode
        v-for="child in node.children"
        :key="child.key"
        :node="child"
        :selected="selected"
        @toggle="onChildToggle"
      />
    </div>
  </div>
</template>

<style scoped>
.menu-node {
  width: 100%;
}

.menu-node__row {
  display: flex;
  gap: 8px;
  align-items: flex-start;
  padding: 5px 0;
}

.menu-node__body {
  min-width: 0;
  flex: 1;
}

.menu-node__title {
  display: flex;
  flex-wrap: wrap;
  gap: 6px;
  align-items: center;
  line-height: 22px;
}

.menu-node__name {
  font-size: 13px;
  color: var(--el-text-color-primary);
}

.menu-node__code-line {
  display: flex;
  flex-wrap: wrap;
  gap: 8px;
  align-items: baseline;
  margin-top: 1px;
  line-height: 18px;
}

.menu-node__code {
  font-size: 12px;
  color: var(--el-text-color-secondary);
}

.menu-node__desc {
  font-size: 12px;
  color: var(--el-text-color-secondary);
}

.menu-node__children {
  margin-left: 22px;
  padding-left: 8px;
  border-left: 1px dashed var(--el-border-color-lighter);
}
</style>

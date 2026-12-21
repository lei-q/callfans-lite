<script setup lang="ts">
import { computed, nextTick, onMounted, ref } from 'vue';

import { $t } from '@vben/locales';
import { ElMessage, ElMessageBox } from 'element-plus';

import {
  deleteWcmAiPluginApi,
  getWcmAiPluginListApi,
  getWcmAiPluginListOffshelveApi,
  getWcmAiPluginPopularApi,
  removeWcmAiPluginGroupApi,
  scoringWcmAiPluginApi,
  shelveWcmAiPluginApi,
  updateWcmAiPluginGroupApi,
} from '#/api';
import { authClient } from '#/api/request';
import AppIcon from '#/components/AppIcon/index.vue';
import { formatProcessUrl } from '#/utils/asset-url';

import CEPlugIn from '../CEPlugIn/index.vue';
import { createDefaultGroups } from './config.js';

const isEdit = ref(false);
const categories = ref<Record<string, any>[]>([]);
const pendingListing = ref<Record<string, any>[]>([]);
const checkValue = ref<Array<number | string>>([]);
const newGroupName = ref('');
const permissions = ref<string[]>([]);
const isAdmin = ref(false);
const cePlugInRef = ref<InstanceType<typeof CEPlugIn>>();

const popular = ref(createDefaultGroups().popular);
const unCategories = ref(createDefaultGroups().unCategories);

const list = computed(() => {
  return [popular.value, ...categories.value, unCategories.value];
});

const canManagePlugins = computed(
  () =>
    isAdmin.value ||
    permissions.value.includes('/wcm/PluginLibrary:managePlugins'),
);

const popularName = computed(() => $t('pluginLibrary.popularRecommendation'));
const ungroupedName = computed(() => $t('pluginLibrary.ungrouped'));

/** 分组标题：热门推荐、未分组不可删/不可改名（与旧项目 header 一致） */
function isProtectedGroup(name?: string) {
  return name === popularName.value || name === ungroupedName.value;
}

/** 分组内插件：仅热门推荐不可编辑/删除，未分组可操作（与旧项目 option_box 一致） */
function canManagePluginInGroup(name?: string) {
  return name !== popularName.value;
}

function manageEvent() {
  isEdit.value = !isEdit.value;
  checkValue.value = [];
  clearEditingState();
}

function clearEditingState() {
  newGroupName.value = '';
  categories.value = categories.value.map((item) => ({
    ...item,
    isEditGroup: false,
  }));
}

async function loadUserAccess() {
  try {
    const response: any = await authClient.get('/getInfo');
    const payload =
      response?.data && !response?.user ? response.data : response;
    permissions.value = payload?.permissions || [];
    const roles = payload?.roles || [];
    const user = payload?.user || {};
    isAdmin.value = !!user.admin || roles.includes('admin');
  } catch {
    permissions.value = [];
    isAdmin.value = false;
  }
}

async function initAllInfo() {
  await Promise.all([
    getWcmAiPluginListOffshelve(),
    getWcmAiPluginPopular(),
    getWcmAiPluginList(),
  ]);
}

async function getWcmAiPluginPopular() {
  const response: any = await getWcmAiPluginPopularApi();
  popular.value = {
    ...popular.value,
    ais: response?.data || [],
  };
}

async function getWcmAiPluginList() {
  try {
    const response: any = await getWcmAiPluginListApi();
    const data = response?.data || {};
    categories.value = (data.categories || []).map(
      (item: Record<string, any>) => ({
        ...item,
        isEditGroup: false,
      }),
    );
    unCategories.value = {
      ...unCategories.value,
      ais: data.unCategories || [],
    };
  } catch {
    /* error toasted by interceptor */
  }
}

async function getWcmAiPluginListOffshelve() {
  try {
    const response: any = await getWcmAiPluginListOffshelveApi();
    pendingListing.value = response?.data || [];
  } catch {
    /* error toasted by interceptor */
  }
}

async function delEvent(
  row: Record<string, any>,
  type: 'group' | 'plug-in' = 'group',
) {
  const isGroup = type === 'group';
  const name = isGroup ? $t('pluginLibrary.group') : $t('pluginLibrary.plugin');
  const rowName = row.aiGroupName || row.title || '-';
  await ElMessageBox.confirm(
    $t('pluginLibrary.confirmDelete', { name, rowName }),
    $t('common.prompt'),
    {
      cancelButtonText: $t('common.no'),
      confirmButtonText: $t('common.yes'),
      type: 'warning',
    },
  );

  try {
    const response: any = isGroup
      ? await removeWcmAiPluginGroupApi({ groupId: row.aiGroupId })
      : await deleteWcmAiPluginApi({ id: row.id });

    ElMessage.success($t('pluginLibrary.deleteSuccess', { name }));
    await initAllInfo();
  } catch {
    /* error toasted by interceptor */
  }
}

function CEPlugInShow(row: Record<string, any> = {}) {
  cePlugInRef.value?.open(row);
}

function checkAll() {
  if (checkValue.value.length === pendingListing.value.length) {
    checkValue.value = [];
    return;
  }
  checkValue.value = pendingListing.value.map((item) => item.id);
}

async function shelveEvent() {
  const ids = checkValue.value || [];
  if (ids.length === 0) {
    ElMessage.warning($t('pluginLibrary.pleaseSelectPlugin'));
    return;
  }

  await ElMessageBox.confirm(
    $t('pluginLibrary.confirmShelve', { count: ids.length }),
    $t('common.prompt'),
    {
      cancelButtonText: $t('common.no'),
      confirmButtonText: $t('common.yes'),
      type: 'warning',
    },
  );

  try {
    const response: any = await shelveWcmAiPluginApi({ ids });
    checkValue.value = [];
    ElMessage.success($t('common.operationSuccess'));
    await initAllInfo();
  } catch {
    /* error toasted by interceptor */
  }
}

function isValidLink(link: unknown) {
  if (typeof link !== 'string' || !link.trim()) return false;
  if (/[\u4e00-\u9fa5]|[\s<>]|^localhost$|^\.|\.$|^[^./]+$/.test(link)) {
    return false;
  }
  return (
    /^(https?:\/\/|www\.|\/)/.test(link) ||
    (link.includes('.') && !link.includes(' '))
  );
}

function normalizeLink(link: string) {
  if (link.startsWith('/')) {
    return `${window.location.origin}${link}`;
  }
  if (link.startsWith('www.')) {
    return `https://${link}`;
  }
  if (!link.startsWith('http') && link.includes('.')) {
    return `https://${link}`;
  }
  return link;
}

async function goLink(row: Record<string, any>) {
  const { id, link } = row;
  if (!link || !isValidLink(link)) {
    ElMessage.error($t('pluginLibrary.invalidLink'));
    return;
  }

  const targetLink = normalizeLink(link);
  try {
    const newWindow = window.open(targetLink, '_blank');
    if (!newWindow) {
      window.location.href = targetLink;
    }
    if (id) {
      await scoringWcmAiPluginApi({ id }).catch(() => null);
    }
  } catch (error) {
    ElMessage.error($t('pluginLibrary.jumpFailed'));
    console.error('跳转失败:', error);
  }
}

function isEditEvent(row: Record<string, any>) {
  if (!isEdit.value || isProtectedGroup(row.aiGroupName)) return;
  categories.value = categories.value.map((item) => ({
    ...item,
    isEditGroup: item.aiGroupId === row.aiGroupId,
  }));
  newGroupName.value = row.aiGroupName;
  nextTick(() => {
    const input = document.getElementById(
      `group-input-${row.aiGroupId}`,
    ) as HTMLInputElement | null;
    input?.focus();
  });
}

async function saveNewGroupName(row: Record<string, any>) {
  const groupName = newGroupName.value.trim();
  row.isEditGroup = false;
  newGroupName.value = '';
  clearEditingState();
  if (!groupName || groupName === row.aiGroupName) return;

  try {
    const response: any = await updateWcmAiPluginGroupApi({
      groupId: row.aiGroupId,
      groupName,
    });
    ElMessage.success($t('common.operationSuccess'));
    await initAllInfo();
  } catch {
    /* error toasted by interceptor */
  }
}

onMounted(async () => {
  await loadUserAccess();
  await initAllInfo();
});
</script>

<template>
  <div>
    <div class="title-box">
      <el-button v-if="isEdit" link type="primary" @click="CEPlugInShow()">
        {{ $t('pluginLibrary.addNewPlugin') }}
      </el-button>
      <el-button
        v-if="canManagePlugins"
        link
        :type="isEdit ? 'primary' : 'default'"
        @click="manageEvent"
      >
        {{
          isEdit
            ? $t('pluginLibrary.exitManagement')
            : $t('pluginLibrary.managePlugin')
        }}
      </el-button>
    </div>

    <ul class="type-list">
      <li
        v-for="item in list"
        :key="item.aiGroupName"
        v-show="item?.ais?.length"
      >
        <div class="header-box">
          <AppIcon v-if="item.icon" class="icon iconfont" :name="item.icon" />
          <AppIcon
            v-else-if="item.svg === 'hot-badge'"
            class="group-logo"
            name="icon-hot-badge"
            :size="25"
          />
          <img
            v-else-if="item.groupIconUrl"
            :src="formatProcessUrl(item.groupIconUrl)"
            alt=""
            class="group-logo"
          />
          <span
            v-if="!item.isEditGroup"
            class="group-name"
            :class="{
              'group-name--editable':
                isEdit && !isProtectedGroup(item.aiGroupName),
            }"
            @click="isEditEvent(item)"
          >
            {{ item.aiGroupName }}
          </span>
          <el-input
            v-else
            :id="`group-input-${item.aiGroupId}`"
            v-model="newGroupName"
            class="group-input"
            :maxlength="20"
            :placeholder="$t('pluginLibrary.pleaseEnterFolderName')"
            @blur="saveNewGroupName(item)"
            @keyup.enter="saveNewGroupName(item)"
          />

          <AppIcon
            v-show="
              isEdit && !item.isEditGroup && !isProtectedGroup(item.aiGroupName)
            "
            class="del-btn"
            name="icon-delete-badge"
            :size="18"
            @click.stop="delEvent(item)"
          />
        </div>

        <el-row :gutter="16">
          <el-col
            v-for="child in item.ais"
            :key="child.id"
            :span="8"
            class="item-col"
          >
            <el-tooltip placement="top" popper-class="plugin-library-tooltip">
              <template #content>
                <div class="tooltip-flex">
                  <span class="label">{{ $t('pluginLibrary.mainTitle') }}</span>
                  <span class="value">{{ child.title }}</span>
                </div>
                <div class="tooltip-flex">
                  <span class="label">{{ $t('pluginLibrary.subtitle') }}</span>
                  <span class="value">{{ child.subtitle }}</span>
                </div>
              </template>
              <div class="gutter-row" @click="goLink(child)">
                <img
                  :src="formatProcessUrl(child.iconUrl)"
                  alt=""
                  class="logo"
                />
                <div class="content-box">
                  <span class="title ellipsis">{{ child.title }}</span>
                  <span class="subtitle ellipsis">{{ child.subtitle }}</span>
                </div>

                <div v-if="isEdit" class="option-box">
                  <AppIcon
                    v-if="canManagePluginInGroup(item.aiGroupName)"
                    class="option-btn"
                    name="icon-edit-badge"
                    :size="25"
                    @click.stop="CEPlugInShow(child)"
                  />
                  <AppIcon
                    v-if="canManagePluginInGroup(item.aiGroupName)"
                    class="option-btn"
                    name="icon-delete-badge"
                    :size="25"
                    @click.stop="delEvent(child, 'plug-in')"
                  />
                </div>
              </div>
            </el-tooltip>
          </el-col>
        </el-row>
      </li>
    </ul>

    <div v-show="isEdit" class="pending-listing-wrap">
      <div class="pending-header">
        <span class="title">
          <AppIcon name="icon-weifenzu" class="iconfont icon" />
          {{ $t('pluginLibrary.pendingListing') }}
        </span>
        <el-button link type="primary" @click="checkAll">
          {{ $t('pluginLibrary.selectAll') }}
        </el-button>
        <el-button link type="primary" @click="shelveEvent">
          {{ $t('pluginLibrary.shelveAll') }}
        </el-button>
      </div>
      <el-checkbox-group v-model="checkValue">
        <el-row :gutter="16">
          <el-col
            v-for="item in pendingListing"
            :key="item.id"
            :span="8"
            class="item-col"
          >
            <el-tooltip placement="top" popper-class="plugin-library-tooltip">
              <template #content>
                <div class="tooltip-flex">
                  <span class="label">{{ $t('pluginLibrary.mainTitle') }}</span>
                  <span class="value">{{ item.title }}</span>
                </div>
                <div class="tooltip-flex">
                  <span class="label">{{ $t('pluginLibrary.subtitle') }}</span>
                  <span class="value">{{ item.subtitle }}</span>
                </div>
              </template>
              <div class="gutter-row pending-row">
                <el-checkbox :label="item.id">
                  <div class="pending-item">
                    <img
                      :src="formatProcessUrl(item.iconUrl)"
                      alt=""
                      class="logo"
                    />
                    <div class="content-box">
                      <span class="title ellipsis">{{ item.title }}</span>
                      <span class="subtitle ellipsis">{{ item.subtitle }}</span>
                    </div>
                  </div>
                </el-checkbox>
                <div class="option-box">
                  <AppIcon
                    class="option-btn"
                    name="icon-edit-badge"
                    :size="25"
                    @click.prevent.stop="CEPlugInShow(item)"
                  />
                  <AppIcon
                    class="option-btn"
                    name="icon-delete-badge"
                    :size="25"
                    @click.prevent.stop="delEvent(item, 'plug-in')"
                  />
                </div>
              </div>
            </el-tooltip>
          </el-col>
        </el-row>
      </el-checkbox-group>
    </div>

    <CEPlugIn ref="cePlugInRef" @submit-after="initAllInfo" />
  </div>
</template>

<style scoped>
.title-box {
  display: flex;
  justify-content: flex-end;
  gap: 20px;
  padding: 10px 0;
  margin: 0;
}

.iconfont {
  font-size: 26px;
}

.type-list {
  display: flex;
  flex-direction: column;
  gap: 20px;
  margin: 0;
  padding: 0 0 20px;
}

.type-list li {
  list-style: none;
}

.header-box {
  display: flex;
  align-items: center;
  gap: 10px;
  margin-bottom: 10px;
}

.header-box .iconfont {
  color: var(--el-text-color-regular);
}

.header-box:hover .del-btn {
  display: block;
}

.group-logo {
  width: 25px;
  height: 25px;
  object-fit: contain;
}

.group-name {
  font-size: 16px;
  font-weight: 600;
  color: var(--el-text-color-primary);
}

.group-name--editable {
  cursor: pointer;
}

.group-input {
  width: 350px;
}

.del-btn {
  display: none;
  width: 18px;
  height: 18px;
  cursor: pointer;
}

.item-col {
  margin-bottom: 16px;
}

.gutter-row {
  position: relative;
  z-index: 1;
  display: flex;
  align-items: center;
  gap: 10px;
  padding: 15px;
  background: var(--el-bg-color);
  border: 1px solid var(--el-border-color-lighter);
  border-radius: 6px;
  box-shadow: 0 2px 6px rgb(0 0 0 / 6%);
  transition: all 0.3s ease;
  cursor: pointer;
}

.gutter-row:hover {
  z-index: 10;
  transform: scale(1.03);
  box-shadow: 0 10px 20px rgb(0 0 0 / 12%);
}

.gutter-row:hover .option-box {
  display: flex;
}

.gutter-row:hover .title {
  color: #1890ff;
}

.logo {
  width: 40px;
  height: 40px;
  border-radius: 6px;
  object-fit: cover;
  flex-shrink: 0;
  transition: transform 0.3s ease;
}

.gutter-row:hover .logo {
  transform: scale(1.05);
}

.content-box {
  display: flex;
  flex: 1;
  flex-direction: column;
  gap: 5px;
  min-width: 0;
  overflow: hidden;
}

.title {
  color: #f1404b;
  font-weight: bold;
}

.subtitle {
  font-size: 12px;
  color: var(--el-text-color-secondary);
}

.ellipsis {
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.option-box {
  display: none;
  flex-shrink: 0;
  gap: 10px;
  align-items: center;
}

.option-btn {
  width: 25px;
  height: 25px;
  cursor: pointer;
}

.pending-listing-wrap .pending-header {
  display: flex;
  align-items: center;
  gap: 10px;
  padding: 10px 0;
  margin: 0;
}

.pending-listing-wrap .pending-header .title {
  display: flex;
  align-items: center;
  gap: 10px;
  margin-right: 30px;
  color: var(--el-text-color-primary);
}

.pending-listing-wrap .pending-header .title .iconfont {
  color: var(--el-text-color-regular);
}

.pending-row {
  width: 100%;
}

.pending-row :deep(.el-checkbox) {
  display: flex;
  align-items: center;
  width: 100%;
  height: auto;
  margin-right: 0;
  white-space: normal;
}

.pending-row :deep(.el-checkbox__label) {
  flex: 1;
  min-width: 0;
  padding-left: 8px;
}

.pending-item {
  display: flex;
  align-items: center;
  gap: 10px;
  width: 100%;
}

.tooltip-flex {
  display: flex;
  gap: 4px;
  overflow-wrap: anywhere;
}

.tooltip-flex .label {
  flex-shrink: 0;
}

html.dark .gutter-row,
body.dark .gutter-row,
.dark .gutter-row {
  background: var(--el-fill-color-dark, var(--el-fill-color));
  border-color: var(--el-border-color);
  box-shadow: 0 2px 8px rgb(0 0 0 / 28%);
}

html.dark .gutter-row:hover,
body.dark .gutter-row:hover,
.dark .gutter-row:hover {
  background: var(--el-fill-color);
  box-shadow: 0 8px 20px rgb(0 0 0 / 38%);
}
</style>

<style lang="less">
/* 暗色主题：悬浮提示与页面背景一致，避免白底突兀 */
html.dark .plugin-library-tooltip.el-popper.is-light,
body.dark .plugin-library-tooltip.el-popper.is-light,
.dark .plugin-library-tooltip.el-popper.is-light {
  color: var(--el-text-color-primary);
  background: var(--el-bg-color-overlay);
  border: 1px solid var(--el-border-color);
}

html.dark .plugin-library-tooltip.el-popper.is-light .el-popper__arrow::before,
body.dark .plugin-library-tooltip.el-popper.is-light .el-popper__arrow::before,
.dark .plugin-library-tooltip.el-popper.is-light .el-popper__arrow::before {
  background: var(--el-bg-color-overlay);
  border: 1px solid var(--el-border-color);
}
</style>

<script setup lang="ts">
import { computed, nextTick, onMounted, ref } from 'vue';

import { $t } from '@vben/locales';

import { Delete, Plus } from '#/components/AppIcon/element-plus';
import { ElMessage, ElMessageBox } from 'element-plus';

import {
  deleteMaterialTagDelApi,
  postMaterialSearchTagListApi,
  postMaterialTagAddApi,
  postMaterialTagCancelApi,
  postMaterialTagSaveApi,
  putMaterialTagUpdateApi,
} from '#/api';
import { useDictStore, useSourceMaterialStore } from '#/store';
import { trailingThrottle } from '#/utils/throttle';

type ColumnItem = {
  content?: string;
  label?: string;
  name?: string;
  prop?: string;
};

const dictStore = useDictStore();
const store = useSourceMaterialStore();

const columns = ref<ColumnItem[]>([]);
const rowInfo = ref<Record<string, any>>({});
const addView = ref(false);
const updateView = ref(false);
const updateInfo = ref<Record<string, any>>({});
const value = ref('');
const dragOverItem = ref<null | number | string>(null);
const tagDetailList = ref<Array<Record<string, any>>>([]);
const checkTagIds = ref<Array<number | string>>([]);
const clickTimeout = ref<ReturnType<typeof setTimeout>>();
const inputAddRef = ref();

const tagListTotal = computed(() => store.tagListTotal);
const tagTotal = computed(() => store.tagTotal);
const tagList = computed(() => store.tagList);

async function init() {
  await store.getTagList();
  await store.getTagTotal();
  const materialLabel = dictStore.dictInfo?.MATERIAL_LABEL?.children || [];
  columns.value = materialLabel.map((el: Record<string, any>) => ({
    ...el,
    label: el.content,
    prop: el.name,
  }));
  if (columns.value[0]) geiTagDetail(columns.value[0]);
}

function geiTagDetail(item: ColumnItem) {
  rowInfo.value = item;
  store.getTagListTotal();
  getHttpTagDetail('type');
}

function addEvent() {
  addView.value = true;
  updateView.value = false;
  updateInfo.value = {};
  nextTick(() => inputAddRef.value?.focus());
}

function handleClick(row: Record<string, any>) {
  if (clickTimeout.value) clearTimeout(clickTimeout.value);
  clickTimeout.value = setTimeout(() => getTagDetail(row), 300);
}

function getTagDetail(row: Record<string, any>) {
  rowInfo.value = { ...row };
  getHttpTagDetail('tag');
  store.getTagTotal();
}

function dblclickEvent(row: Record<string, any>) {
  if (clickTimeout.value) clearTimeout(clickTimeout.value);
  enableEdit(row);
}

function enableEdit(row: Record<string, any>) {
  addView.value = false;
  value.value = '';
  rowInfo.value = { ...row };
  updateInfo.value = { ...row };
  updateView.value = true;
  nextTick(() => {
    const input = document.querySelector<HTMLInputElement>(
      `[data-tag-edit="${row.id}"]`,
    );
    input?.focus();
  });
}

async function delEvent(row: Record<string, any>) {
  try {
    await ElMessageBox.confirm(
      $t('sourceMaterial.tagManage.deleteGroupConfirm', {
        name: row.groupName,
      }),
      $t('common.prompt'),
      {
        confirmButtonText: $t('sourceMaterial.tagManage.confirmYes'),
        cancelButtonText: $t('sourceMaterial.tagManage.confirmNo'),
        type: 'warning',
      },
    );
    await deleteMaterialTagDelApi({ labelGroupId: row.id });
    ElMessage.success($t('sourceMaterial.body.successMessage'));
    await init();
  } catch (err) {
    if (err !== 'cancel') console.log(err);
  }
}

async function onBlur(type: 'add' | 'update') {
  try {
    let text = value.value;
    let apiFn: typeof postMaterialTagSaveApi = postMaterialTagSaveApi;
    if (type === 'update') {
      text = updateInfo.value.groupName;
      apiFn = putMaterialTagUpdateApi;
    }
    if (!(text && text.trim())) {
      if (type === 'update') {
        updateView.value = false;
        updateInfo.value = {};
      } else {
        addView.value = false;
        value.value = '';
      }
      return;
    }
    await apiFn({ groupName: text.trim(), id: updateInfo.value.id });
    ElMessage.success($t('sourceMaterial.body.successMessage'));
    if (type === 'update') {
      updateView.value = false;
      updateInfo.value = {};
    } else {
      addView.value = false;
      value.value = '';
    }
    await store.getTagList();
  } catch (error) {
    console.log(error);
    addView.value = false;
    value.value = '';
    updateView.value = false;
    updateInfo.value = {};
  }
}

const getHttpTagDetail = trailingThrottle(async (type: 'tag' | 'type') => {
  const data: Record<string, any> =
    type === 'tag'
      ? { groupId: rowInfo.value.id }
      : { materialLabelEnum: rowInfo.value.prop };
  const res: any = await postMaterialSearchTagListApi(data);
  tagDetailList.value = res?.data || [];
}, 300);

function checkTag(row: Record<string, any>) {
  const index = checkTagIds.value.indexOf(row.id);
  if (index === -1) checkTagIds.value.push(row.id);
  else checkTagIds.value.splice(index, 1);
}

function onDragStart(tag: Record<string, any>, e: DragEvent) {
  if (!checkTagIds.value.includes(tag.id)) {
    checkTagIds.value.push(tag.id);
  }
  e.dataTransfer?.setData('text/plain', JSON.stringify(checkTagIds.value));
}

function onDragStartTag(e: DragEvent) {
  e.dataTransfer?.setData('text/plain', JSON.stringify(checkTagIds.value));
}

function onDragOver(e: DragEvent, itemId: number | string) {
  e.preventDefault();
  dragOverItem.value = itemId;
}

function onDragEnter(itemId: number | string) {
  dragOverItem.value = itemId;
}

function onDragLeave() {
  dragOverItem.value = null;
}

async function onDrop(dropEvent: DragEvent, targetGroup: Record<string, any>) {
  dropEvent.preventDefault();
  dragOverItem.value = null;
  const labelIds = JSON.parse(
    dropEvent.dataTransfer?.getData('text/plain') || '[]',
  );
  try {
    await postMaterialTagAddApi({
      labelIds,
      labelGroupId: targetGroup.id,
    });
    await store.getTagTotal();
    await store.getTagListTotal();
    ElMessage.success($t('sourceMaterial.body.successMessage'));
    checkTagIds.value = [];
  } catch (error) {
    console.error(error);
  }
}

async function confirmDeleteTag(tag: Record<string, any>) {
  try {
    await ElMessageBox.confirm(
      $t('sourceMaterial.tagManage.detachConfirm', {
        group: rowInfo.value.groupName,
        tag: tag.labelName,
      }),
      $t('common.prompt'),
      {
        confirmButtonText: $t('sourceMaterial.tagManage.confirmYes'),
        cancelButtonText: $t('sourceMaterial.tagManage.confirmNo'),
        type: 'warning',
      },
    );
    await postMaterialTagCancelApi({
      labelIds: [tag.id],
      labelGroupId: rowInfo.value.id,
    });
    await store.getTagTotal();
    await store.getTagListTotal();
    ElMessage.success($t('sourceMaterial.body.successMessage'));
    getHttpTagDetail('tag');
  } catch (err) {
    if (err !== 'cancel') console.log(err);
  }
}

onMounted(() => {
  init();
});
</script>

<template>
  <div class="tag_wrap">
    <div class="left_section">
      <ul class="type_list">
        <li
          v-for="item in columns"
          :key="item.prop"
          :class="{ active: rowInfo.prop === item.prop }"
          @click="geiTagDetail(item)"
        >
          {{ item.label
          }}<template v-if="tagListTotal[item.prop!] > 0"
            >({{ tagListTotal[item.prop!] }})</template
          >
        </li>
      </ul>

      <div class="title_section">
        <span>{{ $t('sourceMaterial.tagManage.groupSectionTitle') }}</span>
        <el-icon class="add_icon" @click="addEvent"><Plus /></el-icon>
      </div>

      <ul class="tag_list">
        <li v-if="addView">
          <el-input
            ref="inputAddRef"
            v-model="value"
            size="small"
            :maxlength="10"
            :placeholder="$t('sourceMaterial.tagManage.inputPlaceholder')"
            @keyup.enter="onBlur('add')"
            @blur="onBlur('add')"
          />
        </li>
        <li
          v-for="item in tagList"
          :key="item.id"
          :class="{
            active: rowInfo.id === item.id,
            'drag-over': dragOverItem === item.id,
          }"
          draggable="true"
          @dblclick.stop="dblclickEvent(item)"
          @click="handleClick(item)"
          @dragover.prevent="onDragOver($event, item.id)"
          @dragenter="onDragEnter(item.id)"
          @dragleave="onDragLeave"
          @drop="onDrop($event, item)"
          @dragstart="onDragStartTag($event)"
        >
          <span class="label_text">
            <el-input
              v-if="updateView && updateInfo.id === item.id"
              v-model="updateInfo.groupName"
              size="small"
              :data-tag-edit="item.id"
              :maxlength="10"
              :placeholder="$t('sourceMaterial.tagManage.inputPlaceholder')"
              @blur="onBlur('update')"
              @keyup.enter="onBlur('update')"
            />
            <template v-else>
              <el-tooltip placement="left" :content="item.groupName">
                <span class="text ellipsis">{{ item.groupName }}</span>
              </el-tooltip>
            </template>
            <template v-if="tagTotal[item.id] > 0"
              >({{ tagTotal[item.id] }})</template
            >
          </span>
          <div class="delete_icon_wrapper">
            <el-icon @click.stop="delEvent(item)"><Delete /></el-icon>
          </div>
        </li>
      </ul>
    </div>

    <div class="right_section">
      <div class="title_section">
        {{ rowInfo.groupName || rowInfo.label
        }}<template v-if="rowInfo.num > 0">({{ rowInfo.num }})</template>
      </div>

      <ul v-if="tagDetailList.length">
        <li
          v-for="item in tagDetailList"
          :key="item.id"
          class="tag_item"
          :class="{ active: checkTagIds.includes(item.id) }"
          draggable="true"
          @click="checkTag(item)"
          @dragstart="onDragStart(item, $event)"
        >
          <span>{{ item.labelName }}</span>
          <el-icon
            v-show="rowInfo.id"
            class="tag_delete_icon"
            @click.stop="confirmDeleteTag(item)"
          >
            <Delete />
          </el-icon>
        </li>
      </ul>

      <el-empty
        v-else
        class="result_wrapper"
        :description="$t('sourceMaterial.tagManage.emptyResultTitle')"
      />
    </div>
  </div>
</template>

<style scoped lang="less">
.tag_wrap {
  display: flex;
  height: 100%;
}
.left_section {
  border-right: 1px solid #d9d9d9;
  flex-shrink: 0;
  min-width: 140px;
  padding-right: 10px;
  .type_list {
    margin-bottom: 40px;
    min-height: 160px;
    li {
      padding: 5px 10px;
      cursor: pointer;
      &:hover,
      &.active {
        box-shadow: 0 2px 8px rgba(0, 0, 0, 0.15);
        background-color: #e6f7ff;
      }
    }
  }
  .title_section {
    display: flex;
    justify-content: space-between;
    align-items: center;
    padding: 5px 10px 5px 0;
    .add_icon {
      cursor: pointer;
      color: #1890ff;
    }
  }
  .tag_list {
    display: flex;
    flex-direction: column;
    max-height: 65vh;
    overflow-y: auto;
    li {
      padding: 5px 10px;
      width: 160px;
      display: flex;
      justify-content: space-between;
      align-items: center;
      border: 2px dashed transparent;
      .label_text {
        flex: 1;
        display: flex;
        align-items: center;
        .text {
          max-width: 100px;
        }
      }
      .delete_icon_wrapper {
        display: none;
        color: #f5222d;
        cursor: pointer;
      }
      &:hover,
      &.active {
        box-shadow: 0 2px 8px rgba(0, 0, 0, 0.15);
        background-color: #e6f7ff;
        .delete_icon_wrapper {
          display: block;
        }
      }
      &.drag-over {
        border: 2px dashed #1890ff;
      }
    }
  }
}
.right_section {
  padding: 0 20px 10px;
  flex: 1;
  display: flex;
  flex-direction: column;
  overflow-y: auto;
  max-height: calc(100vh - 220px);
  .title_section {
    border-bottom: 1px solid #d9d9d9;
    padding: 10px 0;
    margin-bottom: 10px;
    font-weight: bold;
  }
  .result_wrapper {
    flex: 1;
  }
  ul {
    display: flex;
    flex-wrap: wrap;
  }
  .tag_item {
    position: relative;
    border-radius: 20px;
    background: linear-gradient(32deg, #03a9f4, #f441a5, #ffeb3b, #03a9f4);
    padding: 0;
    margin-right: 10px;
    margin-top: 10px;
    span {
      cursor: pointer;
      display: inline-block;
      min-width: 60px;
      border-radius: 20px;
      padding: 2px 15px;
      background: #ffffff10;
      backdrop-filter: blur(20px);
    }
    .tag_delete_icon {
      display: none;
      position: absolute;
      top: -5px;
      right: -5px;
      cursor: pointer;
      color: #f5222d;
    }
    &:hover .tag_delete_icon {
      display: block;
    }
    &.active span {
      backdrop-filter: blur(0);
      color: #fff;
    }
  }
}
</style>

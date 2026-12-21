<script setup lang="ts">
import { computed, inject, nextTick, ref, watch, watchEffect } from 'vue';

import { $t } from '@vben/locales';

import {
  Clock,
  Folder,
  Loading,
  Plus,
  View,
} from '#/components/AppIcon/element-plus';
import { ElMessage, ElMessageBox } from 'element-plus';

import {
  deleteMaterialBatchDeleteApi,
  postMaterialAddTagListApi,
  postMaterialBatchDownloadApi,
  postMaterialCancelFolderApi,
  postMaterialCancelTagListApi,
  postMaterialFolderAddApi,
  postMaterialSaveTagListApi,
  postMaterialSearchNameTagApi,
  postMaterialUpdateApi,
  putMaterialBatchCallbackApi,
} from '#/api';
import { useSourceMaterialStore } from '#/store';
import { formatProcessUrl } from '#/utils/asset-url';
import { mediaManager } from '#/utils/mediaResourceManager';

import {
  filterTree,
  isMaterialVideo,
  parseMaterialDownloadFilename,
  traverseTree,
} from '../utils';

const store = useSourceMaterialStore();

const openMaterialPreview = inject<(materialId: number | string) => void>(
  'openMaterialPreview',
  () => {},
);

const visibleTagInput = ref(false);
const newTag = ref('');
const tagOptions = ref<Array<Record<string, any>>>([]);
const treeInputVal = ref('');
const selectedFolders = ref<{ checked: Array<number | string> }>({
  checked: [],
});
const selectedDefaultFolders = ref<Array<number | string>>([]);
const showFolderInput = ref(false);
const filteredFolderOptions = ref<Array<Record<string, any>>>([]);
const materialInfo = ref<Record<string, any>>({});
const downImgLoading = ref(false);
const fileNameRef = ref();
const remarksRef = ref();
const detailMediaSrc = ref('');
const firstFrameUrl = ref('');

const checkMaterials = computed(() => store.checkMaterials);
const materialList = computed(() => store.materialList);
const materialClassify = computed(() => store.materialClassify);
const materialListTotalNum = computed(() => store.materialListTotalNum);
const folderTree = computed(() => store.folderTree);
const checkMaterialIds = computed(() => store.checkMaterialIds);
const activeMaterialClassify = computed(() => store.activeMaterialClassify);

const tagLists = computed(() => {
  if (checkMaterials.value.length <= 1) {
    return materialInfo.value.labelInfos || [];
  }
  const labelCount = checkMaterials.value
    .flatMap((el) => el.labelInfos || [])
    .reduce<Record<string, number>>((acc, info) => {
      acc[info.id] = (acc[info.id] || 0) + 1;
      return acc;
    }, {});
  return Object.entries(labelCount)
    .filter(([, count]) => count === checkMaterials.value.length)
    .map(([id]) =>
      checkMaterials.value[0]?.labelInfos?.find(
        (info: Record<string, any>) => info.id === id,
      ),
    )
    .filter(Boolean);
});

const folderLists = computed(() => {
  if (checkMaterials.value.length <= 1) {
    return materialInfo.value.folderInfos || [];
  }
  const folderCount = checkMaterials.value
    .flatMap((el) => el.folderInfos || [])
    .reduce<Record<string, number>>((acc, info) => {
      acc[info.id] = (acc[info.id] || 0) + 1;
      return acc;
    }, {});
  return Object.entries(folderCount)
    .filter(([, count]) => count === checkMaterials.value.length)
    .map(([id]) =>
      checkMaterials.value[0]?.folderInfos?.find(
        (info: Record<string, any>) => info.id === id,
      ),
    )
    .filter(Boolean);
});

const localizedColumns = computed(() => [
  {
    label: $t('sourceMaterial.detail.rating'),
    prop: 'fileScore',
    type: 'rate',
  },
  { label: $t('sourceMaterial.detail.dimension'), prop: 'fileDimension' },
  { label: $t('sourceMaterial.detail.size'), prop: 'fileSize' },
  { label: $t('sourceMaterial.detail.format'), prop: 'fileType' },
  { label: $t('sourceMaterial.detail.addDate'), prop: 'addDate', type: 'date' },
  {
    label: $t('sourceMaterial.detail.createDate'),
    prop: 'createTime',
    type: 'date',
  },
]);

watch(
  checkMaterials,
  () => {
    materialInfo.value = checkMaterials.value?.length
      ? JSON.parse(JSON.stringify(checkMaterials.value[0]))
      : {};
  },
  { deep: true, immediate: true },
);

watch(
  () => materialInfo.value?.fileUrl,
  async (url) => {
    if (!url || !checkMaterials.value?.length) {
      detailMediaSrc.value = '';
      firstFrameUrl.value = '';
      return;
    }

    const isVideo = isMaterialVideo(materialInfo.value.fileType);
    if (isVideo) {
      // 视频 — 取首帧（同步读取，VideoThumbnail canplay 时已写入）
      const normalizedUrl = formatProcessUrl(url) || url;
      firstFrameUrl.value = mediaManager.getFirstFrame(normalizedUrl) || '';
      detailMediaSrc.value = '';
    } else {
      // 图片 — 取 Blob 缓存
      firstFrameUrl.value = '';
      try {
        const resolvedUrl = formatProcessUrl(url) || url;
        detailMediaSrc.value = await mediaManager.getResource(resolvedUrl);
      } catch {
        detailMediaSrc.value = formatProcessUrl(url) || url;
      }
    }
  },
);

// 首帧就绪时自动刷新详情面板
watchEffect(() => {
  if (!isMaterialVideo(materialInfo.value?.fileType)) return;
  void mediaManager.frameVersion.value;
  const url = materialInfo.value?.fileUrl;
  if (!url) return;
  const normalizedUrl = formatProcessUrl(url) || url;
  firstFrameUrl.value = mediaManager.getFirstFrame(normalizedUrl) || '';
});

function formatDate(value?: string) {
  if (!value) return '';
  const date = new Date(value);
  if (Number.isNaN(date.getTime())) return value;
  return date.toLocaleString('zh-CN', { hour12: false });
}

function formatNow() {
  return formatDate(new Date().toISOString());
}

function keyupEnter(domRef: typeof fileNameRef) {
  nextTick(() => domRef.value?.blur());
}

async function updateMaterialInfoFn(type: 'fileName' | 'remarks') {
  try {
    if (checkMaterials.value[0]?.[type] === materialInfo.value[type]) return;
    if (type === 'fileName' && !materialInfo.value.fileName?.trim()) {
      materialInfo.value.fileName = checkMaterials.value[0].fileName;
      return;
    }
    await postMaterialUpdateApi({
      id: materialInfo.value.id,
      fileName: materialInfo.value.fileName,
      remarks: materialInfo.value.remarks,
    });
    const material = materialList.value.find(
      (item) => item.id === materialInfo.value.id,
    );
    if (material) {
      material.fileName = materialInfo.value.fileName;
      material.remarks = materialInfo.value.remarks;
      store.setCheckMaterials([{ ...materialInfo.value }]);
    }
  } catch (error) {
    console.log(error);
  }
}

function showTagInput() {
  visibleTagInput.value = true;
}

function showTagInputBlur() {
  newTag.value = '';
  tagOptions.value = [];
  visibleTagInput.value = false;
}

async function fetchTagSuggestions(
  query: string,
  cb: (results: Array<{ value: string }>) => void,
) {
  const labelName = query.trim();
  if (!labelName) {
    tagOptions.value = [];
    cb([]);
    return;
  }
  try {
    const res: any = await postMaterialSearchNameTagApi({ labelName });
    const exists = (res?.data || []).some(
      (tag: Record<string, any>) => tag.labelName === labelName,
    );
    tagOptions.value = exists
      ? [...(res?.data || [])]
      : [{ id: '', labelName }, ...(res?.data || [])];
    cb(tagOptions.value.map((op) => ({ value: op.labelName })));
  } catch (error) {
    console.log(error);
    cb([]);
  }
}

function getTagDisplayName(tag: Record<string, any>) {
  return tag.name || tag.labelName || '';
}

function resolveTagName(tag: string | Record<string, any>) {
  if (typeof tag === 'string') return tag;
  return tag.value ?? tag.labelName ?? '';
}

async function autoCompleteSelect(tag: string | Record<string, any>) {
  const tagName = resolveTagName(tag).trim();
  if (!tagName) return;
  try {
    let row = tagOptions.value.find((el) => el.labelName === tagName);
    if (!row?.id) {
      const res: any = await postMaterialSaveTagListApi({ labelName: tagName });
      row = { id: res?.data?.id, labelName: tagName };
    }
    await postMaterialAddTagListApi({
      materialIds: checkMaterialIds.value,
      materialLabelId: row.id,
    });
    updateMaterialListTags({ ...row, name: row.labelName }, 'add');
    showTagInputBlur();
    await store.getMaterialTypeTotal();
  } catch (error) {
    console.log(error);
  }
}

async function handleCloseTag(tag: Record<string, any>) {
  try {
    await postMaterialCancelTagListApi({
      materialIds: checkMaterialIds.value,
      materialLabelId: tag.id,
    });
    updateMaterialListTags(tag, 'remove');
    await store.getMaterialTypeTotal();
  } catch (error) {
    console.log(error);
  }
}

function updateMaterialListTags(
  tag: Record<string, any>,
  action: 'add' | 'remove',
) {
  ElMessage.success($t('common.operationSuccess'));
  if (checkMaterialIds.value.length > 1) {
    checkMaterialIds.value.forEach((id) => {
      const material = materialList.value.find((item) => item.id === id);
      if (material) updateTags(material, tag, action);
    });
  } else {
    const material = materialList.value.find(
      (item) => item.id === materialInfo.value.id,
    );
    if (material) updateTags(material, tag, action);
  }
}

function updateTags(
  material: Record<string, any>,
  tag: Record<string, any>,
  action: 'add' | 'remove',
) {
  let labelInfos = material.labelInfos || [];
  const index = labelInfos.findIndex(
    (ele: Record<string, any>) => ele.id === tag.id,
  );
  if (action === 'add' && index === -1) labelInfos.push(tag);
  else if (action === 'remove') {
    labelInfos = labelInfos.filter((t: Record<string, any>) => t.id !== tag.id);
  }
  if (!material.addDate) material.addDate = formatNow();
  material.labelInfos = labelInfos;
}

function searchFolderChange() {
  const val = treeInputVal.value.toLowerCase();
  filteredFolderOptions.value = val
    ? filterTree(folderTree.value, val)
    : [...folderTree.value];
}

function showFolderDrawer() {
  if (!folderTree.value?.length) {
    ElMessage.warning($t('sourceMaterial.detail.createFolderFirst'));
    return;
  }
  const defaultCheckedKeys = folderLists.value.map(
    (el: Record<string, any>) => el.id,
  );
  selectedFolders.value = { checked: defaultCheckedKeys };
  selectedDefaultFolders.value = [...defaultCheckedKeys];
  filteredFolderOptions.value = [...folderTree.value];
  showFolderInput.value = true;
}

function hasFolderSelectionChanged(
  newFolderIds: Array<number | string>,
  oldFolderIds: Array<number | string>,
) {
  if (newFolderIds.length !== oldFolderIds.length) return true;
  const oldSet = new Set(oldFolderIds);
  return !newFolderIds.every((id) => oldSet.has(id));
}

async function closeFolderDrawer() {
  try {
    const folderIds = selectedFolders.value.checked;
    const materialIds = checkMaterialIds.value;
    const folderDelIds = selectedDefaultFolders.value.filter(
      (folderId) => !folderIds.includes(folderId),
    );
    if (hasFolderSelectionChanged(folderIds, selectedDefaultFolders.value)) {
      await postMaterialFolderAddApi({
        folderIds,
        materialIds,
        folderDelIds,
      });
      const folderList: Array<Record<string, any>> = [];
      traverseTree(folderTree.value, folderList, folderIds);
      updateMaterialListFolders(folderList, 'add');
    }
    treeInputVal.value = '';
    searchFolderChange();
    showFolderInput.value = false;
  } catch (error) {
    console.log(error);
  }
}

async function handleCloseFolder(removedFolder: Record<string, any>) {
  try {
    await postMaterialCancelFolderApi({
      materialIds: checkMaterialIds.value,
      folderIds: [removedFolder.id],
    });
    updateMaterialListFolders(removedFolder, 'remove');
  } catch (error) {
    console.log(error);
  }
}

function updateMaterialListFolders(
  folder: Array<Record<string, any>> | Record<string, any>,
  action: 'add' | 'remove',
) {
  ElMessage.success($t('common.operationSuccess'));
  store.getMaterialTypeTotal();
  store.getFolderTree();
  const materials =
    checkMaterialIds.value.length > 1
      ? checkMaterialIds.value
          .map((id) => materialList.value.find((item) => item.id === id))
          .filter(Boolean)
      : [materialList.value.find((item) => item.id === materialInfo.value.id)];
  materials.forEach((material) => {
    if (material) updateFolders(material, folder, action);
  });
}

function updateFolders(
  material: Record<string, any>,
  folder: Array<Record<string, any>> | Record<string, any>,
  action: 'add' | 'remove',
) {
  if (action === 'add') {
    const folderArr = Array.isArray(folder) ? folder : [folder];
    if (checkMaterialIds.value.length > 1) {
      const folderSet = new Set(folderArr.map((f) => f.id));
      const filteredFolders = (material.folderInfos || []).filter(
        (f: Record<string, any>) =>
          !folderSet.has(f.id) && !selectedDefaultFolders.value.includes(f.id),
      );
      const newFolders = folderArr.filter(
        (f) =>
          !filteredFolders.some((ff: Record<string, any>) => ff.id === f.id),
      );
      material.folderInfos = [...filteredFolders, ...newFolders];
    } else {
      material.folderInfos = [...folderArr];
    }
    if (!material.addDate) material.addDate = formatNow();
  } else if (action === 'remove') {
    const removed = folder as Record<string, any>;
    material.folderInfos = (material.folderInfos || []).filter(
      (f: Record<string, any>) => f.id !== removed.id,
    );
  }
}

function previewShow() {
  const id = materialInfo.value?.id;
  if (id) openMaterialPreview(id);
}

async function handleDownloadMaterial() {
  if (!checkMaterialIds.value.length) {
    ElMessage.warning($t('sourceMaterial.detail.selectMaterialFirst'));
    return;
  }
  try {
    await ElMessageBox.confirm(
      $t('sourceMaterial.detail.confirmDownload', {
        count: checkMaterialIds.value.length,
      }),
      $t('common.prompt'),
      {
        confirmButtonText: $t('common.yes'),
        cancelButtonText: $t('common.no'),
        type: 'info',
      },
    );
    downImgLoading.value = true;
    const res: any = await postMaterialBatchDownloadApi({
      ids: checkMaterialIds.value,
    });
    const contentDisposition =
      res?.headers?.['content-disposition'] ||
      res?.headers?.['Content-Disposition'] ||
      '';
    const filename = parseMaterialDownloadFilename(contentDisposition);
    const blob = res?.data instanceof Blob ? res.data : new Blob([res.data]);
    const objectUrl = URL.createObjectURL(blob);
    const a = document.createElement('a');
    a.href = objectUrl;
    a.download = filename;
    document.body.append(a);
    a.click();
    a.remove();
    URL.revokeObjectURL(objectUrl);
  } catch (err) {
    if (err !== 'cancel') console.log(err);
  } finally {
    downImgLoading.value = false;
  }
}

async function handleDeleteMaterial() {
  if (!checkMaterialIds.value.length) {
    ElMessage.warning($t('sourceMaterial.detail.selectMaterialFirst'));
    return;
  }
  try {
    await ElMessageBox.confirm(
      $t('sourceMaterial.detail.confirmDelete', {
        count: checkMaterialIds.value.length,
      }),
      $t('common.prompt'),
      {
        confirmButtonText: $t('common.yes'),
        cancelButtonText: $t('common.no'),
        type: 'warning',
      },
    );
    await deleteMaterialBatchDeleteApi({ ids: checkMaterialIds.value });
    store.setMaterialList(
      materialList.value.filter(
        (item) => !checkMaterialIds.value.includes(item.id),
      ),
    );
    store.setCheckMaterials([]);
    store.setCheckMaterialIds([]);
    await store.getMaterialTypeTotal();
    await store.getFolderTree();
  } catch (err) {
    if (err !== 'cancel') console.log(err);
  }
}

async function handleReloadMaterial() {
  if (!checkMaterialIds.value.length) {
    ElMessage.warning($t('sourceMaterial.detail.selectMaterialFirst'));
    return;
  }
  try {
    await ElMessageBox.confirm(
      $t('sourceMaterial.detail.confirmRestore', {
        count: checkMaterialIds.value.length,
      }),
      $t('common.prompt'),
      {
        confirmButtonText: $t('common.yes'),
        cancelButtonText: $t('common.no'),
        type: 'info',
      },
    );
    await putMaterialBatchCallbackApi({ ids: checkMaterialIds.value });
    store.setMaterialList(
      materialList.value.filter(
        (item) => !checkMaterialIds.value.includes(item.id),
      ),
    );
    store.setCheckMaterials([]);
    store.setCheckMaterialIds([]);
    await store.getMaterialTypeTotal();
    await store.getMaterialTotalNum();
  } catch (err) {
    if (err !== 'cancel') console.log(err);
  }
}
</script>

<template>
  <div>
    <div v-show="!checkMaterials.length" class="base_wrap">
      <div class="title">
        {{
          materialClassify.folderName ||
          materialClassify.label ||
          materialClassify.content
        }}
      </div>
      <div class="header_box">{{ $t('sourceMaterial.detail.baseInfo') }}</div>
      <div class="body_wrap">
        <p v-show="materialClassify.id">
          <span class="label">{{
            $t('sourceMaterial.detail.folderCount')
          }}</span>
          <span class="value"
            >：{{ materialListTotalNum.totalFolderNum || 0 }}</span
          >
        </p>
        <p>
          <span class="label">{{ $t('sourceMaterial.detail.fileCount') }}</span>
          <span class="value"
            >：{{ materialListTotalNum.totalFileNum || 0 }}</span
          >
        </p>
        <p>
          <span class="label">{{ $t('sourceMaterial.detail.fileSize') }}</span>
          <span class="value"
            >：{{ materialListTotalNum.totalFileSize || 0 }}</span
          >
        </p>
      </div>
    </div>

    <div
      v-show="checkMaterials.length === 1 && checkMaterials[0]?.id"
      class="file_info"
    >
      <div class="img_box" @click="previewShow">
        <template v-if="isMaterialVideo(materialInfo.fileType)">
          <img
            v-if="firstFrameUrl"
            :src="firstFrameUrl"
            class="material_img"
            alt=""
          />
          <div v-else class="video-loading-placeholder">
            <el-icon class="is-loading"><Loading /></el-icon>
            <span>{{ $t('common.videoLoading') }}</span>
          </div>
        </template>
        <img v-else class="material_img" :src="detailMediaSrc" alt="" />
        <div class="icon_box">
          <el-icon class="icon"><View /></el-icon>
        </div>
      </div>
      <el-input
        ref="fileNameRef"
        v-model="materialInfo.fileName"
        class="mt_10"
        size="small"
        :maxlength="20"
        :placeholder="$t('sourceMaterial.detail.materialName')"
        :disabled="activeMaterialClassify === 'RECYCLE_BIN'"
        @blur="updateMaterialInfoFn('fileName')"
        @keyup.enter="keyupEnter(fileNameRef)"
      />
      <el-input
        ref="remarksRef"
        v-model="materialInfo.remarks"
        class="mt_10"
        size="small"
        :maxlength="20"
        :placeholder="$t('sourceMaterial.detail.materialRemark')"
        :disabled="activeMaterialClassify === 'RECYCLE_BIN'"
        @blur="updateMaterialInfoFn('remarks')"
        @keyup.enter="keyupEnter(remarksRef)"
      />
    </div>

    <template v-if="activeMaterialClassify !== 'RECYCLE_BIN'">
      <div v-show="checkMaterials.length" class="tag_wrap">
        <div class="header_box">{{ $t('sourceMaterial.detail.tags') }}</div>
        <div class="tab_box">
          <ul>
            <li v-for="tag in tagLists" :key="tag.id">
              <el-tag type="primary" closable @close="handleCloseTag(tag)">
                {{
                  getTagDisplayName(tag).length > 6
                    ? `${getTagDisplayName(tag).slice(0, 6)}...`
                    : getTagDisplayName(tag)
                }}
              </el-tag>
            </li>
            <li>
              <el-tag class="add_tag" @click="showTagInput">
                <el-icon><Plus /></el-icon>
              </el-tag>
            </li>
          </ul>
          <div v-if="visibleTagInput" class="tag_input">
            <el-autocomplete
              v-model="newTag"
              value-key="value"
              :fetch-suggestions="fetchTagSuggestions"
              :placeholder="$t('sourceMaterial.detail.tagInput')"
              @select="autoCompleteSelect"
              @blur="showTagInputBlur"
            >
              <template #default="{ item }">
                <div class="select_option">
                  <span v-if="!item.id" class="fs_10">{{
                    $t('sourceMaterial.detail.newLabel')
                  }}</span>
                  <el-icon v-else class="select_option_icon"><Clock /></el-icon>
                  <span>{{ item.labelName || item.value }}</span>
                </div>
              </template>
            </el-autocomplete>
          </div>
        </div>
      </div>

      <div v-show="checkMaterials.length" class="folder_wrap">
        <div class="header_box">{{ $t('sourceMaterial.detail.folders') }}</div>
        <div class="tab_box">
          <ul>
            <li v-for="folder in folderLists" :key="folder.id">
              <el-tag
                type="success"
                closable
                @close="handleCloseFolder(folder)"
              >
                {{
                  folder.name?.length > 6
                    ? `${folder.name.slice(0, 6)}...`
                    : folder.name
                }}
              </el-tag>
            </li>
            <li>
              <el-tag class="add_tag" @click="showFolderDrawer">
                <el-icon><Plus /></el-icon>
              </el-tag>
            </li>
          </ul>
          <el-drawer
            v-model="showFolderInput"
            :title="$t('sourceMaterial.detail.selectFolder')"
            size="600px"
            destroy-on-close
            @close="closeFolderDrawer"
          >
            <el-input
              v-model="treeInputVal"
              :placeholder="$t('sourceMaterial.detail.folderSearch')"
              style="margin-bottom: 8px"
              @input="searchFolderChange"
            />
            <el-tree
              :data="filteredFolderOptions"
              node-key="id"
              show-checkbox
              check-strictly
              default-expand-all
              :props="{ label: 'folderName', children: 'children' }"
              :default-checked-keys="selectedFolders.checked"
              @check="
                (_node, info) => {
                  selectedFolders.checked = info.checkedKeys || [];
                }
              "
            >
              <template #default="{ data }">
                <el-icon class="icon_folder"><Folder /></el-icon>
                <span>{{ data.folderName }}</span>
              </template>
            </el-tree>
          </el-drawer>
        </div>
      </div>
    </template>

    <div
      v-if="checkMaterials.length === 1 && checkMaterials[0]?.id"
      class="base_info"
    >
      <div class="header_box">{{ $t('sourceMaterial.detail.baseInfo') }}</div>
      <div class="list">
        <div
          v-for="item in localizedColumns"
          :key="item.prop"
          class="list_item"
        >
          <div class="label">{{ item.label }}：</div>
          <div class="value">
            <template v-if="item.type === 'rate'">
              <el-rate
                v-if="checkMaterials[0][item.prop]"
                :model-value="checkMaterials[0][item.prop]"
                disabled
              />
              <template v-else>{{
                $t('sourceMaterial.detail.noRating')
              }}</template>
            </template>
            <template v-else-if="item.type === 'date'">
              {{ formatDate(checkMaterials[0][item.prop]) }}
            </template>
            <template v-else>{{ checkMaterials[0][item.prop] }}</template>
          </div>
        </div>
      </div>
    </div>

    <div v-show="checkMaterials.length" class="material_info">
      <div class="header_box">
        {{
          $t('sourceMaterial.detail.selectedMaterials', {
            count: checkMaterialIds.length,
          })
        }}
      </div>
      <div class="action-row">
        <el-button
          v-if="activeMaterialClassify === 'RECYCLE_BIN'"
          size="small"
          type="success"
          @click="handleReloadMaterial"
        >
          {{ $t('sourceMaterial.detail.restoreMaterial') }}
        </el-button>
        <template v-else>
          <el-button
            size="small"
            type="primary"
            :loading="downImgLoading"
            @click="handleDownloadMaterial"
          >
            {{ $t('sourceMaterial.detail.download') }}
          </el-button>
          <el-button size="small" type="danger" @click="handleDeleteMaterial">
            {{ $t('sourceMaterial.detail.delete') }}
          </el-button>
        </template>
      </div>
    </div>
  </div>
</template>

<style scoped lang="less">
.file_info {
  display: flex;
  flex-direction: column;
  align-items: center;
  .img_box {
    width: 120px;
    height: 120px;
    border: 1px solid #d9d9d9;
    display: flex;
    justify-content: center;
    align-items: center;
    padding: 5px;
    cursor: pointer;
    position: relative;
    img,
    :deep(.video-thumbnail) {
      width: 100%;
      height: 100%;
    }

    img,
    :deep(.video-thumbnail video) {
      max-width: 100%;
      max-height: 100%;
      object-fit: contain;
    }
    &:hover .icon_box {
      opacity: 1;
    }
    .icon_box {
      position: absolute;
      inset: 0;
      background-color: rgba(0, 0, 0, 0.5);
      opacity: 0;
      display: flex;
      justify-content: center;
      align-items: center;
      transition: all 0.3s;
      .icon {
        color: #fff;
        font-size: 16px;
      }
    }
  }
  .mt_10 {
    width: 100%;
    margin-top: 10px;
  }
}
.tag_wrap,
.folder_wrap,
.material_info,
.base_info {
  margin-top: 20px;

  .header_box {
    padding-bottom: 8px;
    margin-bottom: 8px;
    font-size: 13px;
    font-weight: bold;
    border-bottom: 1px solid var(--el-border-color-lighter);
    color: var(--el-text-color-primary);
  }

  .tab_box ul {
    display: flex;
    flex-wrap: wrap;
    gap: 5px;
    list-style: none;
    padding: 0;
    margin: 0;
  }

  .add_tag {
    cursor: pointer;
    border-style: dashed;
  }

  .tag_input {
    margin-top: 10px;
    width: 100%;
  }
}

.material_info {
  .header_box {
    margin-bottom: 10px;
    padding-bottom: 10px;
  }

  .action-row {
    display: flex;
    flex-wrap: wrap;
    gap: 8px;
  }
}

.base_info {
  .list {
    font-size: 12px;
    color: var(--el-text-color-regular);
  }

  .list_item {
    display: flex;
    align-items: center;
    margin-top: 8px;
    flex-wrap: wrap;
    line-height: 1.4;

    .label {
      flex-shrink: 0;
      width: 70px;
      text-align: right;
    }

    .value {
      flex: 1;
      min-width: 0;
      word-break: break-all;
    }

    :deep(.el-rate) {
      height: 18px;
    }
  }
}
.select_option {
  display: flex;
  align-items: center;
  gap: 5px;
  .fs_10 {
    font-size: 10px;
    color: #1890ff;
  }
}
.base_wrap {
  .title {
    font-size: 14px;
    padding: 0;
    border: none;
    background: transparent;
    font-weight: bold;
    margin-bottom: 8px;
    color: var(--el-text-color-primary);
    word-break: break-all;
  }

  .header_box {
    padding: 6px 0;
    margin-bottom: 8px;
    font-size: 13px;
    font-weight: bold;
    border-bottom: 1px solid var(--el-border-color-lighter);
    color: var(--el-text-color-primary);
  }

  .body_wrap {
    font-size: 12px;
    color: var(--el-text-color-regular);

    p {
      display: flex;
      align-items: center;
      margin: 0;
      padding: 0 0 5px;
      line-height: 1.4;
    }

    .label {
      flex-shrink: 0;
      width: 74px;
    }

    .value {
      flex: 1;
      min-width: 0;
      word-break: break-all;
    }
  }
}
:deep(.el-drawer__body .el-tree .el-tree-node__expand-icon) {
  display: none;
}
.icon_folder {
  color: var(--el-color-primary);
  margin-right: 3px;
}

html.dark {
  .base_wrap .title {
    color: rgb(255 255 255 / 88%);
    background: transparent;
    border: none;
  }

  .base_wrap .header_box,
  .material_info .header_box,
  .tag_wrap .header_box,
  .folder_wrap .header_box,
  .base_info .header_box {
    color: rgb(255 255 255 / 85%);
    border-bottom-color: var(--el-border-color);
  }

  .base_wrap .body_wrap,
  .base_info .list {
    color: rgb(255 255 255 / 65%);
  }

  .file_info .img_box {
    border-color: var(--el-border-color);
  }
}

.video-loading-placeholder {
  display: flex;
  flex-direction: column;
  align-items: center;
  justify-content: center;
  gap: 8px;
  color: #1890ff;
  font-size: 12px;

  .el-icon {
    font-size: 28px;
  }
}
</style>

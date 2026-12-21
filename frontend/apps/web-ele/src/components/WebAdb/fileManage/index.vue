<script setup>
import {
  Delete,
  Download,
  FolderAdd,
  Upload,
} from '#/components/AppIcon/element-plus';
import axios from 'axios';
import { ElMessage } from 'element-plus';
import { computed, onMounted, reactive, ref } from 'vue';
import { useI18n } from 'vue-i18n';

import {
  postDeviceCloudPhoneFileUploadApi,
  postDeviceCloudPhoneScriptApi,
} from '#/api/core/cloud';
import { resolveViewerKind } from '#/components/Scrcpy/WebAdb/utils/viewer-kind';
import MediaPreview from '#/components/MediaPreview/MediaPreview.vue';

import AppIcon from '#/components/AppIcon/index.vue';
import folderPng from '#/assets/image/folder.png';
import { resolveCloudDeviceId } from '#/utils/cloud-script';

defineOptions({ name: 'FileManager' });

const IMAGE_EXTENSIONS = ['jpg', 'jpeg', 'png', 'gif', 'bmp', 'webp'];
const VIDEO_EXTENSIONS = ['mp4', 'avi', 'mov', 'mkv', 'wmv', 'flv'];
const MEDIA_EXTENSIONS = [...IMAGE_EXTENSIONS, ...VIDEO_EXTENSIONS];

const props = defineProps({
  device: {
    type: Object,
    required: true,
  },
});

const { t } = useI18n();

const deviceSerial = computed(
  () => props.device?.serial || props.device?.deviceIp || '',
);

/** 当前设备是否为云机（CLOUD_PHONE chipCode / CLOUD deviceType） */
const isCloudDevice = computed(
  () => resolveViewerKind(props.device) === 'vmaos',
);

/**
 * 云机接口需要的平台设备编号（mobile_device.id）。
 * `deviceId` 优先：`id` 并不是所有入口都是设备 id（账号/日程行里是账号 id）。
 */
const platformDeviceId = computed(() => resolveCloudDeviceId(props.device));

const isDeviceConnected = computed(() => {
  if (isCloudDevice.value) {
    return !!platformDeviceId.value;
  }
  return !!deviceSerial.value && !!httpPath.value;
});

const loading = ref(false);
const fileList = ref([]);
const currentPath = ref('');
const selectedRowKeys = ref([]);
const selectedItems = ref([]);
const createFolderModalVisible = ref(false);
const deleteConfirmVisible = ref(false);
const createFolderForm = reactive({ folderName: '' });
const mediaList = ref([]);
const httpPath = ref('');
const mediaPreview = ref(null);

const currentPathArray = computed(() =>
  currentPath.value ? currentPath.value.split('/').filter(Boolean) : [],
);

async function init() {
  if (!isDeviceConnected.value) {
    return false;
  }

  try {
    loading.value = true;
    await navigateToRoot();
  } catch (error) {
    console.error('初始化失败:', error);
  } finally {
    loading.value = false;
  }
}

async function navigateToRoot() {
  await navigateToPath('');
}

async function navigateToPath(path) {
  if (!isDeviceConnected.value) return;

  try {
    loading.value = true;
    currentPath.value = path;
    selectedRowKeys.value = [];
    selectedItems.value = [];

    const command = path ? `ls -lL ${path}` : 'ls -lL';
    const result = await getSpawnWaitText(command);

    if (result) {
      fileList.value = parseFileList(result);
    } else {
      fileList.value = [];
    }
  } catch (error) {
    fileList.value = [];
    console.error('获取文件列表失败:', error);
  } finally {
    loading.value = false;
  }
}

async function getSpawnWaitText(args) {
  // ── 云机：走 /social/device/cloud/phone/script ──
  if (isCloudDevice.value) {
    const res = await postDeviceCloudPhoneScriptApi(
      [platformDeviceId.value],
      args,
    );
    const item = res?.data?.[0];
    if (!item) {
      throw new Error(t('fileManager.messages.cloudScriptNoData'));
    }
    // 未成功（排队中/执行中/失败/超时）统一抛出，上层 catch 处理
    if (
      item.success === false ||
      item.status === -1 ||
      item.status === -2 ||
      item.status === -3
    ) {
      throw new Error(
        item.remark ||
          item.message ||
          t('fileManager.messages.cloudScriptFailed', { status: item.status }),
      );
    }
    // 排队中 / 待执行 / 执行中 —— 暂按后端同步返回设计，若后续有查询接口再补轮询
    if (item.status === 0 || item.status === 1 || item.status === 2) {
      throw new Error(
        t('fileManager.messages.cloudScriptPending', { status: item.status }),
      );
    }
    return item.output ?? '';
  }

  // ── 真机：走原有 adb/shell 代理 ──
  const res = await axios.post(`${httpPath.value}/adb/shell`, {
    serial: deviceSerial.value,
    args,
  });

  return res.data.result;
}

function parseFileList(output) {
  const normalizedOutput = output.replace(/\r\n/g, '\n').replace(/\r/g, '\n');
  const lines = normalizedOutput.split('\n').filter(Boolean);
  const files = [];

  if (lines.length > 0) {
    let startIndex = 0;
    if (lines[0].startsWith('total ')) {
      startIndex = 1;
    }

    for (let i = startIndex; i < lines.length; i++) {
      const line = lines[i].trim();
      if (!line) continue;

      const parts = line.split(/\s+/).filter(Boolean);

      if (
        parts.length >= 8 &&
        (parts[0].startsWith('d') ||
          parts[0].startsWith('-') ||
          parts[0].startsWith('l'))
      ) {
        if (parts.length < 8) continue;

        const permissions = parts[0];
        const owner = parts[2];
        const group = parts[3];
        const size = parts[4];
        let date;
        let time;
        let name;

        if (/^\d{4}-\d{2}-\d{2}$/.test(parts[5])) {
          date = parts[5];
          time = parts[6];
          const nameParts = parts.slice(7);
          name = nameParts.join(' ');
        } else if (parts.length >= 9) {
          const month = parts[5];
          const day = parts[6];
          time = parts[7];
          const nameParts = parts.slice(8);
          date = `${month} ${day}`;
          name = nameParts.join(' ');
        } else {
          continue;
        }

        if (name === '.' || name === '..') continue;

        const linkIndex = name.indexOf(' -> ');
        const displayName =
          linkIndex > -1 ? name.substring(0, linkIndex) : name;

        const isDirectory = displayName.split('.').length <= 1;
        const fileType = isDirectory
          ? t('fileManager.fileTypes.folder')
          : getFileType(displayName);

        files.push({
          name: displayName,
          isDirectory,
          type: fileType,
          size: parseInt(size, 10),
          owner,
          group,
          modifiedAt: `${date} ${time}`,
          path: currentPath.value
            ? `${currentPath.value}/${displayName}`
            : displayName,
          permissions,
        });
      } else {
        if (line === '.' || line === '..') continue;

        const isDirectory = true;
        const fileType = t('fileManager.fileTypes.folder');

        files.push({
          name: line,
          isDirectory,
          type: fileType,
          path: currentPath.value ? `${currentPath.value}/${line}` : line,
        });
      }
    }
  }

  return files;
}

function getFileType(fileName) {
  const extension = fileName.split('.').pop().toLowerCase();

  if (IMAGE_EXTENSIONS.includes(extension)) {
    return t('fileManager.fileTypes.image');
  } else if (VIDEO_EXTENSIONS.includes(extension)) {
    return t('fileManager.fileTypes.video');
  } else if (['pdf', 'doc', 'docx', 'txt', 'md', 'rtf'].includes(extension)) {
    return t('fileManager.fileTypes.document');
  } else if (['xls', 'xlsx', 'csv', 'ods'].includes(extension)) {
    return t('fileManager.fileTypes.spreadsheet');
  } else if (['zip', 'rar', 'tar', 'gz', '7z'].includes(extension)) {
    return t('fileManager.fileTypes.archive');
  } else {
    return t('fileManager.fileTypes.file');
  }
}

function getFileIconName(file) {
  const extension = file.name.split('.').pop()?.toLowerCase() ?? '';

  if (IMAGE_EXTENSIONS.includes(extension)) {
    return 'icon-file-image';
  }
  if (VIDEO_EXTENSIONS.includes(extension)) {
    return 'icon-file-video';
  }
  return 'icon-file-generic';
}

function handleRowClick(record, event) {
  const target = event?.target;
  if (
    target &&
    (target.closest('.file-list-item-checkbox') || target.tagName === 'INPUT')
  ) {
    return;
  }

  selectedRowKeys.value = [record.path];
  selectedItems.value = [record];
}

function handleSelectAll(val) {
  if (val) {
    selectedRowKeys.value = fileList.value.map((item) => item.path);
    selectedItems.value = [...fileList.value];
  } else {
    selectedRowKeys.value = [];
    selectedItems.value = [];
  }
}

function handleItemCheck(val, record) {
  const checked = Boolean(val);
  if (checked) {
    selectedRowKeys.value = [...selectedRowKeys.value, record.path];
    selectedItems.value = [...selectedItems.value, record];
  } else {
    selectedRowKeys.value = selectedRowKeys.value.filter(
      (key) => key !== record.path,
    );
    selectedItems.value = selectedItems.value.filter(
      (item) => item.path !== record.path,
    );
  }
}

function handleDoubleClick(record) {
  // ── 文件夹 / 压缩包 → 进入 ──
  const isCompressedFile = /\.(zip|rar|tar|gz|7z)$/i.test(record.name);
  if (record.isDirectory || isCompressedFile) {
    navigateToPath(record.path);
    return;
  }

  // ── 图片 / 视频 → 预览 ──
  const ext = record.name.split('.').pop()?.toLowerCase();
  if (MEDIA_EXTENSIONS.includes(ext)) {
    triggerMediaPreview(record, ext);
  }
  // 非媒体格式 → 静默跳过（原组件本来就没实现文档预览）
}

async function customRequest(options) {
  const file = options.file;
  const remotePath = currentPath.value
    ? `/${currentPath.value}/${file.name}`
    : `/${file.name}`;

  // ── 云机：走 /social/device/cloud/phone/file/upload ──
  if (isCloudDevice.value) {
    if (!platformDeviceId.value) {
      ElMessage.warning(t('fileManager.messages.cloudDeviceIdMissing'));
      return;
    }
    try {
      loading.value = true;
      const res = await postDeviceCloudPhoneFileUploadApi(
        [platformDeviceId.value],
        file,
        remotePath,
      );
      const item = res?.data?.[0];
      // 无返回数据或排队/待执行/执行中都不能算成功，与 getSpawnWaitText 保持一致
      const failed =
        !item ||
        item.success === false ||
        item.status === -1 ||
        item.status === -2 ||
        item.status === -3 ||
        item.status === 0 ||
        item.status === 1 ||
        item.status === 2;
      if (failed) {
        ElMessage.closeAll();
        ElMessage.error(
          t('fileManager.messages.uploadFailed', {
            error: item
              ? item.remark || item.message || `status=${item.status}`
              : t('fileManager.messages.cloudScriptNoData'),
          }),
        );
        return;
      }
      await navigateToPath(currentPath.value);
      ElMessage.closeAll();
      ElMessage.success(
        t('fileManager.messages.uploadSuccess', { fileName: file.name }),
      );
    } catch (error) {
      console.error('云机上传文件失败:', error);
      ElMessage.closeAll();
      ElMessage.error(
        t('fileManager.messages.uploadFailed', { error: error.message }),
      );
    } finally {
      loading.value = false;
    }
    return;
  }

  try {
    loading.value = true;
    const formData = new FormData();
    formData.append('file', file);
    formData.append('serial', deviceSerial.value);
    formData.append('filePath', remotePath);

    const res = await axios.post(`${httpPath.value}/adb/pushServer`, formData, {
      headers: {
        'Content-Type': 'multipart/form-data',
      },
    });

    if (res.data.success !== true) {
      ElMessage.closeAll();
      ElMessage.error(
        t('fileManager.messages.uploadFailed', { error: res.data.error }),
      );
      return;
    }

    await navigateToPath(currentPath.value);
    ElMessage.closeAll();
    ElMessage.success(
      t('fileManager.messages.uploadSuccess', { fileName: file.name }),
    );
  } catch (error) {
    console.error('上传文件失败:', error);
    ElMessage.closeAll();
    ElMessage.error(
      t('fileManager.messages.uploadFailed', { error: error.message }),
    );
  } finally {
    loading.value = false;
  }
}

/**
 * 云机无 adb/download 的文件拉取接口，仅做兜底判断：
 * 真机 → 走 adb/download 拉 blob 给 MediaPreview；
 * 云机 → 弹不支持提示。
 */
async function triggerMediaPreview(record, ext) {
  if (isCloudDevice.value) {
    ElMessage.warning(t('fileManager.messages.cloudPreviewNotSupported'));
    return;
  }

  try {
    const paths = [`/${currentPath.value}/${record.name}`];

    const res = await axios.post(
      `${httpPath.value}/adb/download`,
      {
        serial: deviceSerial.value,
        paths,
      },
      {
        responseType: 'blob',
      },
    );

    const url = URL.createObjectURL(res.data);

    mediaList.value = [
      {
        fileUrl: url,
        fileName: record.name,
        fileType: ext,
      },
    ];

    mediaPreview.value?.open();
  } catch (error) {
    ElMessage.closeAll();
    ElMessage.error(
      t('fileManager.messages.readImageFailed', { error: error.message }),
    );
  }
}

async function cancelMedia() {
  if (mediaList.value && mediaList.value.length > 0) {
    mediaList.value.forEach((item) => {
      if (item.fileUrl) {
        URL.revokeObjectURL(item.fileUrl);
      }
    });
    mediaList.value = [];
  }
}

function handleCreateFolder() {
  createFolderForm.folderName = '';
  createFolderModalVisible.value = true;
}

function formatFileSize(bytes) {
  if (bytes === undefined || bytes === null || isNaN(bytes)) {
    return '0 KB';
  }

  const units = ['KB', 'MB', 'GB'];
  let size = bytes / 1024;
  let unitIndex = 0;

  while (size >= 1024 && unitIndex < units.length - 1) {
    size /= 1024;
    unitIndex++;
  }

  return `${size.toFixed(2)} ${units[unitIndex]}`;
}

async function handleDownload() {
  if (isCloudDevice.value) {
    ElMessage.warning(t('fileManager.messages.cloudDownloadNotSupported'));
    return;
  }

  try {
    const hasDirectory = selectedItems.value.some((item) => item.isDirectory);
    if (hasDirectory) {
      ElMessage.closeAll();
      ElMessage.warning(t('fileManager.messages.directoryDownloadError'));
      return;
    }

    const paths = selectedItems.value.map(
      (el) => `/${currentPath.value}/${el.name}`,
    );

    const res = await axios.post(
      `${httpPath.value}/adb/download`,
      {
        serial: deviceSerial.value,
        paths,
      },
      {
        responseType: 'blob',
        headers: {
          'Content-Type': 'application/json',
        },
      },
    );

    const contentDisposition = res.headers['content-disposition'];
    let fileName = 'download';

    if (contentDisposition) {
      const match = contentDisposition.match(/filename="(.+)"/);
      if (match?.[1]) {
        fileName = decodeURIComponent(match[1]);
      }
    }

    fileName = fileName.replace(/[<>:"\/|?*]/g, '_');

    if (!fileName || fileName === '') {
      fileName = 'download';
    }

    const url = URL.createObjectURL(res.data);
    const link = document.createElement('a');
    link.href = url;
    link.download = fileName;
    document.body.appendChild(link);
    link.click();
    document.body.removeChild(link);
    URL.revokeObjectURL(url);

    selectedItems.value = [];
    selectedRowKeys.value = [];
  } catch (error) {
    console.error('下载失败:', error);
    if (error.response) {
      if (error.response.status !== 200) {
        ElMessage.closeAll();
        ElMessage.error(
          error.response.data?.message || t('common.downloadFailed'),
        );
        return false;
      }
      ElMessage.closeAll();
      ElMessage.error(
        t('fileManager.messages.downloadFailed', { error: '请重试' }),
      );
    } else {
      ElMessage.closeAll();
      ElMessage.error(
        t('fileManager.messages.downloadFailed', {
          error: '网络错误，请检查连接',
        }),
      );
    }
  }
}

function handleDelete() {
  if (selectedItems.value.length > 0) {
    deleteConfirmVisible.value = true;
  }
}

async function confirmCreateFolder() {
  if (!createFolderForm.folderName?.trim()) return;

  try {
    loading.value = true;
    const folderPath = currentPath.value
      ? `/${currentPath.value}/${createFolderForm.folderName}`
      : createFolderForm.folderName;

    const command = `mkdir -p ${folderPath}`;
    await getSpawnWaitText(command);

    await navigateToPath(currentPath.value);
    createFolderModalVisible.value = false;
  } catch (error) {
    console.error('创建文件夹失败:', error);
  } finally {
    loading.value = false;
  }
}

async function confirmDelete() {
  try {
    loading.value = true;

    for (const item of selectedItems.value) {
      const command = item.isDirectory
        ? `rm -rf /${item.path}`
        : `rm /${item.path}`;
      await getSpawnWaitText(command);
    }

    await navigateToPath(currentPath.value);
    deleteConfirmVisible.value = false;
  } catch (error) {
    console.error('删除失败:', error);
  } finally {
    loading.value = false;
  }
}

onMounted(() => {
  // 云机不走 adb 代理 httpPath，直接 init（getSpawnWaitText 内部会按 isCloudDevice 分发）
  if (!isCloudDevice.value) {
    const hostname =
      import.meta.env.MODE === 'development'
        ? 'test.callfansai.cn'
        : window.location.host;
    const connIp =
      props.device.chipCode == 'AIBOX_L02'
        ? `https://${hostname}/${props.device.connIp}/3333`
        : `https://${hostname}/${hostname}/3333`;
    httpPath.value = connIp;
  }
  init();
});
</script>

<template>
  <div class="file-manager">
    <div v-if="!isDeviceConnected" class="connection-error">
      <el-alert
        type="error"
        show-icon
        :closable="false"
        :title="$t('fileManager.connectionError.title')"
        :description="$t('fileManager.connectionError.description')"
      />
    </div>

    <div v-else class="file-manager-content">
      <div class="toolbar">
        <div class="toolbar-left">
          <template v-if="!selectedItems.length">
            <el-upload :show-file-list="false" :http-request="customRequest">
              <el-button type="primary" :icon="Upload" :disabled="loading">
                {{ $t('fileManager.toolbar.upload') }}
              </el-button>
            </el-upload>
            <el-button
              type="primary"
              :icon="FolderAdd"
              :disabled="loading"
              @click="handleCreateFolder"
            >
              {{ $t('fileManager.toolbar.createFolder') }}
            </el-button>
          </template>
          <template v-else>
            <el-button
              type="primary"
              :icon="Download"
              :disabled="loading"
              @click="handleDownload"
            >
              {{ $t('fileManager.toolbar.download') }}
            </el-button>
            <el-button
              class="toolbar-btn-ghost-danger"
              type="danger"
              plain
              :icon="Delete"
              :disabled="loading"
              @click="handleDelete"
            >
              {{ $t('fileManager.toolbar.delete') }}
            </el-button>
          </template>
        </div>
      </div>

      <div class="breadcrumb">
        <el-breadcrumb separator="/">
          <el-breadcrumb-item>
            <el-button
              link
              type="primary"
              :disabled="currentPathArray.length === 0"
              @click="navigateToRoot"
            >
              {{ $t('fileManager.breadcrumb.device') }}
            </el-button>
          </el-breadcrumb-item>
          <el-breadcrumb-item
            v-for="(item, index) in currentPathArray"
            :key="index"
          >
            <el-button
              link
              type="primary"
              :disabled="index === currentPathArray.length - 1"
              @click="
                index < currentPathArray.length - 1
                  ? navigateToPath(
                      '/' + currentPathArray.slice(0, index + 1).join('/'),
                    )
                  : undefined
              "
            >
              {{ item }}
            </el-button>
          </el-breadcrumb-item>
        </el-breadcrumb>
      </div>

      <div class="file-list-container">
        <div v-if="loading" class="loading-container">
          <el-skeleton animated :rows="10" />
        </div>

        <div v-else class="file-list">
          <div class="file-list-header">
            <div class="file-list-header-checkbox">
              <el-checkbox
                :model-value="
                  selectedRowKeys.length === fileList.length &&
                  fileList.length > 0
                "
                :indeterminate="
                  selectedRowKeys.length > 0 &&
                  selectedRowKeys.length < fileList.length
                "
                @change="handleSelectAll"
              />
            </div>
            <div class="file-list-header-name">
              {{ $t('fileManager.fileList.name') }}
            </div>
            <div class="file-list-header-owner">
              {{ $t('fileManager.fileList.owner') }}
            </div>
            <div class="file-list-header-size">
              {{ $t('fileManager.fileList.size') }}
            </div>
            <div class="file-list-header-modified">
              {{ $t('fileManager.fileList.modified') }}
            </div>
          </div>

          <div
            v-for="record in fileList"
            :key="record.path"
            class="file-list-item"
            :class="{ selected: selectedRowKeys.includes(record.path) }"
            @click="(event) => handleRowClick(record, event)"
            @dblclick="handleDoubleClick(record)"
          >
            <div class="file-list-item-checkbox" @click.stop>
              <el-checkbox
                :model-value="selectedRowKeys.includes(record.path)"
                @change="(val) => handleItemCheck(val, record)"
              />
            </div>
            <div class="file-list-item-name">
              <img
                v-if="record.isDirectory"
                class="file-row-icon"
                :src="folderPng"
                alt=""
                width="24"
                height="24"
              />
              <AppIcon
                v-else
                class="file-row-icon"
                :name="getFileIconName(record)"
                :size="24"
              />
              <span
                :class="`${record.isDirectory ? 'folder-name' : 'file-name-text'}`"
                >{{ record.name }}</span
              >
            </div>
            <div class="file-list-item-owner">{{ record.owner }}</div>
            <div class="file-list-item-size">
              {{ formatFileSize(record.size) }}
            </div>
            <div class="file-list-item-modified">{{ record.modifiedAt }}</div>
          </div>
        </div>
      </div>
    </div>

    <el-dialog
      v-model="createFolderModalVisible"
      :title="$t('fileManager.createFolder.title')"
      width="480px"
      destroy-on-close
      @closed="createFolderModalVisible = false"
    >
      <el-form :model="createFolderForm" label-position="top">
        <el-form-item :label="$t('fileManager.createFolder.folderName')">
          <el-input
            v-model="createFolderForm.folderName"
            :placeholder="$t('fileManager.createFolder.placeholder')"
            :disabled="loading"
            @keyup.enter="confirmCreateFolder"
          />
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="createFolderModalVisible = false">{{
          $t('fileManager.buttons.cancel')
        }}</el-button>
        <el-button
          type="primary"
          :loading="loading"
          @click="confirmCreateFolder"
          >{{ $t('fileManager.buttons.confirm') }}</el-button
        >
      </template>
    </el-dialog>

    <el-dialog
      v-model="deleteConfirmVisible"
      :title="$t('fileManager.deleteConfirm.title')"
      width="480px"
      destroy-on-close
    >
      <p>
        {{
          $t('fileManager.deleteConfirm.message', {
            count: selectedItems.length,
          })
        }}
      </p>
      <p class="text-warning">{{ $t('fileManager.deleteConfirm.warning') }}</p>
      <template #footer>
        <el-button @click="deleteConfirmVisible = false">{{
          $t('fileManager.buttons.cancel')
        }}</el-button>
        <el-button type="danger" :loading="loading" @click="confirmDelete">{{
          $t('fileManager.buttons.confirm')
        }}</el-button>
      </template>
    </el-dialog>

    <MediaPreview
      ref="mediaPreview"
      :media-list="mediaList"
      @cancel="cancelMedia"
    />
  </div>
</template>

<style lang="scss" scoped>
@use '../css/fileManage.scss';
</style>

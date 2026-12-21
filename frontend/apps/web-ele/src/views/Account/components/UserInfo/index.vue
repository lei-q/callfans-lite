<script setup lang="ts">
import { computed, ref, watch } from 'vue';
import { useI18n } from 'vue-i18n';
import { useRoute, useRouter } from 'vue-router';
import type {
  FormInstance,
  FormRules,
  UploadRequestOptions,
} from 'element-plus';
import { ElMessage, ElMessageBox } from 'element-plus';
import { User, View } from '#/components/AppIcon/element-plus';

import { $t } from '@vben/locales';

import {
  getAccountActiveApi,
  getAccountUserInfoApi,
  getAccountUserProfileApi,
  syncAccountUserInfoApi,
  updateAccountUserInfoApi,
} from '#/api';
import { socialClient } from '#/api/request';
import AppIcon from '#/components/AppIcon/index.vue';
import { formatNumber } from '#/utils/format-number';
import { formatProcessUrl } from '#/utils/asset-url';
import EChartsUserInfo from '../ECharts/UserInfo.vue';
// @ts-ignore js config
import { buildRulesByColumns, dataColumns } from './config.js';

const emit = defineEmits<{
  success: [];
}>();

const visible = ref(false);
const loading = ref(false);
const syncing = ref(false);
const saving = ref(false);
const route = useRoute();
const router = useRouter();
const { locale } = useI18n();

const columnMap = ref(dataColumns());
watch(locale, () => {
  columnMap.value = dataColumns();
});
const title = computed(() => `${route.meta?.title || ''}`.toUpperCase());
const currentColumns = computed(() => columnMap.value[title.value] || {});

const propInfo = ref<Record<string, any>>({});
const userInfo = ref<Record<string, any>>({});
const submitData = ref<Record<string, any>>({});
const activeInfo = ref<Array<Record<string, any>>>([]);
const formModel = ref<Record<string, any>>({});
const previewVisible = ref(false);
const previewUrl = ref('');

const formRef = ref<FormInstance>();

const avatarUploadType = '.jpg,.jpeg,.png,.bmp';

const formColnums = computed(() => currentColumns.value?.formColnums || []);
const formRules = computed<FormRules>(() =>
  buildRulesByColumns(formColnums.value),
);

const userModalAvatarSrc = computed(() =>
  formatProcessUrl(submitData.value.imageUrl),
);

function resolveAccountId() {
  return propInfo.value?.accountId ?? propInfo.value?.id;
}

function parseAppIdFromAccountPath(path: string) {
  const m = path.replace(/\/+$/, '').match(/\/account\/([^/]+)$/i);
  return m?.[1];
}

function resolveAppId() {
  return (
    propInfo.value?.appId ??
    (route.meta?.originId as number | string | undefined) ??
    parseAppIdFromAccountPath(route.path)
  );
}

function initFormModelFromRow() {
  const nextModel: Record<string, any> = {};
  formColnums.value.forEach((item: any) => {
    nextModel[item.prop] = submitData.value?.[item.prop] ?? '';
  });
  formModel.value = nextModel;
}

function getFormOptions(item: any) {
  return item.options?.length ? item.options : [];
}

function beforeAvatarUpload(file: File) {
  const fileTypeIndex = file.name.lastIndexOf('.');
  if (fileTypeIndex === -1) {
    ElMessage.warning(
      $t('account.userInfo.fileFormatError', { format: avatarUploadType }),
    );
    return false;
  }
  const ext = file.name.slice(fileTypeIndex + 1).toLowerCase();
  if (!avatarUploadType.includes(ext)) {
    ElMessage.warning(
      $t('account.userInfo.fileFormatError', { format: avatarUploadType }),
    );
    return false;
  }
  return true;
}

async function customAvatarUpload(options: UploadRequestOptions) {
  const formData = new FormData();
  formData.append('file', options.file);
  try {
    const res = await socialClient.request('/oss/upload', {
      data: formData,
      headers: {
        'Content-Type': 'multipart/form-data',
      },
      method: 'POST',
    });
    const fileUrl = (res as any)?.data?.fileUrl;
    if (fileUrl) {
      submitData.value.imageUrl = fileUrl;
    }
  } catch (error) {
    console.log(error);
  }
}

function handlePreview(url?: string) {
  if (!url) return;
  previewUrl.value = url;
  previewVisible.value = true;
}

function handlePreviewCancel() {
  previewVisible.value = false;
}

function getDatePickerDisabledDate(item: any) {
  if (!item?.disableFuture) return undefined;
  return (date: Date) => date.getTime() > Date.now();
}

function goErrDetail() {
  const taskId = submitData.value?.taskId;
  if (!taskId) return;
  const { href } = router.resolve({
    name: 'Tasklog',
    query: {
      taskId,
    },
  });
  window.open(href);
}

async function fetchSubmitData(id: number | string) {
  try {
    const res: any = await getAccountUserInfoApi(id);
    submitData.value = { ...((res as any)?.data || {}) };
    initFormModelFromRow();
  } catch {
    /* error toasted by interceptor */
  }
}

async function fetchUserInfo(id: number | string) {
  try {
    const columns = currentColumns.value?.columns || [];
    const res: any = await getAccountUserProfileApi(id);
    const data = { ...((res as any)?.data || {}) };

    columns.forEach((el: any) => {
      if (data[el.prop]) {
        const val = JSON.parse(JSON.stringify(data[el.prop]));
        data[el.prop] = formatNumber(val);
        data[`${el.prop}Format`] = formatNumber(val, true);
      }
    });

    userInfo.value = data;
  } catch {
    /* error toasted by interceptor */
  }
}

async function fetchActiveInfo(accountId: number | string) {
  try {
    const columns = currentColumns.value?.eChartsColnums || [];
    const regex = /(\d{4})-(\d{2})-(\d{2})/;
    const res: any = await getAccountActiveApi({ accountId });
    activeInfo.value = ((res as any)?.data || []).map(
      (el: Record<string, any>) => {
        const item = { ...el };

        columns.forEach((ele: any) => {
          if (item[ele.prop]) {
            const val = JSON.parse(JSON.stringify(item[ele.prop]));
            item[`${ele.prop}Format`] = formatNumber(val);
          }
        });

        const match = `${item.accountDate || ''}`.match(regex);
        if (match?.length) {
          item.accountDate = `${match[2]}/${match[3]}`;
          item.accountDateFormat = `${match[1]}.${match[2]}.${match[3]}`;
        }

        return item;
      },
    );
  } catch {
    /* error toasted by interceptor */
  }
}

async function open(row: Record<string, any>) {
  const { id } = row;
  propInfo.value = row;
  submitData.value = {};
  userInfo.value = {};
  activeInfo.value = [];
  formModel.value = {};
  visible.value = true;
  loading.value = true;

  try {
    await Promise.all([
      fetchSubmitData(id),
      fetchUserInfo(id),
      fetchActiveInfo(id),
    ]);
  } catch {
    // 具体错误提示在各接口返回处已处理
  } finally {
    loading.value = false;
  }
}

async function syncUserInfo() {
  if (!(propInfo.value?.deviceIdx && propInfo.value.deviceIdx !== '-')) {
    ElMessage.warning($t('account.userInfo.notBoundWarning'));
    return;
  }

  await ElMessageBox.confirm(
    $t('account.userInfo.syncConfirm'),
    $t('common.prompt'),
    {
      cancelButtonText: $t('common.no'),
      confirmButtonText: $t('common.yes'),
      type: 'warning',
    },
  );

  const { deviceId, appAccount } = propInfo.value;
  const accountId = resolveAccountId();
  syncing.value = true;
  try {
    const response: any = await syncAccountUserInfoApi({
      accountId,
      appAccount,
      appId: resolveAppId(),
      deviceId: deviceId && deviceId !== '-' ? deviceId : '',
      userInfoId: submitData.value.id,
    });
    ElMessage.success($t('account.userInfo.syncing'));
  } catch {
    /* error toasted by interceptor */
  } finally {
    syncing.value = false;
  }
}

async function saveUserInfo() {
  const form = formRef.value;
  if (!form) return;

  try {
    await form.validate();
  } catch {
    return;
  }

  const { deviceId, appAccount } = propInfo.value;
  const accountId = resolveAccountId();
  saving.value = true;
  try {
    const response: any = await updateAccountUserInfoApi({
      ...submitData.value,
      ...formModel.value,
      appId: resolveAppId(),
      deviceId: deviceId && deviceId !== '-' ? deviceId : '',
      appAccount,
      accountId,
    });
    ElMessage.success($t('common.operationSuccess'));
    visible.value = false;
    close();
    emit('success');
  } catch {
    /* error toasted by interceptor */
  } finally {
    saving.value = false;
  }
}

function close() {
  propInfo.value = {};
  submitData.value = {};
  userInfo.value = {};
  activeInfo.value = [];
  formModel.value = {};
  formRef.value?.resetFields();
}

defineExpose({ open });
</script>

<template>
  <div>
    <el-dialog
      v-model="visible"
      class="user-info-dialog"
      width="800px"
      :title="'\u00a0'"
      :close-on-click-modal="false"
      destroy-on-close
      @closed="close"
    >
      <div v-loading="loading" class="user-info-box">
        <div class="left-box">
          <div class="header-box">
            {{
              $t('account.userInfo.greeting', { account: propInfo.appAccount })
            }}
          </div>
          <div class="device-info">
            <span
              >{{ $t('account.userInfo.deviceIp')
              }}{{ propInfo.deviceIp }}</span
            >
            <span>{{ $t('account.userInfo.app') }}{{ route.meta.title }}</span>
          </div>

          <ul v-if="currentColumns && currentColumns.columns" class="data-list">
            <li v-for="item in currentColumns.columns" :key="item.prop">
              <div class="label">{{ item.label }}</div>
              <div class="value">
                <el-tooltip placement="right">
                  <template #content>{{ userInfo[item.prop] || 0 }}</template>
                  <span>{{ userInfo[`${item.prop}Format`] || 0 }}</span>
                </el-tooltip>
              </div>
            </li>
          </ul>

          <div class="echarts-box">
            <EChartsUserInfo
              v-if="activeInfo && activeInfo.length"
              :info-data="activeInfo"
              :columns="currentColumns?.eChartsColnums || []"
            />
          </div>
        </div>

        <div class="right-box">
          <div class="right-title">
            <span class="right-title-text">{{
              $t('account.userInfo.personalPage')
            }}</span>
            <AppIcon
              class="icon iconfont sync-icon"
              name="icon-sync"
              :class="{ 'is-loading': syncing }"
              :title="$t('account.userInfo.sync')"
              @click="syncUserInfo"
            />
          </div>
          <div
            v-if="submitData && submitData.taskStatus === 'FAIL'"
            class="error-info"
          >
            {{ $t('account.userInfo.modifyFailed')
            }}<span class="error">{{ $t('account.userInfo.failed') }}</span
            >，<span class="detail" @click="goErrDetail">{{
              $t('account.userInfo.viewErrorDetail')
            }}</span>
          </div>
          <div class="user-img">
            <el-upload
              class="avatar-uploader"
              accept=".jpg,.jpeg,.png,.bmp"
              :show-file-list="false"
              :before-upload="beforeAvatarUpload"
              :http-request="customAvatarUpload"
            >
              <div class="fill-box">
                <el-avatar
                  :size="60"
                  :src="userModalAvatarSrc"
                  class="user-info-modal-avatar"
                >
                  <el-icon :size="28"><User /></el-icon>
                </el-avatar>
                <div class="hover-box">
                  <el-icon
                    v-if="submitData.imageUrl"
                    class="preview-icon"
                    @click.stop="handlePreview(submitData.imageUrl)"
                  >
                    <View />
                  </el-icon>
                  <AppIcon name="icon-edit" class="iconfont icon" />
                </div>
              </div>
            </el-upload>
            <span class="user-account-text">{{ propInfo.appAccount }}</span>
          </div>
          <el-form
            ref="formRef"
            :model="formModel"
            :rules="formRules"
            label-width="92px"
            class="user-form"
          >
            <el-form-item
              v-for="item in formColnums"
              :key="item.prop"
              :label="item.label"
              :prop="item.prop"
            >
              <el-input
                v-if="item.type === 'input'"
                v-model="formModel[item.prop]"
                :placeholder="$t('common.pleaseInput')"
                :maxlength="item.maxLength"
                :disabled="!!item.disabled"
                clearable
              />
              <el-input
                v-else-if="item.type === 'textarea'"
                v-model="formModel[item.prop]"
                type="textarea"
                :rows="3"
                :maxlength="item.maxLength"
                :show-word-limit="!!item.maxLength"
                :placeholder="$t('common.pleaseInput')"
                :disabled="!!item.disabled"
                clearable
              />
              <el-date-picker
                v-else-if="item.type === 'date'"
                v-model="formModel[item.prop]"
                type="date"
                value-format="YYYY-MM-DD"
                :placeholder="$t('common.pleaseSelect')"
                style="width: 100%"
                :disabled-date="getDatePickerDisabledDate(item)"
                :disabled="!!item.disabled"
                clearable
              />
              <el-radio-group
                v-else-if="item.type === 'radio'"
                v-model="formModel[item.prop]"
                :disabled="!!item.disabled"
              >
                <el-radio
                  v-for="op in getFormOptions(item)"
                  :key="`${item.prop}-${op.value}`"
                  :value="op.value"
                >
                  {{ op.label }}
                </el-radio>
              </el-radio-group>
              <el-select
                v-else-if="item.type === 'select'"
                v-model="formModel[item.prop]"
                :placeholder="$t('common.pleaseSelect')"
                style="width: 100%"
                :disabled="!!item.disabled"
                clearable
              >
                <el-option
                  v-for="op in getFormOptions(item)"
                  :key="`${item.prop}-${op.value}`"
                  :label="op.label"
                  :value="op.value"
                />
              </el-select>
              <el-input
                v-else
                v-model="formModel[item.prop]"
                :placeholder="$t('common.pleaseInput')"
                :disabled="!!item.disabled"
                clearable
              />
            </el-form-item>
          </el-form>
          <div class="footer-box">
            <el-button type="primary" :loading="saving" @click="saveUserInfo">{{
              $t('common.save')
            }}</el-button>
          </div>
        </div>
      </div>
    </el-dialog>

    <el-dialog
      v-model="previewVisible"
      class="img-modal"
      width="auto"
      append-to-body
      @close="handlePreviewCancel"
    >
      <img
        alt="preview"
        style="width: 100%"
        :src="formatProcessUrl(previewUrl)"
      />
    </el-dialog>
  </div>
</template>

<style scoped>
.user-info-box {
  display: flex;
  justify-content: space-between;
}

.left-box {
  flex: 1 1 0;
  border-right: 1px solid #d9d9d9;
}

.header-box {
  padding: 17px 20px;
  border-bottom: 1px solid #d9d9d9;
}

.device-info {
  display: flex;
  padding: 10px 20px;
  border-bottom: 1px solid #d9d9d9;
}

.device-info span + span {
  margin-left: 30px;
}

.data-list {
  display: grid;
  grid-column-gap: 10px;
  grid-template-columns: repeat(4, minmax(0, 1fr));
  margin: 0;
  padding: 0;
  list-style: none;
  text-align: center;
}

.data-list li {
  padding-top: 8px;
}

.data-list .label {
  color: #4b5563;
  margin-bottom: 8px;
}

.data-list .value {
  font-size: 24px;
  font-weight: bold;
  min-height: 36px;
  line-height: 1;
}

.echarts-box {
  padding: 60px 20px 17px;
}

.right-box {
  width: 360px;
}

.right-title {
  display: flex;
  align-items: center;
  padding: 12px 20px 13px;
  border-bottom: 1px solid #d9d9d9;
}

.sync-icon {
  margin-left: 10px;
  cursor: pointer;
  display: inline-block;
  font-size: 20px;
  line-height: 1;
  color: #606266;
}

.sync-icon:hover {
  color: #1890ff;
}

.sync-icon.is-loading {
  animation: user-info-spin 1s linear infinite;
}

.user-img {
  display: flex;
  align-items: center;
  padding: 17px 20px;
}

.avatar-uploader :deep(.el-upload) {
  padding: 0;
  width: 60px;
  height: 60px;
  margin: 0 10px 0 0;
  border: none;
  border-radius: 50%;
  overflow: visible;
}

.fill-box {
  position: relative;
}

.fill-box .hover-box {
  display: none;
  width: 60px;
  height: 60px;
  background-color: rgba(0, 0, 0, 0.4);
  position: absolute;
  top: 50%;
  left: 50%;
  transform: translate(-50%, -50%);
  border-radius: 50%;
  justify-content: center;
  align-items: center;
}

.fill-box .hover-box .preview-icon {
  color: #fff;
  font-size: 24px;
  margin-right: 3px;
  cursor: pointer;
}

.fill-box .hover-box .icon-edit {
  color: #fff;
  font-size: 24px;
  margin-left: 3px;
}

.fill-box:hover .hover-box {
  display: flex;
}

.user-info-modal-avatar :deep(.el-avatar__inner) {
  width: 60px !important;
  height: 60px !important;
}

.user-account-text {
  min-width: 0;
  word-break: break-all;
}

.user-form {
  padding: 5px 20px 0 0;
}

.user-form :deep(.el-form-item__label) {
  min-width: 90px;
  justify-content: center;
  text-align: center;
}

.footer-box {
  display: flex;
  justify-content: center;
  padding: 10px 10px 30px;
}

.error-info {
  padding: 5px 10px;
}

.error-info .error {
  color: #ff4d4f;
}

.error-info .detail {
  color: #1890ff;
  cursor: pointer;
}

.error-info .detail:hover {
  text-decoration: underline;
}

@keyframes user-info-spin {
  to {
    transform: rotate(360deg);
  }
}
</style>

<style>
.user-info-dialog .el-dialog__header {
  justify-content: flex-end;
}

.user-info-dialog .el-dialog__body {
  padding: 0;
}

.user-info-dialog .el-dialog__title {
  display: none;
}
</style>

<script lang="ts" setup>
/**
 * TaskManager — 任务管理面板
 *
 * 提供项目选择、任务中心管理。任务的新增/编辑/删除在
 * task-center-modal 内部闭环处理（内置 task-form-modal）。
 *
 * ## 数据流
 * - 从 Pinia store (`useDispatchTaskStore`) 读取 selectedProject
 * - taskList 作为唯一数据源，通过 provide 注入到 task-center-modal
 * - task-center-modal 通过 inject 消费，所有操作（删除/表单提交）调用注入的 fetchTaskList 同步数据
 * - projectInfoList 基于 taskList + selectedProject 计算
 *
 * @module DispatchCenter/taskManager
 */
import { computed, onMounted, provide, ref } from 'vue';

import { useVbenModal } from '@vben/common-ui';
import { ElMessage } from 'element-plus';
import { storeToRefs } from 'pinia';

import { useDispatchTaskStore } from '#/store';
import { $t } from '@vben/locales';
import { formatDateTime } from '#/utils/date';

import CETaskCenterModal from '../components/task-center-modal/index.vue';
import CETaskFormModal from '../components/task-form-modal/index.vue';
import AppIcon from '#/components/AppIcon/index.vue';
import {
  formatProjectStatus,
  resolveTargetUrl,
} from '#/views/DispatchCenter/utils';

defineOptions({ name: 'TaskManager' });

// ========== Pinia Store（仅保留选中项目状态）==========
const dispatchStore = useDispatchTaskStore();
const { selectedProject, selectedProjectDetail, taskList } =
  storeToRefs(dispatchStore);

// ========== 本地加载状态 ==========
const loading = ref(false);

async function fetchTaskList(options: { preferId?: null | string } = {}) {
  loading.value = true;
  try {
    await dispatchStore.fetchTaskList(options);
  } finally {
    loading.value = false;
  }
}

onMounted(() => {
  fetchTaskList();
});

// 向子组件注入共享数据源，消除 task-center-modal 内的重复 API 调用
provide('taskList', taskList);
provide('fetchTaskList', fetchTaskList);

/** 是否直播间运营业务：直播间链接为该业务专属字段 */
const isLiveRoomOperation = computed(
  () => selectedProjectDetail.value?.business === 'LIVE_ROOM_OPERATION',
);

/** 选中项目的详情展示列表（基于 store 的 selectedProjectDetail） */
const projectInfoList = computed(() => {
  const detail = selectedProjectDetail.value;
  if (!detail)
    return [] as { label: string; value: string | number; prop: string }[];
  const items: { label: string; value: string | number; prop: string }[] = [
    {
      label: $t('dispatchCenter.taskManager.label.targetPlatform'),
      value: detail.appName || '--',
      prop: 'appName',
    },
    {
      label: $t('dispatchCenter.taskManager.label.targetUrl'),
      value: detail.targetUrl || '--',
      prop: 'targetUrl',
    },
    {
      label: $t('dispatchCenter.taskManager.label.projectStatus'),
      value: detail.projectStatusName || detail.projectStatus || '--',
      prop: 'projectStatusName',
    },
    {
      label: $t('dispatchCenter.taskManager.label.deviceCount'),
      value: (() => {
        const count = detail.deviceIds?.length;
        if (count != null && count !== 0) {
          return $t('dispatchCenter.taskManager.label.deviceCountValue', { count });
        }
        return '--';
      })(),
      prop: 'deviceIdTotal',
    },
    {
      label: $t('dispatchCenter.taskManager.label.createTime'),
      value: formatDateTime(detail.crateTime) || '--',
      prop: 'crateTime',
    },
  ];

  // 直播间链接仅直播间运营业务展示，其他业务（如口碑维护）隐藏
  return items.filter(
    (item) => item.prop !== 'targetUrl' || isLiveRoomOperation.value,
  );
});

// ========== 弹窗注册 ==========
const [TaskCenterModal, taskCenterModalApi] = useVbenModal({
  connectedComponent: CETaskCenterModal,
});

const [TaskFormModal, taskFormModalApi] = useVbenModal({
  connectedComponent: CETaskFormModal,
});

/** 打开任务中心弹窗 */
function toggleCenter() {
  taskCenterModalApi.open();
}

/** 直接打开「新建调度项目」表单，供空状态的新建按钮使用 */
function openCreateProject() {
  taskFormModalApi
    .setData({ title: $t('dispatchCenter.taskForm.title'), values: {} })
    .open();
}

async function handleCreateProjectSuccess(payload?: {
  id?: string;
  type?: string;
}) {
  // 新建成功后自动选中新项目；下拉框会随 selectedProject 刷新并显示新项目
  await fetchTaskList(
    payload?.type === 'add' && payload.id ? { preferId: payload.id } : {},
  );
}

defineExpose({
  openTaskCenter: toggleCenter,
  openCreateProject,
});

function openTargeUrl(url: unknown) {
  const target = resolveTargetUrl(url);
  if (!target) return;
  if (target.kind === 'unsafe') {
    // 只允许 http/https，拒绝 javascript:/data: 等协议
    ElMessage.warning($t('dispatchCenter.taskManager.unsafeUrl'));
    return;
  }
  open(target.url);
}

function open(targetUrl: string) {
  const win = window.open(targetUrl, '_blank');
  if (!win) {
    console.warn('弹窗被浏览器拦截，请检查弹窗设置');
  }
}
</script>

<template>
  <div class="task-manager h-full w-full pb-2.5 pr-2.5">
    <el-card class="form-card h-full w-full">
      <div class="flex flex-col gap-1.5">
        <p class="text-xl font-bold">
          {{
            $t('dispatchCenter.taskManager.projectList', {
              count: taskList.length,
            })
          }}
        </p>

        <div class="flex items-center gap-2">
          <el-select
            v-model="selectedProject"
            class="dispatch-project-select"
            :placeholder="
              $t('dispatchCenter.taskManager.placeholder.selectProject')
            "
            clearable
            filterable
          >
            <el-option
              v-for="item in taskList"
              :key="item.projectId"
              :label="item.projectName"
              :value="item.projectId"
            >
              <div class="flex items-center justify-between gap-2">
                <span>{{ item.projectName }}</span>
                <el-tag
                  :type="formatProjectStatus(item.projectStatus)"
                  size="small"
                  >{{ item.projectStatusName }}</el-tag
                >
              </div>
            </el-option>
          </el-select>

          <AppIcon
            name="icon-list-view"
            class="memo-icon h-[20px] w-[20px] cursor-pointer"
            :size="20"
            @click="toggleCenter"
          />
          <!-- <el-icon @click="toggleCenter" class="memo-icon cursor-pointer"
            ><Memo
          /></el-icon> -->
        </div>
        <ul class="list-none text-[13px]">
          <template v-if="projectInfoList.length > 0">
            <li
              v-for="item in projectInfoList"
              :key="item.label"
              class="flex items-center"
            >
              <span class="shrink-0 leading-6">{{ item.label }}：</span>
              <span class="overflow-hidden text-ellipsis whitespace-nowrap">
                <template
                  v-if="
                    item.prop == 'targetUrl' && item.value && item.value != '--'
                  "
                >
                  <el-tooltip
                    placement="top"
                    :content="item.value"
                    :hide-after="0"
                  >
                    <el-link
                      type="primary"
                      class="!block overflow-hidden
                        [&_.el-link\\_\\_inner]:!block
                        [&_.el-link\\_\\_inner]:overflow-hidden
                        [&_.el-link\\_\\_inner]:text-ellipsis
                        [&_.el-link\\_\\_inner]:whitespace-nowrap"
                      @click="openTargeUrl(item.value)"
                      >{{ item.value }}</el-link
                    >
                  </el-tooltip>
                </template>

                <template
                  v-else-if="
                    item.prop == 'projectStatusName' &&
                    item.value &&
                    item.value != '--'
                  "
                >
                  <el-tag
                    :type="
                      formatProjectStatus(selectedProjectDetail.projectStatus)
                    "
                    size="small"
                    >{{ item.value }}
                  </el-tag>
                </template>

                <template v-else-if="item.value?.length < 30">
                  {{ item.value }}
                </template>
                <template v-else>
                  <el-tooltip
                    placement="top"
                    :content="item.value"
                    :hide-after="0"
                  >
                    {{ item.value }}
                  </el-tooltip>
                </template>
              </span>
            </li>
          </template>
          <li v-else class="text-gray-400">
            {{ $t('dispatchCenter.taskManager.selectOneProject') }}
          </li>
        </ul>
      </div>
    </el-card>

    <TaskCenterModal />
    <TaskFormModal @success-after="handleCreateProjectSuccess" />
  </div>
</template>

<style lang="scss" scoped>
.task-manager {
  display: inline-flex;
  align-items: center;
}
.form-card {
  :deep(.el-card__body) {
    z-index: 1;
    height: 100%;
    padding: 10px 20px;
  }
}

.memo-icon {
  transition:
    transform 0.25s ease,
    color 0.25s ease;

  &:hover {
    transform: scale(1.2);
    color: var(--el-color-primary);
  }
}
</style>

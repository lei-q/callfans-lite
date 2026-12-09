<script lang="ts" setup>
/**
 * 设备录入 · 云机：使用「云机平台」设置里已生效的地址与 AK/SK 拉取板卡创建节点，并把云机录入设备。
 * 配置修改后需要重启后端才生效（CloudPlatformCard 负责保存与重启）。
 */
import type { CloudDevices, CloudServerRow } from '#/api/core/device-entry';

import { onMounted, ref } from 'vue';
import { useRouter } from 'vue-router';

import { Page } from '@vben/common-ui';
import { $t } from '@vben/locales';

import { ElMessage } from 'element-plus';

import { fetchCloudDevices, syncCloudDevices } from '#/api/core/device-entry';
import CloudPlatformCard from '#/views/Platform/pages/system/CloudPlatformCard.vue';

defineOptions({ name: 'DeviceEntryCloud' });

const router = useRouter();
const loading = ref(false);
const syncing = ref(false);
const data = ref<CloudDevices>();

async function load() {
  loading.value = true;
  try {
    data.value = await fetchCloudDevices();
  } catch {
    // 业务错误由请求拦截器提示
  } finally {
    loading.value = false;
  }
}

async function sync() {
  if (!data.value?.runningConfigured) {
    ElMessage.warning($t('deviceEntry.cloud.syncNeedsConfig'));
    return;
  }
  syncing.value = true;
  try {
    const r = await syncCloudDevices();
    if (data.value) data.value.servers = r.servers;
    ElMessage.success(
      $t('deviceEntry.cloud.syncDone', { nodes: r.nodes, devices: r.devices }),
    );
  } catch {
    // 业务错误由请求拦截器提示
  } finally {
    syncing.value = false;
  }
}

function openNodes(row: CloudServerRow) {
  void router.push({
    path: '/platform/deviceEntry/node',
    query: { armId: row.armId },
  });
}

onMounted(load);
</script>

<template>
  <Page
    :description="$t('deviceEntry.cloud.desc')"
    :title="$t('deviceEntry.cloud.title')"
  >
    <CloudPlatformCard />

    <el-card v-loading="loading" class="cloud-card" shadow="never">
      <template #header>
        <div class="cloud-head">
          <span class="cloud-title">{{
            $t('deviceEntry.cloud.serversTitle')
          }}</span>
          <div class="cloud-actions">
            <el-tag
              v-if="data"
              effect="plain"
              size="small"
              :type="data.runningConfigured ? 'success' : 'info'"
            >
              {{
                data.runningConfigured
                  ? $t('deviceEntry.cloud.running')
                  : $t('deviceEntry.cloud.notRunning')
              }}
            </el-tag>
            <el-button size="small" @click="load">
              {{ $t('deviceEntry.real.refresh') }}
            </el-button>
            <el-button
              size="small"
              type="primary"
              :loading="syncing"
              @click="sync"
            >
              {{
                syncing
                  ? $t('deviceEntry.cloud.syncing')
                  : $t('deviceEntry.cloud.sync')
              }}
            </el-button>
          </div>
        </div>
      </template>

      <el-alert
        v-if="data?.pendingRestart"
        class="cloud-alert"
        :closable="false"
        show-icon
        :title="$t('deviceEntry.cloud.restartHint')"
        type="warning"
      />
      <p class="cloud-tip">{{ $t('deviceEntry.cloud.configInSettings') }}</p>

      <el-table
        v-if="data?.servers.length"
        :data="data.servers"
        row-key="armId"
        style="width: 100%"
      >
        <el-table-column
          prop="armName"
          :label="$t('deviceEntry.cloud.name')"
          min-width="150"
        />
        <el-table-column
          prop="address"
          :label="$t('deviceEntry.cloud.address')"
          min-width="170"
        />
        <el-table-column :label="$t('deviceEntry.cloud.state')" width="100">
          <template #default="{ row }">
            <el-tag
              size="small"
              effect="plain"
              :type="row.armState === 'ONLINE' ? 'success' : 'info'"
            >
              {{
                row.armState === 'ONLINE'
                  ? $t('deviceEntry.real.online')
                  : $t('deviceEntry.real.offline')
              }}
            </el-tag>
          </template>
        </el-table-column>
        <el-table-column
          prop="nodeCount"
          :label="$t('deviceEntry.cloud.nodes')"
          width="100"
        />
        <el-table-column
          prop="deviceCount"
          :label="$t('deviceEntry.cloud.devices')"
          width="100"
        />
        <el-table-column
          :label="$t('deviceEntry.real.action')"
          width="100"
          fixed="right"
        >
          <template #default="{ row }">
            <el-button link type="primary" @click="openNodes(row)">
              {{ $t('deviceEntry.cloud.nodePage') }}
            </el-button>
          </template>
        </el-table-column>
      </el-table>
      <el-empty v-else :description="$t('deviceEntry.cloud.empty')" />
    </el-card>
  </Page>
</template>

<style scoped>
.cloud-card {
  margin-top: 12px;
}
.cloud-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 10px;
}
.cloud-title {
  font-weight: 600;
}
.cloud-actions {
  display: flex;
  align-items: center;
  gap: 8px;
}
.cloud-alert {
  margin-bottom: 10px;
}
.cloud-tip {
  margin: 0 0 10px;
  color: var(--el-text-color-secondary);
  font-size: 13px;
}
</style>

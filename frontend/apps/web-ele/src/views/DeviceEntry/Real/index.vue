<script lang="ts" setup>
/**
 * 设备录入 · 真机：USB / 局域网接入的手机。
 * 平台检测到新设备后不再自动入库，先在这里（或右下角弹窗）询问，用户确认后才录入。
 */
import type { RealDeviceRow, RealDevices } from '#/api/core/device-entry';

import { onMounted, onUnmounted, ref } from 'vue';

import { Page } from '@vben/common-ui';
import { $t } from '@vben/locales';

import { ElMessage, ElMessageBox } from 'element-plus';

import {
  acceptRealDevices,
  fetchRealDevices,
  ignoreRealDevices,
  removeRealDevices,
} from '#/api/core/device-entry';

defineOptions({ name: 'DeviceEntryReal' });

const loading = ref(false);
const busy = ref<string[]>([]);
const data = ref<RealDevices>({ adbAvailable: true, devices: [], pending: [] });

async function load(silent = false) {
  if (!silent) loading.value = true;
  try {
    data.value = await fetchRealDevices();
  } catch {
    // 业务错误由请求拦截器提示
  } finally {
    if (!silent) loading.value = false;
  }
}

let timer: ReturnType<typeof setInterval> | undefined;
onMounted(() => {
  void load();
  timer = setInterval(() => void load(true), 8000);
});
onUnmounted(() => {
  if (timer) clearInterval(timer);
});

async function accept(serials: string[]) {
  if (serials.length === 0) return;
  busy.value = [...busy.value, ...serials];
  try {
    const r = await acceptRealDevices(serials);
    ElMessage.success($t('deviceEntry.real.accepted', { count: r.recorded }));
    await load(true);
  } catch {
    // 业务错误由请求拦截器提示
  } finally {
    busy.value = busy.value.filter((s) => !serials.includes(s));
  }
}

async function ignore(serials: string[]) {
  try {
    await ignoreRealDevices(serials);
    await load(true);
  } catch {
    // 业务错误由请求拦截器提示
  }
}

async function remove(row: RealDeviceRow) {
  try {
    await ElMessageBox.confirm(
      $t('deviceEntry.real.removeConfirm'),
      $t('deviceEntry.real.remove'),
      { type: 'warning' },
    );
  } catch {
    return;
  }
  try {
    await removeRealDevices([row.id]);
    ElMessage.success($t('deviceEntry.real.removed'));
    await load(true);
  } catch {
    // 业务错误由请求拦截器提示
  }
}
</script>

<template>
  <Page
    :description="$t('deviceEntry.real.desc')"
    :title="$t('deviceEntry.real.title')"
  >
    <el-alert
      v-if="!data.adbAvailable"
      class="real-alert"
      :closable="false"
      show-icon
      :title="$t('deviceEntry.real.adbMissing')"
      type="warning"
    />

    <el-card v-if="data.pending.length > 0" class="real-card" shadow="never">
      <template #header>
        <div class="real-head">
          <span>{{
            $t('deviceEntry.real.pendingTitle', { count: data.pending.length })
          }}</span>
          <el-button
            size="small"
            type="primary"
            @click="accept(data.pending.map((p) => p.serial))"
          >
            {{ $t('deviceEntry.real.acceptAll') }}
          </el-button>
        </div>
      </template>
      <p class="real-tip">{{ $t('deviceEntry.real.pendingDesc') }}</p>
      <el-table :data="data.pending" row-key="serial" style="width: 100%">
        <el-table-column
          prop="name"
          :label="$t('deviceEntry.real.name')"
          min-width="140"
        >
          <template #default="{ row }">{{ row.name || row.serial }}</template>
        </el-table-column>
        <el-table-column
          prop="serial"
          :label="$t('deviceEntry.real.serial')"
          min-width="150"
        />
        <el-table-column
          prop="category"
          :label="$t('deviceEntry.real.category')"
          min-width="140"
        />
        <el-table-column :label="$t('deviceEntry.real.system')" width="110">
          <template #default="{ row }">{{ row.android || '-' }}</template>
        </el-table-column>
        <el-table-column :label="$t('deviceEntry.real.battery')" width="90">
          <template #default="{ row }">{{ row.battery || '-' }}</template>
        </el-table-column>
        <el-table-column :label="$t('deviceEntry.real.source')" width="110">
          <template #default="{ row }">
            <el-tag
              effect="plain"
              size="small"
              :type="row.lan ? 'info' : 'success'"
            >
              {{
                row.lan
                  ? $t('deviceEntry.real.lan')
                  : $t('deviceEntry.real.usb')
              }}
            </el-tag>
          </template>
        </el-table-column>
        <el-table-column
          :label="$t('deviceEntry.real.action')"
          width="150"
          fixed="right"
        >
          <template #default="{ row }">
            <el-button
              link
              type="primary"
              :loading="busy.includes(row.serial)"
              @click="accept([row.serial])"
            >
              {{ $t('deviceEntry.real.accept') }}
            </el-button>
            <el-button link @click="ignore([row.serial])">
              {{ $t('deviceEntry.real.ignore') }}
            </el-button>
          </template>
        </el-table-column>
      </el-table>
    </el-card>

    <el-card class="real-card" shadow="never">
      <template #header>
        <div class="real-head">
          <span>{{ $t('deviceEntry.real.recordedTitle') }}</span>
          <el-button size="small" @click="load()">
            {{ $t('deviceEntry.real.refresh') }}
          </el-button>
        </div>
      </template>
      <el-table
        v-loading="loading"
        :data="data.devices"
        row-key="id"
        style="width: 100%"
      >
        <el-table-column :label="$t('deviceEntry.real.name')" min-width="150">
          <template #default="{ row }">
            {{ row.deviceName || row.deviceCode }}
          </template>
        </el-table-column>
        <el-table-column
          prop="deviceCode"
          :label="$t('deviceEntry.real.serial')"
          min-width="150"
        />
        <el-table-column
          prop="deviceCategory"
          :label="$t('deviceEntry.real.category')"
          min-width="140"
        />
        <el-table-column :label="$t('deviceEntry.real.status')" width="90">
          <template #default="{ row }">
            <el-tag
              size="small"
              :type="row.deviceStatus === 'ONLINE' ? 'success' : 'info'"
              effect="plain"
            >
              {{
                row.deviceStatus === 'ONLINE'
                  ? $t('deviceEntry.real.online')
                  : $t('deviceEntry.real.offline')
              }}
            </el-tag>
          </template>
        </el-table-column>
        <el-table-column :label="$t('deviceEntry.real.source')" width="110">
          <template #default="{ row }">
            {{
              row.assetSource === 'LOCAL_LAN'
                ? $t('deviceEntry.real.lan')
                : $t('deviceEntry.real.usb')
            }}
          </template>
        </el-table-column>
        <el-table-column :label="$t('deviceEntry.real.system')" width="110">
          <template #default="{ row }">{{ row.systemVersion || '-' }}</template>
        </el-table-column>
        <el-table-column :label="$t('deviceEntry.real.battery')" width="90">
          <template #default="{ row }">{{ row.battery || '-' }}</template>
        </el-table-column>
        <el-table-column
          :label="$t('deviceEntry.real.action')"
          width="100"
          fixed="right"
        >
          <template #default="{ row }">
            <el-button link type="danger" @click="remove(row)">
              {{ $t('deviceEntry.real.remove') }}
            </el-button>
          </template>
        </el-table-column>
        <template #empty>
          <el-empty :description="$t('deviceEntry.real.empty')" />
        </template>
      </el-table>
    </el-card>
  </Page>
</template>

<style scoped>
.real-alert {
  margin-bottom: 12px;
}
.real-card {
  margin-bottom: 12px;
}
.real-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
}
.real-tip {
  margin: 0 0 10px;
  color: var(--el-text-color-secondary);
  font-size: 13px;
}
</style>

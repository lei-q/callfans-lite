<script lang="ts" setup>
/**
 * 设备录入 · 真机：USB / 局域网接入的手机。
 * 平台检测到新设备后不再自动入库，先在这里（或右下角弹窗）询问，用户确认后才录入。
 */
import type {
  RealDeviceRow,
  RealDevices,
  RealLanDevice,
} from '#/api/core/device-entry';

import { onMounted, onUnmounted, ref } from 'vue';

import { Page } from '@vben/common-ui';
import { $t } from '@vben/locales';

import { ElMessage, ElMessageBox } from 'element-plus';

import {
  acceptRealDevices,
  connectLanRealDevice,
  fetchRealDevices,
  ignoreRealDevices,
  pairLanRealDevice,
  removeRealDevices,
  scanLanRealDevices,
} from '#/api/core/device-entry';

defineOptions({ name: 'DeviceEntryReal' });

const loading = ref(false);
const busy = ref<string[]>([]);
const data = ref<RealDevices>({ adbAvailable: true, devices: [], pending: [] });

// ---- 局域网发现（无线调试 mDNS + 5555 端口探测）
const lanLoading = ref(false);
const lanScanned = ref(false);
const lanDevices = ref<RealLanDevice[]>([]);
const lanInterfaces = ref<string[]>([]);
const lanProbed = ref(0);
const lanBusy = ref<string[]>([]);
const manualAddress = ref('');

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

async function scanLan() {
  if (lanLoading.value) return;
  lanLoading.value = true;
  try {
    const r = await scanLanRealDevices();
    lanDevices.value = r.devices || [];
    lanInterfaces.value = r.interfaces || [];
    lanProbed.value = r.probed || 0;
    lanScanned.value = true;
  } catch {
    // 业务错误由请求拦截器提示
  } finally {
    lanLoading.value = false;
  }
}

function lanKindKey(row: RealLanDevice) {
  if (row.kind === 'pairing') return 'deviceEntry.real.lanKindPairing';
  if (row.kind === 'legacy') return 'deviceEntry.real.lanKindLegacy';
  return 'deviceEntry.real.lanKindWireless';
}

function lanStateKey(row: RealLanDevice) {
  if (row.recorded) return 'deviceEntry.real.lanStateRecorded';
  if (row.pending) return 'deviceEntry.real.lanStatePending';
  if (row.kind === 'pairing' || row.state === 'pairing')
    return 'deviceEntry.real.lanStatePairing';
  if (row.state === 'device') return 'deviceEntry.real.lanStateConnected';
  if (row.state === 'unauthorized') return 'deviceEntry.real.lanStateUnauthorized';
  if (row.state === 'offline') return 'deviceEntry.real.lanStateOffline';
  return 'deviceEntry.real.lanStateDiscovered';
}

function lanStateType(row: RealLanDevice): 'danger' | 'info' | 'success' | 'warning' {
  if (row.recorded) return 'success';
  if (row.pending) return 'warning';
  if (row.kind === 'pairing' || row.state === 'pairing') return 'warning';
  if (row.state === 'device') return 'success';
  if (row.state === 'unauthorized') return 'danger';
  if (row.state === 'offline') return 'info';
  return 'info';
}

async function connectLan(address: string) {
  const addr = (address || '').trim();
  if (!addr) {
    ElMessage.warning($t('deviceEntry.real.lanInvalidAddress'));
    return;
  }
  if (lanBusy.value.includes(addr)) return;
  lanBusy.value = [...lanBusy.value, addr];
  try {
    const r = await connectLanRealDevice(addr);
    const row = lanDevices.value.find((x) => x.address === addr);
    if (row) {
      row.state = r.state || row.state;
      if (r.state === 'device') row.pending = true;
    }
    if (r.state === 'unauthorized') {
      ElMessage.warning(
        r.message || $t('deviceEntry.real.lanConnectUnauthorized', { address: addr }),
      );
    } else if (r.state === 'device') {
      ElMessage.success($t('deviceEntry.real.lanConnectSuccess', { address: addr }));
      manualAddress.value = '';
    } else {
      ElMessage.info(r.message || $t('deviceEntry.real.lanConnectSuccess', { address: addr }));
    }
    await load(true);
  } catch {
    // 业务错误由请求拦截器提示
  } finally {
    lanBusy.value = lanBusy.value.filter((x) => x !== addr);
  }
}

async function pairLan(row: RealLanDevice) {
  let code = '';
  try {
    const r = await ElMessageBox.prompt(
      $t('deviceEntry.real.lanPairPrompt'),
      $t('deviceEntry.real.lanPairTitle'),
      {
        cancelButtonText: $t('deviceEntry.real.lanCancel'),
        confirmButtonText: $t('deviceEntry.real.lanPair'),
        inputErrorMessage: $t('deviceEntry.real.lanPairCodeInvalid'),
        inputPattern: /^\d{6}$/,
        inputPlaceholder: '123456',
      },
    );
    code = String(r.value || '').trim();
  } catch {
    return;
  }
  const addr = row.address;
  lanBusy.value = [...lanBusy.value, addr];
  try {
    const r = await pairLanRealDevice(addr, code);
    ElMessage.success(r.message || $t('deviceEntry.real.lanPairSuccess'));
    await scanLan();
  } catch {
    // 业务错误由请求拦截器提示
  } finally {
    lanBusy.value = lanBusy.value.filter((x) => x !== addr);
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

    <el-card class="real-card" shadow="never">
      <template #header>
        <div class="real-head">
          <span>{{ $t('deviceEntry.real.lanTitle') }}</span>
          <el-button
            :loading="lanLoading"
            size="small"
            type="success"
            plain
            @click="scanLan"
          >
            {{ $t('deviceEntry.real.lanScan') }}
          </el-button>
        </div>
      </template>
      <p class="real-tip">{{ $t('deviceEntry.real.lanDesc') }}</p>
      <div class="lan-manual">
        <el-input
          v-model="manualAddress"
          clearable
          :placeholder="$t('deviceEntry.real.lanManualPlaceholder')"
          @keyup.enter="connectLan(manualAddress)"
        />
        <el-button
          :loading="lanBusy.includes(manualAddress.trim())"
          type="primary"
          plain
          @click="connectLan(manualAddress)"
        >
          {{ $t('deviceEntry.real.lanConnect') }}
        </el-button>
      </div>
      <template v-if="lanScanned">
        <div class="lan-meta">
          <span>{{ $t('deviceEntry.real.lanFound', { count: lanDevices.length }) }}</span>
          <span v-if="lanProbed > 0">
            {{ $t('deviceEntry.real.lanProbed', { count: lanProbed }) }}
          </span>
          <span v-if="lanInterfaces.length > 0">{{ lanInterfaces.join('、') }}</span>
        </div>
        <el-table
          v-if="lanDevices.length > 0"
          :data="lanDevices"
          row-key="address"
          size="small"
          style="width: 100%"
        >
          <el-table-column
            :label="$t('deviceEntry.real.name')"
            min-width="150"
          >
            <template #default="{ row }">{{ row.name || row.address }}</template>
          </el-table-column>
          <el-table-column
            :label="$t('deviceEntry.real.lanAddress')"
            min-width="150"
            prop="address"
          />
          <el-table-column
            :label="$t('deviceEntry.real.lanKind')"
            width="120"
          >
            <template #default="{ row }">
              <el-tag effect="plain" size="small" type="info">
                {{ $t(lanKindKey(row)) }}
              </el-tag>
            </template>
          </el-table-column>
          <el-table-column :label="$t('deviceEntry.real.lanStatus')" width="110">
            <template #default="{ row }">
              <el-tag :type="lanStateType(row)" effect="plain" size="small">
                {{ $t(lanStateKey(row)) }}
              </el-tag>
            </template>
          </el-table-column>
          <el-table-column :label="$t('deviceEntry.real.action')" width="110" fixed="right">
            <template #default="{ row }">
              <template
                v-if="
                  row.kind === 'pairing' &&
                  !row.recorded &&
                  !row.pending
                "
              >
                <el-button
                  :loading="lanBusy.includes(row.address)"
                  link
                  type="primary"
                  @click="pairLan(row)"
                >
                  {{ $t('deviceEntry.real.lanPair') }}
                </el-button>
              </template>
              <template
                v-else-if="
                  !row.recorded &&
                  row.state !== 'device' &&
                  !row.pending
                "
              >
                <el-button
                  :loading="lanBusy.includes(row.address)"
                  link
                  type="primary"
                  @click="connectLan(row.address)"
                >
                  {{ $t('deviceEntry.real.lanConnect') }}
                </el-button>
              </template>
              <span v-else-if="row.recorded" class="lan-done">
                {{ $t('deviceEntry.real.lanStateRecorded') }}
              </span>
              <span v-else-if="row.pending" class="lan-done">
                {{ $t('deviceEntry.real.lanStatePending') }}
              </span>
            </template>
          </el-table-column>
        </el-table>
        <el-empty
          v-else
          :description="$t('deviceEntry.real.lanEmpty')"
          :image-size="60"
        />
      </template>
    </el-card>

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
.lan-manual {
  display: flex;
  gap: 8px;
  margin-bottom: 10px;
}
.lan-meta {
  display: flex;
  flex-wrap: wrap;
  gap: 4px 14px;
  margin-bottom: 8px;
  color: var(--el-text-color-secondary);
  font-size: 12px;
}
.lan-done {
  color: var(--el-text-color-placeholder);
  font-size: 12px;
}
</style>

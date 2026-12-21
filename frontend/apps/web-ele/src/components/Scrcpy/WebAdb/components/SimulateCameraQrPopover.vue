<script lang="ts" setup>
import { computed, onBeforeUnmount, ref, watch } from 'vue';

import { $t } from '@vben/locales';

import { Refresh } from '#/components/AppIcon/element-plus';
import { ElMessage } from 'element-plus';

import SimulateCameraQrWithLogo from '#/components/Scrcpy/WebAdb/components/SimulateCameraQrWithLogo.vue';
import { parseCameraTokenExpireTs } from '#/components/Scrcpy/WebAdb/utils';

const props = withDefaults(
  defineProps<{
    placement?: string;
    /** 兜底宽度；实际宽度由不折行文案的 max-content 决定 */
    popoverWidth?: number;
    /** camera_web 完整 URL，空则展示失败文案 */
    qrPageUrl: string;
  }>(),
  {
    placement: 'bottom-start',
    popoverWidth: 180,
  },
);

const emit = defineEmits<{ (e: 'refresh'): void }>();

/** 二维码最小边长 */
const QR_MIN_SIZE = 165;

/**
 * 二维码边长跟随文案区宽度，保持两区域左右对齐。
 * 只测量文案区（宽度由不折行文案决定），不测量二维码自身，
 * 避免「码变大 → 容器变大 → 码再变大」的循环抖动。
 */
const tipsRef = ref<HTMLElement>();
const qrSize = ref(QR_MIN_SIZE);
let resizeObserver: ResizeObserver | undefined;

function syncQrSize(width?: number) {
  if (!width) return;
  qrSize.value = Math.max(QR_MIN_SIZE, Math.floor(width));
}

watch(
  tipsRef,
  (el) => {
    resizeObserver?.disconnect();
    if (!el) return;
    syncQrSize(el.clientWidth);
    resizeObserver = new ResizeObserver((entries) => {
      syncQrSize(entries[0]?.contentRect.width);
    });
    resizeObserver.observe(el);
  },
  { immediate: true, flush: 'post' },
);

/** 地址失效时间戳（ms），0 表示无法解析 */
const expireTs = computed(() => parseCameraTokenExpireTs(props.qrPageUrl));

const remainMs = ref(0);
let timer: ReturnType<typeof setInterval> | undefined;

const isExpired = computed(() => expireTs.value > 0 && remainMs.value <= 0);

const remainText = computed(() => {
  if (!expireTs.value) return '--:--:--';
  const total = Math.max(0, Math.floor(remainMs.value / 1000));
  const h = Math.floor(total / 3600);
  const m = Math.floor((total % 3600) / 60);
  const s = total % 60;
  return [h, m, s].map((v) => String(v).padStart(2, '0')).join(':');
});

function syncRemain() {
  remainMs.value = expireTs.value ? expireTs.value - Date.now() : 0;
}

function stopTimer() {
  if (timer) {
    clearInterval(timer);
    timer = undefined;
  }
}

/** 展示时走秒，隐藏后停表，避免不可见时空转 */
function startTimer() {
  syncRemain();
  stopTimer();
  timer = setInterval(syncRemain, 1000);
}

function openInBrowser() {
  if (!props.qrPageUrl) {
    ElMessage.error($t('scrcpy.goUrlQrCodeError'));
    return;
  }
  window.open(props.qrPageUrl, '_blank');
}

/** 重新生成地址（含新的 cameraToken），二维码随 qrCodeData 变化自动重绘 */
function handleRefresh() {
  emit('refresh');
}

watch(expireTs, syncRemain, { immediate: true });

onBeforeUnmount(() => {
  stopTimer();
  resizeObserver?.disconnect();
  resizeObserver = undefined;
});
</script>

<template>
  <el-popover
    trigger="hover"
    :placement="placement"
    :width="popoverWidth"
    :show-after="80"
    :hide-after="400"
    popper-class="simulate-camera-qr-popper"
    @show="startTimer"
    @hide="stopTimer"
  >
    <template #reference>
      <span class="simulate-camera-qr-ref-hook">
        <slot name="reference"></slot>
      </span>
    </template>
    <div v-if="qrPageUrl" class="simulate-camera-qr-box">
      <SimulateCameraQrWithLogo
        :qr-code-data="qrPageUrl"
        :width="qrSize"
        :height="qrSize"
      />
      <div ref="tipsRef" class="simulate-camera-qr-box__tips">
        <div>{{ $t('scrcpy.qrCodeTip1') }}</div>
        <div class="simulate-camera-qr-box__tips-openline">
          <span class="simulate-camera-qr-box__tips-opentext">{{
            $t('scrcpy.qrCodeTip2')
          }}</span>
          <el-button
            type="primary"
            link
            class="simulate-camera-qr-box__link"
            @click="openInBrowser"
          >
            {{ $t('scrcpy.qrCodeTip3') }}
          </el-button>
        </div>
        <div v-if="expireTs" class="simulate-camera-qr-box__tips-expire">
          <span>{{
            isExpired
              ? $t('scrcpy.qrCodeExpired')
              : $t('scrcpy.qrCodeExpireTip')
          }}</span>
          <span
            class="simulate-camera-qr-box__tips-expire-time"
            :class="{ 'is-expired': isExpired }"
          >
            {{ remainText }}
          </span>
          <el-button
            type="primary"
            link
            class="simulate-camera-qr-box__link simulate-camera-qr-box__refresh"
            @click.stop="handleRefresh"
          >
            <el-icon class="simulate-camera-qr-box__refresh-icon">
              <Refresh />
            </el-icon>
            {{ $t('scrcpy.qrCodeRefresh') }}
          </el-button>
        </div>
      </div>
    </div>
    <p v-else class="simulate-camera-qr-box__err">
      {{ $t('scrcpy.getQrCodeError') }}
    </p>
  </el-popover>
</template>

<style lang="less" scoped>
.simulate-camera-qr-box {
  box-sizing: border-box;
  display: flex;
  flex-direction: column;
  align-items: center;
  gap: 6px;
  padding: 8px 8px 10px;
}

.simulate-camera-qr-box__tips {
  box-sizing: border-box;
  width: 100%;
  font-size: 11px;
  line-height: 1.3;
  color: #606266;
  // 每行文案单行展示，不折行；popper 宽度按内容自适应
  white-space: nowrap;
}

.simulate-camera-qr-box__tips > div:first-child {
  margin-bottom: 4px;
}

.simulate-camera-qr-ref-hook {
  display: block;
  width: 100%;
}

.simulate-camera-qr-box__tips-openline {
  display: flex;
  align-items: center;
  gap: 4px;
  white-space: nowrap;
}

.simulate-camera-qr-box__tips-opentext {
  white-space: nowrap;
}

.simulate-camera-qr-box__link {
  margin-left: 0;
  padding: 0;
  height: auto;
  font-size: 11px;
  line-height: 1.3;
}

.simulate-camera-qr-box__tips-expire {
  display: flex;
  width: 100%;
  align-items: center;
  gap: 4px;
  // color: #909399;
  white-space: nowrap;
}

.simulate-camera-qr-box__tips-expire-time {
  font-variant-numeric: tabular-nums;
  font-weight: 600;
  color: #303133;

  &.is-expired {
    color: #f56c6c;
  }
}

/* 复用 __link 的字号/内距，仅额外把它推到行尾 */
.simulate-camera-qr-box__refresh {
  // margin-left: auto;
}

.simulate-camera-qr-box__refresh-icon {
  margin-right: 2px;
  font-size: 12px;
}

.simulate-camera-qr-box__err {
  margin: 0;
  padding: 8px;
  font-size: 11px;
  color: #f56c6c;
  text-align: center;
}
</style>

<style lang="less">
.simulate-camera-qr-popper {
  box-sizing: border-box;
  width: max-content !important;
  max-width: min(92vw, 340px) !important;
  min-width: 0 !important;
  padding: 0 !important;
  z-index: 5000 !important;
  overflow: hidden;
}
</style>

<script lang="ts" setup>
import type { PowerOp } from './power';
import type { ApkLibItem } from './tools-api';

/**
 * 大窗侧栏里的「设备功能」：电源（开机/关机/重启）、旋转、清理后台、截图、分辨率、定位、打开网址、安装 APK、应用列表、文件上传。
 * 对应社媒前端 WebAdb 组件的「更多」菜单和底部操作；电源/定位走原来的 /device/update（AIBOX 节点接口），
 * 其余用 adb 命令，由 Lite 后端执行（/social/lite/device/{id}/action 等）。
 */
import { computed, ref } from 'vue';

import { $t } from '@vben/locales';

import { ElMessage, ElMessageBox } from 'element-plus';

import { updateDeviceApi } from '#/api';

import LivePanel from './LivePanel.vue';
import { powerAction } from './power';
import {
  deviceBase,
  downloadBlob,
  liteDelete,
  liteGet,
  litePost,
  toolsGet,
  toolsPost,
  toolsUpload,
} from './tools-api';

const props = defineProps<{
  deviceId: number | string;
  /** 本机 USB / 局域网真机：没有 AIBOX 节点，电源与定位不可用 */
  local?: boolean;
  /** 集群共享设备：只读 + 投屏控制，不允许本机管理操作（电源/定位等） */
  shared?: boolean;
  /** 单设备只读共享：只允许查看投屏/截图 */
  readonly?: boolean;
  title?: string;
}>();
const emit = defineEmits<{
  (e: 'upload'): void;
  (e: 'busy', v: boolean): void;
}>();

const busy = ref(false);
const id = computed(() => props.deviceId);
/** 直播抽屉（预览只读；开始/停止会先展示设备指令并要求确认，见 LivePanel） */
const liveOpen = ref(false);

async function guard(
  label: string,
  fn: () => Promise<{ code: number; msg: string }>,
  ok?: string,
  opts?: { allowView?: boolean },
) {
  if (!opts?.allowView) {
    if (props.readonly) {
      ElMessage.warning('该共享设备为只读，只能查看投屏');
      return;
    }
    if (props.shared) {
      ElMessage.warning('共享设备仅支持查看、执行任务和投屏控制');
      return;
    }
  }
  if (busy.value) return;
  busy.value = true;
  emit('busy', true);
  try {
    const r = await fn();
    if (r.code === 200) ElMessage.success(ok || r.msg || `${label}成功`);
    else ElMessage.error(r.msg || `${label}失败`);
    return r;
  } catch (error: any) {
    ElMessage.error(error?.message || `${label}失败`);
  } finally {
    busy.value = false;
    emit('busy', false);
  }
}

const act = (label: string, op: string, extra: Record<string, unknown> = {}) =>
  guard(label, () => toolsPost(id.value, '/action', { op, ...extra }));

// ---- 电源（逻辑在 power.ts，小窗卡片的电源菜单共用）
async function power(op: PowerOp) {
  if (props.readonly) {
    ElMessage.warning('该共享设备为只读，只能查看投屏');
    return;
  }
  if (props.shared) {
    ElMessage.warning('共享设备仅支持查看、执行任务和投屏控制');
    return;
  }
  if (busy.value) return;
  busy.value = true;
  emit('busy', true);
  try {
    await powerAction(id.value, op, !!props.local, props.title);
  } finally {
    busy.value = false;
    emit('busy', false);
  }
}

// ---- 截图到电脑
async function shotToComputer() {
  await guard('截图', async () => {
    const name = `${props.title || id.value}-${new Date().toISOString().replaceAll(/[:.]/g, '-')}.jpg`;
    await downloadBlob(
      `${deviceBase(id.value)}/screen?w=0&q=92`,
      name.replaceAll(/[\\/:*?"<>|\s]+/g, '_'),
    );
    return { code: 200, msg: '截图已保存到下载目录' };
  }, undefined, { allowView: true });
}

// ---- 分辨率
const sizeDlg = ref(false);
const sizeVal = ref('1080x1920');
const SIZES = ['720x1280', '1080x1920', '1080x2340', '1440x2560', '1080x1080'];
async function applySize() {
  const r = await act('修改分辨率', 'size', { size: sizeVal.value });
  if (r?.code === 200) sizeDlg.value = false;
}

// ---- 定位（AIBOX 节点接口）
const locDlg = ref(false);
const loc = ref({ alt: '0', lat: '', lon: '' });
async function applyLoc() {
  if (props.readonly) {
    ElMessage.warning('该共享设备为只读，只能查看投屏');
    return;
  }
  if (props.shared) {
    ElMessage.warning('共享设备仅支持查看、执行任务和投屏控制');
    return;
  }
  const alt = Number(loc.value.alt || 0);
  const lat = Number(loc.value.lat);
  const lon = Number(loc.value.lon);
  if (
    !(lat >= -90 && lat <= 90) ||
    !(lon >= -180 && lon <= 180) ||
    loc.value.lat === '' ||
    loc.value.lon === ''
  ) {
    ElMessage.warning('纬度范围 -90～90，经度范围 -180～180');
    return;
  }
  const r = await guard(
    '修改定位',
    async () => {
      const res: any = await updateDeviceApi({
        deviceIds: [String(id.value)],
        locationReqVo: {
          emu_location_alt: alt,
          emu_location_lat: lat,
          emu_location_lon: lon,
        },
        operation: 'LOCATION',
      } as any);
      return { code: Number(res?.code ?? 200), msg: String(res?.msg ?? '') };
    },
    '定位已修改',
  );
  if (r?.code === 200) locDlg.value = false;
}

// ---- 打开网址
async function goUrl() {
  const { value } = await ElMessageBox.prompt(
    '要在设备上打开的网址',
    '打开网址',
    {
      inputPattern: /^https?:\/\/\S{3,500}$/,
      inputErrorMessage: '请输入以 http:// 或 https:// 开头的网址',
      inputValue: 'https://ping0.cc/',
    },
  ).catch(() => ({ value: '' }));
  if (value) await act('打开网址', 'go_url', { url: value });
}

// ---- 安装应用：本机安装包历史 + 常用 App（参考社会版前端的「常用 / 上传」）
const installDlg = ref(false);
const installTab = ref<'history' | 'often'>('often');
const apkInput = ref<HTMLInputElement | null>(null);
const lib = ref<{ all: ApkLibItem[]; often: ApkLibItem[] }>({
  all: [],
  often: [],
});
const libLoading = ref(false);
const installingId = ref('');

const libShown = computed(() =>
  installTab.value === 'often' ? lib.value.often : lib.value.all,
);

async function loadLibrary() {
  libLoading.value = true;
  try {
    const r = await liteGet<{ all: ApkLibItem[]; often: ApkLibItem[] }>(
      '/apk-library',
    );
    if (r.code === 200 && r.data) lib.value = r.data;
    else ElMessage.error(r.msg || '安装包列表加载失败');
  } catch (error: any) {
    ElMessage.error(error?.message || '安装包列表加载失败');
  } finally {
    libLoading.value = false;
  }
}

async function openInstall() {
  installDlg.value = true;
  await loadLibrary();
}

function formatSize(bytes?: number) {
  if (typeof bytes !== 'number' || Number.isNaN(bytes) || bytes <= 0) return '';
  const units = ['Bytes', 'KB', 'MB', 'GB'];
  let i = 0;
  let b = bytes;
  for (; i < units.length && b >= 1024; i++) b /= 1024;
  return `${Math.round(b * 10) / 10}${units[i]}`;
}

function formatTime(ts?: number) {
  if (!ts) return '';
  const d = new Date(ts);
  const pad = (n: number) => String(n).padStart(2, '0');
  return `${d.getFullYear()}-${pad(d.getMonth() + 1)}-${pad(d.getDate())} ${pad(d.getHours())}:${pad(d.getMinutes())}`;
}

/** 版本 · 大小 · 安装次数，一句话 */
function metaLine(item: ApkLibItem) {
  const parts: string[] = [];
  if (item.versionName) parts.push(`v${item.versionName}`);
  const size = formatSize(item.size);
  if (size) parts.push(size);
  if (item.installCount) parts.push(`已装 ${item.installCount} 次`);
  return parts.join(' · ');
}

/** 去掉控制字符，APK 里的应用名偶尔带换行/不可见字符 */
function stripControl(s: string) {
  return [...s]
    .filter((c) => {
      const n = c.codePointAt(0) ?? 0;
      return n >= 32 && n !== 127;
    })
    .join('')
    .trim();
}

/** APK 里的名称/图标等：解析不出来就只用文件名，不影响安装 */
async function parseApk(f: File): Promise<Record<string, string>> {
  const fallback = {
    appName: f.name.replace(/\.apk$/i, ''),
    appIcon: '',
    packageName: '',
    versionName: '',
  };
  try {
    const mod: any = await import('app-info-parser/src/apk');
    const ApkParser = mod.default;
    const parser = new ApkParser(f);
    const res: any = await parser.parse();
    const label = res.application?.label?.[0] || fallback.appName;
    const icon = typeof res.icon === 'string' ? res.icon : '';
    return {
      appIcon: icon.length > 5000 ? await compressIcon(icon) : icon,
      appName: stripControl(String(label)),
      packageName: res.package || '',
      versionName: res.versionName || '',
    };
  } catch {
    return fallback;
  }
}

function compressIcon(src: string): Promise<string> {
  return new Promise((resolve) => {
    const img = new Image();
    img.addEventListener('load', () => {
      const canvas = document.createElement('canvas');
      canvas.width = Math.min(img.width, 96);
      canvas.height = Math.round((canvas.width / img.width) * img.height);
      const ctx = canvas.getContext('2d');
      if (!ctx) return resolve(src);
      ctx.drawImage(img, 0, 0, canvas.width, canvas.height);
      resolve(canvas.toDataURL('image/png'));
    });
    img.addEventListener('error', () => resolve(src), { once: true });
    img.src = src;
  });
}

async function onApk(ev: Event) {
  const input = ev.target as HTMLInputElement;
  const files = [...(input.files ?? [])];
  input.value = '';
  for (const f of files) {
    if (!f.name.toLowerCase().endsWith('.apk')) {
      ElMessage.error('只能安装 .apk 文件');
      continue;
    }
    const meta = await parseApk(f);
    await guard(
      '安装',
      async () => {
        const form = new FormData();
        form.append('file', f);
        for (const [k, v] of Object.entries(meta))
          if (v) form.append(k, String(v));
        return toolsUpload(id.value, '/apk', form);
      },
      `${meta.appName || f.name} 安装成功`,
    );
    await loadLibrary();
    installTab.value = 'history';
  }
}

async function installFromLib(item: ApkLibItem) {
  if (props.readonly) {
    ElMessage.warning('该共享设备为只读，只能查看投屏');
    return;
  }
  if (props.shared) {
    ElMessage.warning('共享设备仅支持查看、执行任务和投屏控制');
    return;
  }
  if (busy.value) return;
  busy.value = true;
  installingId.value = item.id;
  emit('busy', true);
  try {
    const r = await toolsPost(id.value, `/apk-library/${item.id}/install`, {});
    if (r.code === 200) ElMessage.success(r.msg || `已安装 ${item.appName}`);
    else ElMessage.error(r.msg || '安装失败');
    await loadLibrary();
  } catch (error: any) {
    ElMessage.error(error?.message || '安装失败');
  } finally {
    busy.value = false;
    installingId.value = '';
    emit('busy', false);
  }
}

async function toggleOften(item: ApkLibItem) {
  const r = await litePost(`/apk-library/${item.id}/often`, {
    often: !item.often,
  });
  if (r.code === 200) await loadLibrary();
  else ElMessage.error(r.msg || '操作失败');
}

async function removeFromLib(item: ApkLibItem) {
  const ok = await ElMessageBox.confirm(
    `从安装包历史中删除「${item.appName}」？设备上已安装的应用不受影响。`,
    '删除安装包',
    {
      confirmButtonText: '删除',
      cancelButtonText: '取消',
      type: 'warning',
    },
  ).catch(() => false);
  if (!ok) return;
  const r = await liteDelete(`/apk-library/${item.id}`);
  if (r.code === 200) await loadLibrary();
  else ElMessage.error(r.msg || '删除失败');
}

// ---- 应用
const appDlg = ref(false);
const apps = ref<{ package: string }[]>([]);
const appKey = ref('');
const appLoading = ref(false);
const showSystem = ref(false);
const shown = computed(() =>
  apps.value.filter((a) =>
    a.package.includes(appKey.value.trim().toLowerCase()),
  ),
);
async function loadApps() {
  appLoading.value = true;
  try {
    const r = await toolsGet<{ package: string }[]>(id.value, '/apps', {
      system: String(showSystem.value),
    });
    if (r.code === 200) apps.value = r.data ?? [];
    else ElMessage.error(r.msg);
  } finally {
    appLoading.value = false;
  }
}
async function openApps() {
  appDlg.value = true;
  await loadApps();
}
async function launch(pkg: string) {
  await act('启动应用', 'open_app', { package: pkg });
}
</script>

<template>
  <div class="dt">
    <div class="dt__group">
      <span class="dt__label">电源</span>
      <div class="dt__row">
        <button :disabled="busy" type="button" @click="power('POWER_ON')">
          开机
        </button>
        <button :disabled="busy" type="button" @click="power('RESTART')">
          重启
        </button>
        <button :disabled="busy" type="button" @click="power('SHUTDOWN')">
          关机
        </button>
      </div>
    </div>
    <div class="dt__group">
      <span class="dt__label">设备功能</span>
      <button :disabled="busy" type="button" @click="act('旋转', 'rotate')">
        旋转屏幕
      </button>
      <button
        :disabled="busy"
        type="button"
        title="关闭强制旋转，恢复系统自动旋转"
        @click="act('恢复自动旋转', 'rotate_reset')"
      >
        恢复自动旋转
      </button>
      <button
        :disabled="busy"
        type="button"
        title="结束后台进程并回到桌面"
        @click="act('清理后台', 'clear_tasks')"
      >
        清理后台
      </button>
      <button
        :disabled="busy"
        type="button"
        @click="act('打开设置', 'settings')"
      >
        系统设置
      </button>
      <button :disabled="busy" type="button" @click="goUrl">打开网址</button>
      <button
        :disabled="busy"
        type="button"
        title="截图保存到设备相册"
        @click="act('截图', 'screenshot_album')"
      >
        截图到相册
      </button>
      <button
        :disabled="busy"
        type="button"
        title="截图保存到这台电脑的下载目录"
        @click="shotToComputer"
      >
        截图到电脑
      </button>
      <button :disabled="busy" type="button" @click="sizeDlg = true">
        修改分辨率
      </button>
      <button
        :disabled="busy"
        type="button"
        @click="act('恢复分辨率', 'size_reset')"
      >
        恢复分辨率
      </button>
      <button
        v-if="!local"
        :disabled="busy"
        type="button"
        @click="locDlg = true"
      >
        修改定位
      </button>
    </div>
    <div class="dt__group">
      <span class="dt__label">应用与文件</span>
      <button :disabled="busy" type="button" @click="openApps">应用列表</button>
      <button :disabled="busy" type="button" @click="openInstall">
        安装应用
      </button>
      <button type="button" @click="emit('upload')">文件上传</button>
    </div>
    <div class="dt__group">
      <span class="dt__label">{{ $t('live.entry') }}</span>
      <!-- 直播入口做成强调卡片：右侧栏其它组都是普通按钮，这里需要一眼能注意到 -->
      <button
        class="dt__live"
        type="button"
        :title="$t('live.sideEntryDesc')"
        @click="liveOpen = true"
      >
        <span class="dt__live-mark">
          <svg aria-hidden="true" viewBox="0 0 24 24">
            <path
              d="M4.5 7.5a2 2 0 0 1 2-2h7a2 2 0 0 1 2 2v9a2 2 0 0 1-2 2h-7a2 2 0 0 1-2-2z"
            />
            <path d="m17.5 9.8 3-1.8v8l-3-1.8" />
          </svg>
        </span>
        <span class="dt__live-text">
          <b>{{ $t('live.entryButton') }}</b>
        </span>
      </button>
    </div>
    <LivePanel v-model="liveOpen" :device-id="id" :title="String(title)" />

    <el-dialog
      v-model="sizeDlg"
      append-to-body
      title="修改分辨率"
      width="360px"
    >
      <el-select
        v-model="sizeVal"
        allow-create
        default-first-option
        filterable
        placeholder="宽x高，例如 1080x1920"
        style="width: 100%"
      >
        <el-option v-for="s in SIZES" :key="s" :label="s" :value="s" />
      </el-select>
      <p class="dt__hint">
        改的是设备的显示分辨率（wm size），可用「恢复分辨率」还原。
      </p>
      <template #footer>
        <el-button @click="sizeDlg = false">取消</el-button>
        <el-button :loading="busy" type="primary" @click="applySize">
          应用
        </el-button>
      </template>
    </el-dialog>

    <el-dialog v-model="locDlg" append-to-body title="修改定位" width="360px">
      <el-form label-width="64px">
        <el-form-item label="纬度">
          <el-input v-model="loc.lat" placeholder="例如 31.2304" />
        </el-form-item>
        <el-form-item label="经度">
          <el-input v-model="loc.lon" placeholder="例如 121.4737" />
        </el-form-item>
        <el-form-item label="海拔">
          <el-input v-model="loc.alt" placeholder="米，默认 0" />
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="locDlg = false">取消</el-button>
        <el-button :loading="busy" type="primary" @click="applyLoc">
          应用
        </el-button>
      </template>
    </el-dialog>

    <el-dialog v-model="appDlg" append-to-body title="已安装应用" width="480px">
      <div class="dt__apps-bar">
        <el-input v-model="appKey" clearable placeholder="按包名搜索" />
        <el-checkbox v-model="showSystem" @change="loadApps">
          含系统应用
        </el-checkbox>
      </div>
      <el-scrollbar v-loading="appLoading" height="360px">
        <p v-if="!appLoading && shown.length === 0" class="dt__hint">
          没有匹配的应用
        </p>
        <button
          v-for="a in shown"
          :key="a.package"
          class="dt__app"
          type="button"
          @click="launch(a.package)"
        >
          {{ a.package }}<span>启动</span>
        </button>
      </el-scrollbar>
    </el-dialog>

    <el-dialog
      v-model="installDlg"
      append-to-body
      title="安装应用"
      width="520px"
    >
      <div class="dt__apk-add">
        <button
          :disabled="busy"
          class="dt__apk-pick"
          type="button"
          @click="apkInput?.click()"
        >
          选择安装包
        </button>
        <span class="dt__hint">可多选；上传后自动装到当前设备并存进历史</span>
        <input
          ref="apkInput"
          accept=".apk"
          hidden
          multiple
          type="file"
          @change="onApk"
        />
      </div>
      <el-tabs v-model="installTab">
        <el-tab-pane :label="`常用 App（${lib.often.length}）`" name="often" />
        <el-tab-pane :label="`历史（${lib.all.length}）`" name="history" />
      </el-tabs>
      <el-scrollbar v-loading="libLoading" height="340px">
        <p v-if="!libLoading && libShown.length === 0" class="dt__hint">
          {{
            installTab === 'often'
              ? '还没有常用 App，到「历史」里点 ☆ 设为常用'
              : '还没有上传过安装包，点上方「选择安装包」开始'
          }}
        </p>
        <div v-for="item in libShown" :key="item.id" class="dt__apk">
          <img
            v-if="item.appIcon"
            :src="item.appIcon"
            alt=""
            class="dt__apk-icon"
          />
          <div v-else class="dt__apk-icon dt__apk-icon--empty">
            {{ (item.appName || '?').slice(0, 1) }}
          </div>
          <div class="dt__apk-main">
            <div class="dt__apk-name">{{ item.appName }}</div>
            <div class="dt__apk-desc">{{ metaLine(item) }}</div>
            <div class="dt__apk-desc">
              {{ item.packageName || item.fileName }} ·
              {{ formatTime(item.lastUsedAt || item.uploadedAt) }}
            </div>
          </div>
          <div class="dt__apk-actions">
            <button
              :disabled="busy"
              class="dt__apk-btn dt__apk-btn--primary"
              type="button"
              @click="installFromLib(item)"
            >
              {{ installingId === item.id ? '安装中…' : '安装' }}
            </button>
            <button
              :title="item.often ? '取消常用' : '设为常用'"
              class="dt__apk-btn"
              type="button"
              @click="toggleOften(item)"
            >
              {{ item.often ? '★' : '☆' }}
            </button>
            <button
              class="dt__apk-btn dt__apk-btn--danger"
              title="从历史中删除（不影响设备上已装的应用）"
              type="button"
              @click="removeFromLib(item)"
            >
              删除
            </button>
          </div>
        </div>
      </el-scrollbar>
    </el-dialog>
  </div>
</template>

<style scoped>
.dt {
  display: flex;
  flex-direction: column;
  gap: 14px;
}
.dt__group {
  display: flex;
  flex-direction: column;
  gap: 6px;
}
.dt__row {
  display: grid;
  grid-template-columns: repeat(3, 1fr);
  gap: 4px;
}
.dt__label {
  color: var(--el-text-color-secondary, #909399);
  font-size: 12px;
}
.dt button {
  padding: 7px 4px;
  border: 1px solid var(--el-border-color, #dcdfe6);
  border-radius: 6px;
  background: var(--el-fill-color-blank, #fff);
  color: var(--el-text-color-primary, #303133);
  font-size: 12px;
  cursor: pointer;
}
.dt button:hover:not(:disabled) {
  border-color: var(--el-color-primary, #409eff);
  color: var(--el-color-primary, #409eff);
}
.dt button:disabled {
  cursor: not-allowed;
  opacity: 0.5;
}
.dt button:focus-visible {
  outline: 2px solid var(--el-color-primary, #409eff);
  outline-offset: 1px;
}
/* 直播入口卡片（比普通按钮更醒目，但不抢设备操作的注意力） */
.dt .dt__live {
  display: flex;
  align-items: center;
  gap: 9px;
  width: 100%;
  padding: 9px 10px;
  border: 1px solid rgb(79 70 229 / 22%);
  border-radius: 10px;
  background: linear-gradient(
    135deg,
    rgb(79 70 229 / 6%),
    rgb(124 58 237 / 3%)
  );
  text-align: left;
}
.dt .dt__live:hover:not(:disabled) {
  border-color: rgb(79 70 229 / 45%);
  background: linear-gradient(
    135deg,
    rgb(79 70 229 / 10%),
    rgb(124 58 237 / 5%)
  );
  color: inherit;
}
.dt__live-mark {
  display: flex;
  flex: none;
  align-items: center;
  justify-content: center;
  width: 26px;
  height: 26px;
  border-radius: 8px;
  background: linear-gradient(135deg, #4f46e5, #7c3aed);
}
.dt__live-mark svg {
  width: 15px;
  height: 15px;
  fill: none;
  stroke: #fff;
  stroke-linecap: round;
  stroke-linejoin: round;
  stroke-width: 1.8;
}
.dt__live-text {
  display: flex;
  flex: 1;
  flex-direction: column;
  min-width: 0;
}
.dt__live-text b {
  overflow: hidden;
  color: var(--el-text-color-primary, #0f172a);
  font-size: 12px;
  font-weight: 600;
  text-overflow: ellipsis;
  white-space: nowrap;
}
.dt__hint {
  margin: 8px 0 0;
  color: var(--el-text-color-secondary);
  font-size: 12px;
}
.dt__apps-bar {
  display: flex;
  gap: 10px;
  align-items: center;
  margin-bottom: 8px;
}
.dt__app {
  display: flex;
  justify-content: space-between;
  width: 100%;
  margin: 0 0 4px;
  padding: 6px 10px;
  text-align: left;
}
.dt__app span {
  color: var(--el-color-primary);
}

/* 安装应用：安装包历史 / 常用 App */
.dt__apk-add {
  display: flex;
  gap: 10px;
  align-items: center;
  padding: 10px;
  margin-bottom: 6px;
  background: var(--el-fill-color-light, #f5f7fa);
  border: 1px dashed var(--el-border-color, #dcdfe6);
  border-radius: 8px;
}
.dt__apk-pick {
  padding: 6px 12px;
  border: 1px solid var(--el-border-color, #dcdfe6);
  border-radius: 6px;
  background: var(--el-fill-color-blank, #fff);
  color: var(--el-text-color-primary, #303133);
  font-size: 12px;
  cursor: pointer;
}
.dt__apk-pick:hover:not(:disabled) {
  border-color: var(--el-color-primary, #409eff);
  color: var(--el-color-primary, #409eff);
}
.dt__apk {
  display: flex;
  gap: 10px;
  align-items: center;
  padding: 8px;
  margin-bottom: 6px;
  border: 1px solid var(--el-border-color-extra-light, #f2f6fc);
  border-radius: 8px;
}
.dt__apk:hover {
  border-color: var(--el-color-primary-light-5, #a0cfff);
}
.dt__apk-icon {
  flex-shrink: 0;
  width: 40px;
  height: 40px;
  border-radius: 8px;
  object-fit: contain;
}
.dt__apk-icon--empty {
  display: flex;
  align-items: center;
  justify-content: center;
  background: var(--el-fill-color, #f0f2f5);
  color: var(--el-text-color-secondary, #909399);
  font-size: 16px;
}
.dt__apk-main {
  flex: 1;
  min-width: 0;
}
.dt__apk-name {
  overflow: hidden;
  font-size: 13px;
  font-weight: 600;
  text-overflow: ellipsis;
  white-space: nowrap;
}
.dt__apk-desc {
  margin-top: 2px;
  overflow: hidden;
  color: var(--el-text-color-secondary, #909399);
  font-size: 11px;
  text-overflow: ellipsis;
  white-space: nowrap;
}
.dt__apk-actions {
  display: flex;
  flex-shrink: 0;
  gap: 4px;
  align-items: center;
}
.dt__apk-btn {
  padding: 4px 8px;
  border: 1px solid var(--el-border-color, #dcdfe6);
  border-radius: 6px;
  background: var(--el-fill-color-blank, #fff);
  color: var(--el-text-color-primary, #303133);
  font-size: 12px;
  cursor: pointer;
}
.dt__apk-btn:hover:not(:disabled) {
  border-color: var(--el-color-primary, #409eff);
  color: var(--el-color-primary, #409eff);
}
.dt__apk-btn:disabled {
  cursor: not-allowed;
  opacity: 0.5;
}
.dt__apk-btn--primary {
  border-color: var(--el-color-primary, #409eff);
  color: var(--el-color-primary, #409eff);
}
.dt__apk-btn--danger {
  color: var(--el-color-danger, #f56c6c);
}
.dt__apk-btn--danger:hover:not(:disabled) {
  border-color: var(--el-color-danger, #f56c6c);
  color: var(--el-color-danger, #f56c6c);
}
</style>

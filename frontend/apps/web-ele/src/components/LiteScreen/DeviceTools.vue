<script lang="ts" setup>
/**
 * 大窗侧栏里的「设备功能」：电源（开机/关机/重启）、旋转、清理后台、截图、分辨率、定位、打开网址、安装 APK、应用列表、文件管理。
 * 对应社媒前端 WebAdb 组件的「更多」菜单和底部操作；电源/定位走原来的 /device/update（AIBOX 节点接口），
 * 其余用 adb 命令，由 Lite 后端执行（/social/lite/device/{id}/action 等）。
 */
import { computed, ref } from 'vue';

import { ElMessage, ElMessageBox } from 'element-plus';

import { updateDeviceApi } from '#/api';

import { powerAction, type PowerOp } from './power';
import { deviceBase, downloadBlob, toolsGet, toolsPost, toolsUpload } from './tools-api';

const props = defineProps<{
  deviceId: number | string;
  /** 本机 USB / 局域网真机：没有 AIBOX 节点，电源与定位不可用 */
  local?: boolean;
  title?: string;
}>();
const emit = defineEmits<{ (e: 'files'): void; (e: 'busy', v: boolean): void }>();

const busy = ref(false);
const id = computed(() => props.deviceId);

async function guard(label: string, fn: () => Promise<{ code: number; msg: string }>, ok?: string) {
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
    await downloadBlob(`${deviceBase(id.value)}/screen?w=0&q=92`, name.replaceAll(/[\\/:*?"<>|\s]+/g, '_'));
    return { code: 200, msg: '截图已保存到下载目录' };
  });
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
  const lat = Number(loc.value.lat), lon = Number(loc.value.lon), alt = Number(loc.value.alt || 0);
  if (!(lat >= -90 && lat <= 90) || !(lon >= -180 && lon <= 180) || loc.value.lat === '' || loc.value.lon === '') {
    ElMessage.warning('纬度范围 -90～90，经度范围 -180～180');
    return;
  }
  const r = await guard('修改定位', async () => {
    const res: any = await updateDeviceApi({ deviceIds: [String(id.value)], locationReqVo: { emu_location_alt: alt, emu_location_lat: lat, emu_location_lon: lon }, operation: 'LOCATION' } as any);
    return { code: Number(res?.code ?? 200), msg: String(res?.msg ?? '') };
  }, '定位已修改');
  if (r?.code === 200) locDlg.value = false;
}

// ---- 打开网址
async function goUrl() {
  const { value } = await ElMessageBox.prompt('要在设备上打开的网址', '打开网址', { inputPattern: /^https?:\/\/\S{3,500}$/, inputErrorMessage: '请输入以 http:// 或 https:// 开头的网址', inputValue: 'https://ping0.cc/' }).catch(() => ({ value: '' }));
  if (value) await act('打开网址', 'go_url', { url: value });
}

// ---- 安装 APK
const apkInput = ref<HTMLInputElement | null>(null);
async function onApk(ev: Event) {
  const input = ev.target as HTMLInputElement;
  const f = input.files?.[0];
  input.value = '';
  if (!f) return;
  await guard('安装', async () => {
    const form = new FormData();
    form.append('file', f);
    return toolsUpload(id.value, '/apk', form);
  }, `${f.name} 安装成功`);
}

// ---- 应用
const appDlg = ref(false);
const apps = ref<{ package: string }[]>([]);
const appKey = ref('');
const appLoading = ref(false);
const showSystem = ref(false);
const shown = computed(() => apps.value.filter((a) => a.package.includes(appKey.value.trim().toLowerCase())));
async function loadApps() {
  appLoading.value = true;
  try {
    const r = await toolsGet<{ package: string }[]>(id.value, '/apps', { system: String(showSystem.value) });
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
        <button :disabled="busy" type="button" @click="power('POWER_ON')">开机</button>
        <button :disabled="busy" type="button" @click="power('RESTART')">重启</button>
        <button :disabled="busy" type="button" @click="power('SHUTDOWN')">关机</button>
      </div>
    </div>
    <div class="dt__group">
      <span class="dt__label">设备功能</span>
      <button :disabled="busy" type="button" @click="act('旋转', 'rotate')">旋转屏幕</button>
      <button :disabled="busy" type="button" title="关闭强制旋转，恢复系统自动旋转" @click="act('恢复自动旋转', 'rotate_reset')">恢复自动旋转</button>
      <button :disabled="busy" type="button" title="结束后台进程并回到桌面" @click="act('清理后台', 'clear_tasks')">清理后台</button>
      <button :disabled="busy" type="button" @click="act('打开设置', 'settings')">系统设置</button>
      <button :disabled="busy" type="button" @click="goUrl">打开网址</button>
      <button :disabled="busy" type="button" title="截图保存到设备相册" @click="act('截图', 'screenshot_album')">截图到相册</button>
      <button :disabled="busy" type="button" title="截图保存到这台电脑的下载目录" @click="shotToComputer">截图到电脑</button>
      <button :disabled="busy" type="button" @click="sizeDlg = true">修改分辨率</button>
      <button :disabled="busy" type="button" @click="act('恢复分辨率', 'size_reset')">恢复分辨率</button>
      <button v-if="!local" :disabled="busy" type="button" @click="locDlg = true">修改定位</button>
    </div>
    <div class="dt__group">
      <span class="dt__label">应用与文件</span>
      <button :disabled="busy" type="button" @click="openApps">应用列表</button>
      <button :disabled="busy" type="button" @click="apkInput?.click()">安装 APK</button>
      <input ref="apkInput" accept=".apk" hidden type="file" @change="onApk" />
      <button type="button" @click="emit('files')">文件管理</button>
    </div>

    <el-dialog v-model="sizeDlg" append-to-body title="修改分辨率" width="360px">
      <el-select v-model="sizeVal" allow-create default-first-option filterable placeholder="宽x高，例如 1080x1920" style="width: 100%">
        <el-option v-for="s in SIZES" :key="s" :label="s" :value="s" />
      </el-select>
      <p class="dt__hint">改的是设备的显示分辨率（wm size），可用「恢复分辨率」还原。</p>
      <template #footer>
        <el-button @click="sizeDlg = false">取消</el-button>
        <el-button :loading="busy" type="primary" @click="applySize">应用</el-button>
      </template>
    </el-dialog>

    <el-dialog v-model="locDlg" append-to-body title="修改定位" width="360px">
      <el-form label-width="64px">
        <el-form-item label="纬度"><el-input v-model="loc.lat" placeholder="例如 31.2304" /></el-form-item>
        <el-form-item label="经度"><el-input v-model="loc.lon" placeholder="例如 121.4737" /></el-form-item>
        <el-form-item label="海拔"><el-input v-model="loc.alt" placeholder="米，默认 0" /></el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="locDlg = false">取消</el-button>
        <el-button :loading="busy" type="primary" @click="applyLoc">应用</el-button>
      </template>
    </el-dialog>

    <el-dialog v-model="appDlg" append-to-body title="已安装应用" width="480px">
      <div class="dt__apps-bar">
        <el-input v-model="appKey" clearable placeholder="按包名搜索" />
        <el-checkbox v-model="showSystem" @change="loadApps">含系统应用</el-checkbox>
      </div>
      <el-scrollbar v-loading="appLoading" height="360px">
        <p v-if="!appLoading && shown.length === 0" class="dt__hint">没有匹配的应用</p>
        <button v-for="a in shown" :key="a.package" class="dt__app" type="button" @click="launch(a.package)">{{ a.package }}<span>启动</span></button>
      </el-scrollbar>
    </el-dialog>
  </div>
</template>

<style scoped>
.dt { display: flex; flex-direction: column; gap: 14px; }
.dt__group { display: flex; flex-direction: column; gap: 6px; }
.dt__row { display: grid; grid-template-columns: repeat(3, 1fr); gap: 4px; }
.dt__label { color: var(--el-text-color-secondary, #909399); font-size: 12px; }
.dt button {
  padding: 7px 4px;
  border: 1px solid var(--el-border-color, #dcdfe6);
  border-radius: 6px;
  background: var(--el-fill-color-blank, #fff);
  color: var(--el-text-color-primary, #303133);
  font-size: 12px;
  cursor: pointer;
}
.dt button:hover:not(:disabled) { border-color: var(--el-color-primary, #409eff); color: var(--el-color-primary, #409eff); }
.dt button:disabled { cursor: not-allowed; opacity: 0.5; }
.dt button:focus-visible { outline: 2px solid var(--el-color-primary, #409eff); outline-offset: 1px; }
.dt__hint { margin: 8px 0 0; color: var(--el-text-color-secondary); font-size: 12px; }
.dt__apps-bar { display: flex; gap: 10px; align-items: center; margin-bottom: 8px; }
.dt__app { display: flex; justify-content: space-between; width: 100%; margin: 0 0 4px; padding: 6px 10px; text-align: left; }
.dt__app span { color: var(--el-color-primary); }
</style>

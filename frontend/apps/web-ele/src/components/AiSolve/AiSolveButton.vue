<script lang="ts" setup>
/**
 * 统一的「交给 CallFans AI 解决」按钮：请求类错误已由全局拦截器自动提示；
 * 非请求类失败（任务失败、批量操作结果、页面状态异常等）可用这个组件接入同一套 AI 异常处理流程。
 */
import type { ErrorSolveContext } from './error-solve-bus';

import { ElMessage } from 'element-plus';

import { openErrorSolve } from './error-solve-bus';

const props = withDefaults(
  defineProps<{
    apiPath?: string;
    disabled?: boolean;
    label?: string;
    message: string;
    method?: string;
    module?: string;
    params?: Record<string, any>;
    plain?: boolean;
    size?: 'default' | 'large' | 'small';
    type?: 'danger' | 'default' | 'info' | 'primary' | 'success' | 'warning';
  }>(),
  {
    label: '交给 CallFans AI 解决',
    method: 'GET',
    plain: true,
    size: 'small',
    type: 'primary',
  },
);

function currentPagePath(): string {
  try {
    const hash = window.location.hash || '';
    if (hash) return hash.replace(/^#/, '').split('?')[0] || '/';
    return window.location.pathname || '/';
  } catch {
    return '';
  }
}

function open() {
  const msg = (props.message || '').trim() || '当前操作出现异常';
  const ctx: ErrorSolveContext = {
    apiPath: props.apiPath,
    message: props.module ? `${props.module}：${msg}` : msg,
    method: props.method,
    pagePath: currentPagePath(),
    pageTitle: typeof document === 'undefined' ? '' : document.title,
    params: props.params ?? {},
    time: new Date().toISOString(),
  };
  if (!openErrorSolve(ctx)) {
    ElMessage.warning('AI 异常处理入口尚未就绪，请稍后重试');
  }
}

defineExpose({ open });
</script>

<template>
  <el-button
    :disabled="disabled"
    :plain="plain"
    :size="size"
    :type="type"
    @click.stop="open"
  >
    {{ label }}
  </el-button>
</template>

<script lang="ts" setup>
import MarkdownIt from 'markdown-it';
import { computed } from 'vue';

const props = withDefaults(
  defineProps<{
    mdText?: string;
  }>(),
  {
    mdText: '',
  },
);

const md = new MarkdownIt({
  breaks: true,
  html: false,
  linkify: true,
  typographer: true,
});

const htmlContent = computed(() => {
  const text = props.mdText || '';
  if (!text) return '';
  return md.render(text);
});
</script>

<template>
  <div class="markdown-content" v-html="htmlContent" />
</template>

<style scoped>
.markdown-content {
  line-height: 1.8;
  padding: 16px;
  color: var(--el-text-color-primary);
  font-size: 14px;
  word-break: break-word;
}

.markdown-content :deep(h1),
.markdown-content :deep(h2),
.markdown-content :deep(h3),
.markdown-content :deep(h4),
.markdown-content :deep(h5),
.markdown-content :deep(h6) {
  margin: 1.2em 0 0.6em;
  font-weight: 600;
  line-height: 1.4;
  color: var(--el-text-color-primary);
}

.markdown-content :deep(h1) {
  font-size: 1.5em;
}

.markdown-content :deep(h2) {
  font-size: 1.3em;
}

.markdown-content :deep(h3) {
  font-size: 1.15em;
}

.markdown-content :deep(p) {
  margin: 0.8em 0;
}

.markdown-content :deep(ul),
.markdown-content :deep(ol) {
  margin: 0.8em 0;
  padding-left: 1.5em;
}

.markdown-content :deep(li) {
  margin: 0.3em 0;
}

.markdown-content :deep(strong) {
  font-weight: 600;
}

.markdown-content :deep(blockquote) {
  margin: 1em 0;
  padding: 0.5em 1em;
  border-left: 4px solid var(--el-border-color);
  color: var(--el-text-color-secondary);
  background: var(--el-fill-color-light);
}

.markdown-content :deep(hr) {
  margin: 1.5em 0;
  border: none;
  border-top: 1px solid var(--el-border-color-light);
}

.markdown-content :deep(code) {
  padding: 0.15em 0.4em;
  font-size: 0.9em;
  background: var(--el-fill-color-light);
  border-radius: 4px;
}

.markdown-content :deep(pre) {
  margin: 1em 0;
  padding: 12px;
  background: var(--el-fill-color-light);
  border-radius: 4px;
  overflow-x: auto;
}

.markdown-content :deep(pre code) {
  padding: 0;
  background: transparent;
}

.markdown-content :deep(table) {
  width: 100%;
  margin: 1em 0;
  border-collapse: collapse;
}

.markdown-content :deep(th),
.markdown-content :deep(td) {
  padding: 8px 12px;
  border: 1px solid var(--el-border-color-light);
  text-align: left;
}

.markdown-content :deep(th) {
  background: var(--el-fill-color-light);
  font-weight: 600;
}

.markdown-content :deep(a) {
  color: var(--el-color-primary);
  text-decoration: none;
}

.markdown-content :deep(a:hover) {
  text-decoration: underline;
}
</style>

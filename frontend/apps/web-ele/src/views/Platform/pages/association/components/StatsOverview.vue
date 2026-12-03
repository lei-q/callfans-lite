<script lang="ts" setup>
defineProps<{
  stats: Array<{ current: number; key: string; total: number }>;
}>();
const emit = defineEmits<{ jump: [key: string] }>();
const titles: Record<string, string> = {
  accountPool: '账号池',
  containerPool: '容器池',
  proxyPool: '代理池',
  userCount: '用户数',
};
const caps: Record<string, string> = {
  accountPool: '已使用 / 总数',
  containerPool: '已使用 / 总数',
  proxyPool: '已使用 / 总数',
  userCount: '已分配 / 总数',
};
</script>

<template>
  <el-row :gutter="16" class="ac-stats" style="margin-bottom: 12px">
    <el-col v-for="s in stats" :key="s.key" :lg="6" :sm="12" :xs="24">
      <el-card shadow="hover">
        <div class="stat">
          <div
            class="title"
            @click="s.key !== 'userCount' && emit('jump', s.key)"
          >
            {{ titles[s.key] }}
          </div>
          <div class="value">
            <span>{{ s.current }}</span>
            <span class="total">/ {{ s.total }}</span>
          </div>
          <div class="cap">{{ caps[s.key] }}</div>
        </div>
      </el-card>
    </el-col>
  </el-row>
</template>

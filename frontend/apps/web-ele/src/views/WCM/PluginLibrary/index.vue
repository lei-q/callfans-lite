<script setup lang="ts">
import { Page } from '@vben/common-ui';

import Carousel from './components/carousel/index.vue';
import TypeList from './components/typeList/index.vue';
</script>

<template>
  <Page auto-content-height>
    <div class="plugin-library-wrap">
      <Carousel />
      <TypeList />
    </div>
  </Page>
</template>

<style scoped>
.plugin-library-wrap {
  display: flex;
  flex-direction: column;
  gap: 16px;
  background-color: transparent;
}
</style>

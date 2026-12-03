<script setup lang="ts">
import { nextTick, onMounted, onUnmounted, ref } from 'vue';

import type { CarouselInstance } from 'element-plus';

import banner1 from '#/assets/image/banner/banner1.jpg';
import banner2 from '#/assets/image/banner/banner2.png';
import banner3 from '#/assets/image/banner/banner3.png';
import banner4 from '#/assets/image/banner/banner4.png';
import banner5 from '#/assets/image/banner/banner5.png';

/** 与旧项目 PluginLibrary/carousel 一致：5 张 banner 图轮播 */
const bannerList = [banner1, banner2, banner3, banner4, banner5];

/** Ant Design outline left-circle / right-circle（旧版 a-icon type="left-circle"） */
const LEFT_CIRCLE_PATHS = [
  'M603.3 327.5l-246 178a7.95 7.95 0 0 0 0 12.9l246 178c5.3 3.8 12.7 0 12.7-6.5V643c0-10.2-4.9-19.9-13.2-25.9L457.4 512l145.4-105.2c8.3-6 13.2-15.6 13.2-25.9V334c0-6.5-7.4-10.3-12.7-6.5z',
  'M512 64C264.6 64 64 264.6 64 512s200.6 448 448 448 448-200.6 448-448S759.4 64 512 64zm0 820c-205.4 0-372-166.6-372-372s166.6-372 372-372 372 166.6 372 372-166.6 372-372 372z',
];
const RIGHT_CIRCLE_PATHS = [
  'M666.7 505.5l-246-178A8 8 0 0 0 408 334v46.9c0 10.2 4.9 19.9 13.2 25.9L566.6 512 421.2 617.2c-8.3 6-13.2 15.6-13.2 25.9V690c0 6.5 7.4 10.3 12.7 6.5l246-178c4.4-3.2 4.4-9.8 0-13z',
  'M512 64C264.6 64 64 264.6 64 512s200.6 448 448 448 448-200.6 448-448S759.4 64 512 64zm0 820c-205.4 0-372-166.6-372-372s166.6-372 372-372 372 166.6 372 372-166.6 372-372 372z',
];

const bannerAspectRatio = 1636 / 142;
const carouselWrapRef = ref<HTMLElement | null>(null);
const carouselInst = ref<CarouselInstance>();
const carouselHeight = ref(142);
let resizeObserver: null | ResizeObserver = null;

function updateCarouselHeight(width?: number) {
  const currentWidth = width ?? carouselWrapRef.value?.clientWidth ?? 1636;
  carouselHeight.value = Math.max(60, Math.round(currentWidth / bannerAspectRatio));
}

function goPrev() {
  carouselInst.value?.prev();
}

function goNext() {
  carouselInst.value?.next();
}

onMounted(async () => {
  await nextTick();
  updateCarouselHeight();
  if (!carouselWrapRef.value) return;
  resizeObserver = new ResizeObserver((entries) => {
    const rect = entries[0]?.contentRect;
    if (!rect) return;
    updateCarouselHeight(rect.width);
  });
  resizeObserver.observe(carouselWrapRef.value);
});

onUnmounted(() => {
  resizeObserver?.disconnect();
  resizeObserver = null;
});
</script>

<template>
  <div ref="carouselWrapRef" class="plugin-carousel-wrap">
    <el-carousel
      ref="carouselInst"
      class="plugin-carousel"
      :height="`${carouselHeight}px`"
      indicator-position="outside"
      :interval="5000"
      arrow="never"
      autoplay
    >
      <el-carousel-item v-for="(src, index) in bannerList" :key="index">
        <img class="banner-item" :src="src" alt="" />
      </el-carousel-item>
    </el-carousel>

    <!-- 旧项目 a-carousel custom-slick-arrow + a-icon left-circle/right-circle -->
    <button
      type="button"
      class="custom-slick-arrow custom-slick-arrow--left"
      aria-label="previous"
      @click="goPrev"
    >
      <svg
        class="circle-arrow-icon"
        viewBox="64 64 896 896"
        width="25"
        height="25"
        aria-hidden="true"
      >
        <path
          v-for="(d, i) in LEFT_CIRCLE_PATHS"
          :key="i"
          fill="currentColor"
          :d="d"
        />
      </svg>
    </button>
    <button
      type="button"
      class="custom-slick-arrow custom-slick-arrow--right"
      aria-label="next"
      @click="goNext"
    >
      <svg
        class="circle-arrow-icon"
        viewBox="64 64 896 896"
        width="25"
        height="25"
        aria-hidden="true"
      >
        <path
          v-for="(d, i) in RIGHT_CIRCLE_PATHS"
          :key="i"
          fill="currentColor"
          :d="d"
        />
      </svg>
    </button>
  </div>
</template>

<style scoped>
.plugin-carousel-wrap {
  position: relative;
  overflow: hidden;
  border-radius: 8px;
}

.plugin-carousel {
  overflow: hidden;
}

:deep(.el-carousel__container) {
  background: #364d79;
}

.banner-item {
  display: block;
  width: 100%;
  height: 100%;
  object-fit: fill;
}

/* 与旧版 .custom-slick-arrow 一致 */
.custom-slick-arrow {
  position: absolute;
  top: 50%;
  z-index: 2;
  display: flex;
  align-items: center;
  justify-content: center;
  width: 25px;
  height: 25px;
  padding: 0;
  font-size: 25px;
  color: #fff;
  cursor: pointer;
  background-color: rgb(31 45 61 / 11%);
  border: none;
  border-radius: 50%;
  opacity: 0.3;
  transform: translateY(-50%);
  transition: opacity 0.2s ease;
}

.custom-slick-arrow:hover {
  opacity: 0.5;
}

.custom-slick-arrow--left {
  left: 10px;
}

.custom-slick-arrow--right {
  right: 10px;
}

.circle-arrow-icon {
  display: block;
  flex-shrink: 0;
}
</style>

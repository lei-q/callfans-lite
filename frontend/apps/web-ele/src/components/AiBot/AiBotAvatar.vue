<script lang="ts" setup>
/**
 * 机器人形象「小法」：圆润的小机器人——天线上一颗发光的小球，大眼睛（会眨眼），腮红和微笑。
 * 纯 SVG，随 size 缩放；thinking=true 时天线灯闪烁、眼睛左右看。
 */
withDefaults(defineProps<{ size?: number; thinking?: boolean }>(), {
  size: 40,
  thinking: false,
});
</script>

<template>
  <svg
    class="ai-avatar"
    :class="{ 'is-thinking': thinking }"
    :width="size"
    :height="size"
    viewBox="0 0 64 64"
    role="img"
    aria-label="CallFans AI"
  >
    <defs>
      <linearGradient id="aiAvBg" x1="0" y1="0" x2="1" y2="1">
        <stop offset="0" stop-color="#7c8cff" />
        <stop offset="1" stop-color="#3b5bff" />
      </linearGradient>
    </defs>
    <circle cx="32" cy="32" r="32" fill="url(#aiAvBg)" />
    <!-- 天线 -->
    <line
      x1="32"
      y1="13"
      x2="32"
      y2="19"
      stroke="#fff"
      stroke-width="2.5"
      stroke-linecap="round"
    />
    <circle class="ai-av-lamp" cx="32" cy="11" r="3.4" fill="#ffd43b" />
    <!-- 耳朵 -->
    <rect x="9" y="31" width="5" height="12" rx="2.5" fill="#dfe5ff" />
    <rect x="50" y="31" width="5" height="12" rx="2.5" fill="#dfe5ff" />
    <!-- 脸 -->
    <rect x="13" y="19" width="38" height="32" rx="13" fill="#fff" />
    <rect x="17" y="24" width="30" height="22" rx="9" fill="#26327d" />
    <!-- 眼睛 -->
    <g class="ai-av-eyes">
      <ellipse
        class="ai-av-eye"
        cx="26"
        cy="34"
        rx="3.4"
        ry="4.2"
        fill="#6ff2ff"
      />
      <ellipse
        class="ai-av-eye"
        cx="38"
        cy="34"
        rx="3.4"
        ry="4.2"
        fill="#6ff2ff"
      />
    </g>
    <!-- 微笑与腮红 -->
    <path
      d="M28.5 41.2c1.9 1.7 5.1 1.7 7 0"
      fill="none"
      stroke="#6ff2ff"
      stroke-width="1.8"
      stroke-linecap="round"
    />
    <circle cx="21.5" cy="40.5" r="2" fill="#ff8fab" opacity=".75" />
    <circle cx="42.5" cy="40.5" r="2" fill="#ff8fab" opacity=".75" />
  </svg>
</template>

<style scoped>
.ai-avatar {
  display: block;
  flex: none;
}

.ai-av-eye {
  transform-box: fill-box;
  transform-origin: center;
  animation: ai-blink 4.5s infinite;
}

.ai-av-lamp {
  animation: ai-lamp 2.4s ease-in-out infinite;
}

.is-thinking .ai-av-lamp {
  animation: ai-lamp 0.5s ease-in-out infinite;
}

.is-thinking .ai-av-eyes {
  animation: ai-look 1.1s ease-in-out infinite;
}

@keyframes ai-blink {
  0%,
  92%,
  100% {
    transform: scaleY(1);
  }

  96% {
    transform: scaleY(0.1);
  }
}

@keyframes ai-lamp {
  0%,
  100% {
    opacity: 1;
  }

  50% {
    opacity: 0.35;
  }
}

@keyframes ai-look {
  0%,
  100% {
    transform: translateX(-1.6px);
  }

  50% {
    transform: translateX(1.6px);
  }
}

@media (prefers-reduced-motion: reduce) {
  .ai-av-eye,
  .ai-av-lamp,
  .is-thinking .ai-av-eyes {
    animation: none;
  }
}
</style>

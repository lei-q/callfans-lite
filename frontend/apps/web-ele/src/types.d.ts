declare module 'splitpanes';
declare module 'qrcode';

// WebAdb 为历史 JS 单文件组件（<script setup> 无 lang="ts"），
// TS 会把它当无声明的 JS 模块处理，这里补一个最小声明避免 TS7016
declare module '#/components/WebAdb/index.vue' {
  import type { DefineComponent } from 'vue';

  const WebAdb: DefineComponent<Record<string, unknown>>;
  export default WebAdb;
}

declare module 'app-info-parser/src/apk' {
  const ApkParser: new (file: File) => { parse(): Promise<any> };
  export default ApkParser;
}

// iconfont sprite 脚本无类型声明，仅作副作用引入以注入 SVG symbol（非开发环境使用）
declare module '#/assets/iconfont/iconfont.js';

declare module 'axios' {
  interface AxiosRequestConfig {
    /** 请求级标记：关闭失败时的全局 toast，由调用方自行处理错误提示与重试节奏 */
    silentError?: boolean;
  }
}

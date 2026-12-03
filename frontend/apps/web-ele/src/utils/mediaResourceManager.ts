/**
 * 媒体资源缓存管理器
 *
 * 架构：
 *   mediaPool（200MB）— 图片 Blob + 视频首帧 dataUrl，共享 LRU 淘汰
 *   videoPool（300MB）— 视频全量 Blob，预览时写入
 *
 * 使用：
 *   列表：img.src = 代理路径（Vite proxy），preload() 后台 fetch → Blob 缓存
 *   详情：getResource() 取 Blob URL / getFirstFrame() 取首帧
 *   预览：getResource({ isVideo: true }) 取视频 Blob URL
 *
 * 并发：preload() 最多 20 个同时 fetch，满则丢弃；getResource() 不受限
 */

import { ref } from 'vue';

import { toProxyUrl } from './asset-url';

// #region Types

type Entry =
  | { status: 'loading'; promise: Promise<string>; size: 0; lastAccess: number; url: string }
  | { status: 'ready'; blobUrl: string; blob: Blob; size: number; lastAccess: number; url: string; isDataUrl?: boolean };

// #endregion

// #region Constants

const DYNAMIC_PARAMS = ['token', 'timestamp', '_t', 'random', 'sign', 't'];
const MAX_CONCURRENT = 20;
const MEDIA_POOL_SIZE = 200 * 1024 * 1024; // 200MB
const VIDEO_POOL_SIZE = 300 * 1024 * 1024; // 300MB

// #endregion

// #region Helpers

/** URL 归一化：剥离 token/timestamp 等动态参数，兼容相对和绝对 URL */
function normalizeUrl(url: string): string {
  const qIdx = url.indexOf('?');
  if (qIdx === -1) return url;

  const base = url.slice(0, qIdx);
  const params = new URLSearchParams(url.slice(qIdx + 1));
  for (const p of DYNAMIC_PARAMS) {
    params.delete(p);
  }
  const remaining = params.toString();
  return remaining ? `${base}?${remaining}` : base;
}

// #endregion

// #region CachePool

/** LRU 缓存池：按总字节数限制，超限时逐出最久未访问的 ready 条目 */
class CachePool {
  private cache = new Map<string, Entry>();
  totalSize = 0;

  constructor(private maxSize: number) {}

  get(key: string): Entry | undefined {
    const entry = this.cache.get(key);
    if (entry && entry.status === 'ready') {
      entry.lastAccess = Date.now();
    }
    return entry;
  }

  /** 写入 loading 占位符（size=0，不触发 LRU） */
  setLoading(key: string, promise: Promise<string>): void {
    this.cache.set(key, {
      status: 'loading',
      promise,
      size: 0,
      lastAccess: Date.now(),
      url: key,
    });
  }

  /** 写入 ready 条目（真实 size，触发 LRU 淘汰） */
  setReady(key: string, blobUrl: string, blob: Blob): void {
    this.evictForSize(blob.size);
    this.cache.delete(key); // 移除 loading 占位符
    this.cache.set(key, {
      status: 'ready',
      blobUrl,
      blob,
      size: blob.size,
      lastAccess: Date.now(),
      url: key,
    });
    this.totalSize += blob.size;
  }

  /** 写入首帧 dataUrl（isDataUrl=true，evict 时不 revoke） */
  setDataUrl(key: string, dataUrl: string): void {
    const size = dataUrl.length;
    this.evictForSize(size);

    const old = this.cache.get(key);
    if (old && old.status === 'ready') {
      this.totalSize -= old.size;
    }

    this.cache.set(key, {
      status: 'ready',
      blobUrl: dataUrl,
      blob: new Blob([], { type: 'text/plain' }),
      size,
      lastAccess: Date.now(),
      url: key,
      isDataUrl: true,
    });
    this.totalSize += size;
  }

  delete(key: string): void {
    const entry = this.cache.get(key);
    if (!entry) return;
    if (entry.status === 'ready') {
      if (entry.blobUrl && !entry.isDataUrl) {
        URL.revokeObjectURL(entry.blobUrl);
      }
      this.totalSize -= entry.size;
    }
    this.cache.delete(key);
  }

  clear(): void {
    for (const [, entry] of this.cache) {
      if (entry.status === 'ready' && entry.blobUrl && !entry.isDataUrl) {
        URL.revokeObjectURL(entry.blobUrl);
      }
    }
    this.cache.clear();
    this.totalSize = 0;
  }

  getStats() {
    let readyCount = 0;
    for (const [, e] of this.cache) {
      if (e.status === 'ready') readyCount++;
    }
    return { entries: this.cache.size, readyEntries: readyCount, totalSize: this.totalSize };
  }

  /** 按 lastAccess 升序逐出 ready 条目，直到腾出 neededSize 空间 */
  private evictForSize(neededSize: number): void {
    while (this.totalSize + neededSize > this.maxSize && this.cache.size > 0) {
      let oldestKey = '';
      let oldestTime = Infinity;
      for (const [k, e] of this.cache) {
        if (e.status === 'ready' && e.lastAccess < oldestTime) {
          oldestTime = e.lastAccess;
          oldestKey = k;
        }
      }
      if (!oldestKey) break; // 只剩 loading 条目，无法逐出

      const entry = this.cache.get(oldestKey)!;
      if (entry.status === 'ready') {
        if (entry.blobUrl && !entry.isDataUrl) {
          URL.revokeObjectURL(entry.blobUrl);
        }
        this.totalSize -= entry.size;
      }
      this.cache.delete(oldestKey);
    }
  }
}

// #endregion

// #region MediaResourceManager

export class MediaResourceManager {
  private mediaPool = new CachePool(MEDIA_POOL_SIZE);
  private videoPool = new CachePool(VIDEO_POOL_SIZE);
  private pending = 0;

  /** 响应式信号：首帧存入时自增，驱动 Detail 的 watchEffect 自动刷新 */
  frameVersion = ref(0);

  // ==================== 公开 API ====================

  /**
   * 后台预加载图片（列表懒加载用，fire-and-forget）
   * url 已是 toProxyUrl 处理后的代理路径
   */
  preload(url: string): void {
    if (this.pending >= MAX_CONCURRENT) return;
    const key = normalizeUrl(url);
    if (this.mediaPool.get(key)) return;
    this.enqueue(url, key, this.mediaPool);
  }

  /**
   * 获取资源 URL（详情 / 预览用，返回 Blob URL 或原始 URL）
   * @param isVideo - true 时写入 videoPool，否则写入 mediaPool
   */
  async getResource(url: string, options?: { isVideo?: boolean }): Promise<string> {
    const key = normalizeUrl(url);
    const isVideo = options?.isVideo ?? false;
    const pool = isVideo ? this.videoPool : this.mediaPool;

    const entry = pool.get(key);
    if (entry?.status === 'ready') return entry.blobUrl!;
    if (entry?.status === 'loading') return entry.promise;

    return this.enqueue(url, key, pool);
  }

  /** 存储视频首帧 JPEG dataUrl 到 mediaPool */
  storeFirstFrame(url: string, dataUrl: string): void {
    const key = normalizeUrl(url);

    // 已有 ready 条目则跳过（可能已有图片 Blob 缓存，首帧优先级低）
    const existing = this.mediaPool.get(key);
    if (existing?.status === 'ready') return;

    this.mediaPool.setDataUrl(key, dataUrl);
    this.frameVersion.value++;
  }

  /** 同步获取首帧 dataUrl（已在 mediaPool 中） */
  getFirstFrame(url: string): string | null {
    const key = normalizeUrl(url);
    const entry = this.mediaPool.get(key);
    if (entry?.status === 'ready' && entry.isDataUrl) {
      return entry.blobUrl!;
    }
    return null;
  }

  /** 清空所有缓存，释放 Blob URL */
  clearAll(): void {
    this.mediaPool.clear();
    this.videoPool.clear();
  }

  /** 调试：返回各池统计信息 */
  getStats() {
    return {
      mediaPool: this.mediaPool.getStats(),
      videoPool: this.videoPool.getStats(),
      pendingFetches: this.pending,
    };
  }

  // ==================== 内部方法 ====================

  /**
   * 入队 fetch 请求
   * - 二次检查避免重复（可能排队期间已被其他调用加载）
   * - 写入 loading 占位符 → fetch → 更新为 ready
   */
  private enqueue(url: string, key: string, pool: CachePool): Promise<string> {
    // 二次检查
    const fresh = pool.get(key);
    if (fresh?.status === 'ready') return Promise.resolve(fresh.blobUrl!);
    if (fresh?.status === 'loading') return fresh.promise;

    this.pending++;
    const promise = this.load(url, key, pool);

    pool.setLoading(key, promise);

    promise
      .catch(() => {
        pool.delete(key);
      })
      .finally(() => {
        this.pending--;
      });

    return promise;
  }

  /** 实际 fetch 逻辑：代理 URL → fetch → Blob → blobUrl → 写入缓存池 */
  private async load(url: string, key: string, pool: CachePool): Promise<string> {
    const proxyUrl = toProxyUrl(url);
    const response = await fetch(proxyUrl);
    if (!response.ok) throw new Error(`HTTP ${response.status}`);

    // 大文件预检：content-length 超池上限 → 不缓存
    const poolMax = pool === this.videoPool ? VIDEO_POOL_SIZE : MEDIA_POOL_SIZE;
    const cl = Number(response.headers.get('content-length') || 0);
    if (cl > poolMax) {
      pool.delete(key);
      return url;
    }

    const blob = await response.blob();
    if (blob.size > poolMax) {
      pool.delete(key);
      return url;
    }

    const blobUrl = URL.createObjectURL(blob);
    pool.setReady(key, blobUrl, blob);
    return blobUrl;
  }
}

// #endregion

export const mediaManager = new MediaResourceManager();

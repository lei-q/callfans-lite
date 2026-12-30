/**
 * Lite 实时投屏客户端：WebSocket 收设备端编码好的 H.264（Annex-B），用 WebCodecs 解码画到 canvas；
 * 触摸/按键走同一条 WebSocket 反向发回，后端经 scrcpy 控制通道直接注入（没有额外进程，延迟几十毫秒）。
 *
 * 线路格式见后端 LiteStreamProtocol：
 *   收：文本 {"type":"meta","width","height"}；二进制 [type:1][ptsUs:8][payload]，type 0=配置(SPS/PPS) 1=关键帧 2=普通帧
 *   发：[1][action][x:i32][y:i32] 触摸； [2][action][keycode:i32] 按键； [3][x][y][h:i16][v:i16] 滚动； [4] 请求关键帧；
 *       [5][paste:1][len:i32][utf8] 键盘输入的文字（写设备剪贴板并粘贴）
 */
export type StreamState = 'connecting' | 'live' | 'failed' | 'closed';

export interface StreamOptions {
  canvas: HTMLCanvasElement;
  /** 取 WebSocket 票据：返回 { ticket, path } 或抛出带 message 的错误 */
  getTicket: () => Promise<{ path: string; ticket: string }>;
  onState: (state: StreamState, message?: string) => void;
  onFps?: (fps: number) => void;
  /** 视频帧尺寸变化（首帧、设备旋转） */
  onSize?: (w: number, h: number) => void;
}

export function webCodecsSupported(): boolean {
  return typeof window !== 'undefined' && 'VideoDecoder' in window && 'EncodedVideoChunk' in window;
}

/** 从配置包（Annex-B）里取 SPS 的前三个字节，拼成 WebCodecs 要的 avc1.PPCCLL；找不到返回 null。 */
export function avcCodecString(annexB: Uint8Array): null | string {
  for (let i = 0; i + 4 < annexB.length; i++) {
    const sc3 = annexB[i] === 0 && annexB[i + 1] === 0 && annexB[i + 2] === 1;
    const sc4 = annexB[i] === 0 && annexB[i + 1] === 0 && annexB[i + 2] === 0 && annexB[i + 3] === 1;
    if (!sc3 && !sc4) continue;
    const nal = i + (sc4 ? 4 : 3);
    if ((annexB[nal] & 0x1f) === 7 && nal + 3 < annexB.length) {
      const h = (n: number) => n.toString(16).padStart(2, '0');
      return `avc1.${h(annexB[nal + 1])}${h(annexB[nal + 2])}${h(annexB[nal + 3])}`;
    }
  }
  return null;
}

function sameBytes(a: Uint8Array, b: Uint8Array): boolean {
  if (a.length !== b.length) return false;
  for (let i = 0; i < a.length; i++) if (a[i] !== b[i]) return false;
  return true;
}

export class LiteStreamClient {
  private ws: null | WebSocket = null;
  private decoder: null | VideoDecoder = null;
  private config: null | Uint8Array = null;
  private configGen = 0;
  private configuring = false;
  private gotKey = false;
  private pending: null | VideoFrame = null;
  private raf = 0;
  private stopped = false;
  private frames = 0;
  private fpsStart = 0;
  private live = false;
  /** 当前视频帧尺寸（触摸坐标要用这个坐标系） */
  frameW = 0;
  frameH = 0;

  constructor(private readonly o: StreamOptions) {}

  async start(): Promise<void> {
    this.stopped = false;
    this.o.onState('connecting');
    let t: { path: string; ticket: string };
    try {
      t = await this.o.getTicket();
    } catch (error: any) {
      return this.fail(error?.message || '无法获取投屏票据');
    }
    if (this.stopped) return;
    const url = `${location.protocol === 'https:' ? 'wss' : 'ws'}://${location.host}${t.path}?ticket=${encodeURIComponent(t.ticket)}`;
    const ws = new WebSocket(url);
    ws.binaryType = 'arraybuffer';
    this.ws = ws;
    ws.addEventListener('message', (e) => this.onMessage(e));
    ws.addEventListener('close', (e) => {
      if (this.ws !== ws) return;
      this.teardownDecoder();
      this.ws = null;
      if (this.stopped) return;
      // 4005 = 设备端启动失败（原因在 reason 里），其余按「流结束」处理，由上层决定是否重连
      this.o.onState(e.code === 4005 ? 'failed' : 'closed', e.reason || undefined);
    });
    ws.addEventListener('error', () => { /* close 事件里统一处理 */ });
  }

  stop(): void {
    this.stopped = true;
    this.configGen += 1;
    this.configuring = false;
    const ws = this.ws;
    this.ws = null;
    try { ws?.close(1000); } catch { /* 已关闭 */ }
    this.teardownDecoder();
  }

  // ---- 收 ----
  private onMessage(e: MessageEvent): void {
    if (typeof e.data === 'string') {
      try {
        const m = JSON.parse(e.data);
        if (m.type === 'meta') { this.frameW = m.width; this.frameH = m.height; }
      } catch { /* 忽略 */ }
      return;
    }
    const buf = new Uint8Array(e.data as ArrayBuffer);
    if (buf.length < 9) return;
    const type = buf[0];
    const pts = Number(new DataView(buf.buffer, buf.byteOffset, buf.byteLength).getBigUint64(1));
    const payload = buf.subarray(9);
    if (type === 0) {
      // 配置没变（设备每次重启编码都会重发一遍）就别动解码器：重置解码器 + 请求关键帧会让设备端再重发配置，形成自我循环，帧率被压到个位数
      const same = !!this.config && sameBytes(this.config, payload)
        && (this.configuring || this.decoder?.state === 'configured');
      this.config = payload.slice();
      if (!same) this.configure();
      return;
    }
    if (!this.decoder || this.decoder.state !== 'configured' || !this.config) return;
    if (type === 1) this.gotKey = true;
    if (!this.gotKey) return;
    // Annex-B 模式下 SPS/PPS 必须在码流里：设备端把它们单独放在配置包，所以每个关键帧前补上
    let data = payload;
    if (type === 1) {
      data = new Uint8Array(this.config.length + payload.length);
      data.set(this.config, 0);
      data.set(payload, this.config.length);
    }
    try {
      this.decoder.decode(new EncodedVideoChunk({ type: type === 1 ? 'key' : 'delta', timestamp: pts, data }));
    } catch {
      this.requestKeyFrame(); // 解码器状态不对：丢掉这一帧，请求新的关键帧
      this.gotKey = false;
    }
  }

  private configure(): void {
    if (!this.config) return;
    const config = this.config.slice();
    const codec = avcCodecString(config);
    if (!codec) return this.fail('无法识别视频编码参数');
    const gen = ++this.configGen;
    this.configuring = true;
    this.gotKey = false;
    this.teardownDecoder();
    void this.configureAsync(codec, gen);
  }

  /**
   * 逐级探测可用的 VideoDecoder 配置：先硬件解码，不行再退回 no-preference / 纯软件解码，
   * 并且必须先 isConfigSupported() 再 configure()（否则部分 Linux/Windows Chromium 会直接报
   * “Unsupported configuration. Check isConfigSupported() prior to calling configure()”）。
   */
  private async configureAsync(codec: string, gen: number): Promise<void> {
    const base = { codec, optimizeForLatency: true, avc: { format: 'annexb' as const } };
    const candidates: VideoDecoderConfig[] = [
      { ...base, hardwareAcceleration: 'prefer-hardware' },
      { ...base, hardwareAcceleration: 'no-preference' },
      { ...base, hardwareAcceleration: 'prefer-software' },
      base,
    ];
    for (const candidate of candidates) {
      if (gen !== this.configGen || this.stopped) return;
      let supported = true;
      try {
        if (typeof VideoDecoder.isConfigSupported === 'function') {
          const support = await VideoDecoder.isConfigSupported(candidate);
          supported = support.supported === true;
        }
      } catch {
        supported = false;
      }
      if (!supported || gen !== this.configGen || this.stopped) continue;
      const decoder = await this.tryConfigure(candidate, gen);
      if (gen !== this.configGen || this.stopped) {
        try { decoder?.close(); } catch { /* 已关闭 */ }
        return;
      }
      if (decoder) {
        this.configuring = false;
        this.decoder = decoder;
        // 异步探测期间到达的关键帧可能已被丢弃，配置完成后主动要一帧关键帧让画面尽快出来
        this.requestKeyFrame();
        return;
      }
    }
    if (gen !== this.configGen || this.stopped) return;
    this.configuring = false;
    this.fail(`当前环境不支持该视频编码（${codec}）`);
  }

  /** 尝试配置某个候选；配置阶段同步抛错或异步 error 回调都视为该候选不可用，交给下一种配置。 */
  private tryConfigure(candidate: VideoDecoderConfig, gen: number): Promise<null | VideoDecoder> {
    return new Promise((resolve) => {
      let settled = false;
      let decoder: null | VideoDecoder = null;
      const finish = (value: null | VideoDecoder) => {
        if (settled) return;
        settled = true;
        resolve(value);
      };
      try {
        decoder = new VideoDecoder({
          output: (frame) => {
            if (gen === this.configGen) this.onFrame(frame);
            else frame.close();
          },
          error: (err) => {
            if (gen !== this.configGen) {
              finish(null);
              return;
            }
            if (!settled) {
              // 还在探测配置阶段：该候选不可用，换下一种（硬件/软件）配置
              try { decoder?.close(); } catch { /* 已关闭 */ }
              finish(null);
              return;
            }
            this.configuring = false;
            this.fail(`解码失败：${err.message}`);
          },
        });
        decoder.configure(candidate);
      } catch {
        try { decoder?.close(); } catch { /* 已关闭 */ }
        finish(null);
        return;
      }
      // 部分平台硬件解码器 configure 不抛错，稍后通过 error 回调报 Unsupported configuration；留出探测窗口
      setTimeout(() => {
        if (settled) return;
        if (gen !== this.configGen || this.stopped || decoder?.state !== 'configured') {
          try { decoder?.close(); } catch { /* 已关闭 */ }
          finish(null);
          return;
        }
        finish(decoder);
      }, 160);
    });
  }

  private onFrame(frame: VideoFrame): void {
    // 只保留最新一帧，下一个动画帧再画：积压时丢旧帧，延迟不会越攒越大
    this.pending?.close();
    this.pending = frame;
    if (!this.raf) this.raf = requestAnimationFrame(() => this.draw());
  }

  private draw(): void {
    this.raf = 0;
    const f = this.pending;
    this.pending = null;
    if (!f) return;
    const c = this.o.canvas;
    if (c.width !== f.displayWidth || c.height !== f.displayHeight) {
      c.width = f.displayWidth;
      c.height = f.displayHeight;
      this.o.onSize?.(f.displayWidth, f.displayHeight);
    }
    this.frameW = f.displayWidth;
    this.frameH = f.displayHeight;
    c.getContext('2d')?.drawImage(f, 0, 0);
    f.close();
    if (!this.live) {
      this.live = true;
      this.o.onState('live');
    }
    this.frames += 1;
    const now = performance.now();
    if (!this.fpsStart) this.fpsStart = now;
    if (now - this.fpsStart >= 1000) {
      this.o.onFps?.(Math.round((this.frames * 1000) / (now - this.fpsStart)));
      this.frames = 0;
      this.fpsStart = now;
    }
  }

  private teardownDecoder(): void {
    if (this.raf) { cancelAnimationFrame(this.raf); this.raf = 0; }
    this.pending?.close();
    this.pending = null;
    try { if (this.decoder && this.decoder.state !== 'closed') this.decoder.close(); } catch { /* 已关闭 */ }
    this.decoder = null;
    this.live = false;
    this.fpsStart = 0;
    this.frames = 0;
  }

  private fail(message: string): void {
    if (this.stopped) return;
    this.stop();
    this.o.onState('failed', message);
  }

  // ---- 发 ----
  private send(bytes: ArrayBuffer): boolean {
    if (!this.ws || this.ws.readyState !== WebSocket.OPEN) return false;
    this.ws.send(bytes);
    return true;
  }

  requestKeyFrame(): void { this.send(new Uint8Array([4]).buffer); }

  get connected(): boolean { return !!this.ws && this.ws.readyState === WebSocket.OPEN && this.live; }

  /** action: 0 按下 1 抬起 2 移动；x、y 是视频帧坐标 */
  sendTouch(action: 0 | 1 | 2, x: number, y: number): boolean {
    const b = new DataView(new ArrayBuffer(10));
    b.setUint8(0, 1);
    b.setUint8(1, action);
    b.setInt32(2, Math.max(0, Math.min(this.frameW - 1, Math.round(x))));
    b.setInt32(6, Math.max(0, Math.min(this.frameH - 1, Math.round(y))));
    return this.send(b.buffer);
  }

  sendKey(keycode: number): boolean {
    const mk = (action: number) => {
      const b = new DataView(new ArrayBuffer(6));
      b.setUint8(0, 2);
      b.setUint8(1, action);
      b.setInt32(2, keycode);
      return b.buffer;
    };
    return this.send(mk(0)) && this.send(mk(1));
  }

  /** 键盘输入的文字：写设备剪贴板并在当前输入框粘贴（中文、英文、任意字符都可靠，不受设备输入法影响）。单次最多 4096 字节。 */
  sendText(text: string): boolean {
    const bytes = new TextEncoder().encode(text);
    if (bytes.length === 0 || bytes.length > 4096) return false;
    const b = new Uint8Array(6 + bytes.length);
    const dv = new DataView(b.buffer);
    dv.setUint8(0, 5);
    dv.setUint8(1, 1);
    dv.setInt32(2, bytes.length);
    b.set(bytes, 6);
    return this.send(b.buffer);
  }

  /** h、v ∈ [-1, 1] */
  sendScroll(x: number, y: number, h: number, v: number): boolean {
    const b = new DataView(new ArrayBuffer(13));
    const fx = (n: number) => Math.max(-32767, Math.min(32767, Math.round(n * 32767)));
    b.setUint8(0, 3);
    b.setInt32(1, Math.max(0, Math.min(this.frameW - 1, Math.round(x))));
    b.setInt32(5, Math.max(0, Math.min(this.frameH - 1, Math.round(y))));
    b.setInt16(9, fx(h));
    b.setInt16(11, fx(v));
    return this.send(b.buffer);
  }
}

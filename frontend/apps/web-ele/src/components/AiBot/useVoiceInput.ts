import { onBeforeUnmount, ref } from 'vue';

import { transcribeAiAudio } from '#/api/core/ai-bot';

/** 把 Blob 转 base64（不带 data: 前缀） */
export function blobToBase64(blob: Blob): Promise<string> {
  return new Promise((resolve, reject) => {
    const r = new FileReader();
    r.addEventListener('error', () => reject(r.error));
    r.addEventListener('load', () =>
      resolve(String(r.result).split(',')[1] ?? ''),
    );
    r.readAsDataURL(blob);
  });
}

/** 把浏览器录下的音频（webm/opus 等）解码并转成 16kHz 单声道 WAV：后端语音识别/omni 模型都兼容，体积也小。 */
async function toWav(blob: Blob): Promise<{ blob: Blob; mime: string }> {
  try {
    const raw = await blob.arrayBuffer();
    const Ctx = window.AudioContext || (window as any).webkitAudioContext;
    if (!Ctx) return { blob, mime: blob.type || 'audio/webm' };
    const ctx = new Ctx();
    let audio: AudioBuffer;
    try {
      audio = await ctx.decodeAudioData(raw.slice(0));
    } finally {
      void ctx.close();
    }
    const channels = audio.numberOfChannels || 1;
    const len = audio.length;
    const mono = new Float32Array(len);
    for (let c = 0; c < channels; c++) {
      const data = audio.getChannelData(c);
      for (let i = 0; i < len; i++) mono[i]! += data[i]! / channels;
    }
    const targetRate = 16000;
    const ratio = audio.sampleRate / targetRate;
    const outLen = Math.max(1, Math.floor(len / ratio));
    const pcm = new Int16Array(outLen);
    for (let i = 0; i < outLen; i++) {
      const idx = i * ratio;
      const i0 = Math.floor(idx);
      const i1 = Math.min(len - 1, i0 + 1);
      const frac = idx - i0;
      const sample = (mono[i0] ?? 0) * (1 - frac) + (mono[i1] ?? 0) * frac;
      const clipped = Math.max(-1, Math.min(1, sample));
      pcm[i] = clipped < 0 ? clipped * 0x8000 : clipped * 0x7fff;
    }
    const header = new ArrayBuffer(44);
    const view = new DataView(header);
    const writeStr = (off: number, str: string) => {
      for (let i = 0; i < str.length; i++) view.setUint8(off + i, str.charCodeAt(i));
    };
    writeStr(0, 'RIFF');
    view.setUint32(4, 36 + pcm.byteLength, true);
    writeStr(8, 'WAVE');
    writeStr(12, 'fmt ');
    view.setUint32(16, 16, true);
    view.setUint16(20, 1, true);
    view.setUint16(22, 1, true);
    view.setUint32(24, targetRate, true);
    view.setUint32(28, targetRate * 2, true);
    view.setUint16(32, 2, true);
    view.setUint16(34, 16, true);
    writeStr(36, 'data');
    view.setUint32(40, pcm.byteLength, true);
    const wav = new Blob([header, pcm], { type: 'audio/wav' });
    return wav.size > 1000 ? { blob: wav, mime: 'audio/wav' } : { blob, mime: blob.type || 'audio/webm' };
  } catch {
    return { blob, mime: blob.type || 'audio/webm' };
  }
}

/**
 * 语音输入：点一下开始录音，再点一下结束并交给后端识别，识别出的文字通过 onText 放进输入框
 * （由用户确认后再发送，语音不会直接触发任何操作）。最长 60 秒自动结束。
 */
export function useVoiceInput(
  onText: (t: string) => void,
  onError: (kind: 'denied' | 'failed', msg?: string) => void,
) {
  const recording = ref(false);
  const transcribing = ref(false);
  let rec: MediaRecorder | null = null;
  let stream: MediaStream | null = null;
  let timer: ReturnType<typeof setTimeout> | undefined;
  let chunks: Blob[] = [];

  const supported =
    typeof navigator !== 'undefined' &&
    !!navigator.mediaDevices?.getUserMedia &&
    typeof MediaRecorder !== 'undefined';

  function cleanup() {
    clearTimeout(timer);
    stream?.getTracks().forEach((t) => t.stop());
    stream = null;
  }

  async function start() {
    if (recording.value || transcribing.value) return;
    try {
      stream = await navigator.mediaDevices.getUserMedia({ audio: true });
    } catch {
      onError('denied');
      return;
    }
    chunks = [];
    rec = new MediaRecorder(stream);
    rec.ondataavailable = (e) => {
      if (e.data.size > 0) chunks.push(e.data);
    };
    rec.onstop = async () => {
      const mime = rec?.mimeType || 'audio/webm';
      cleanup();
      recording.value = false;
      const blob = new Blob(chunks, { type: mime });
      if (blob.size < 500) return;
      transcribing.value = true;
      try {
        const wav = await toWav(blob);
        const text = await transcribeAiAudio(await blobToBase64(wav.blob), wav.mime);
        if (text) onText(text);
      } catch (error: any) {
        // 业务错误已由请求拦截器弹出；这里只处理本地异常
        if (!error?.response) onError('failed', error?.message);
      } finally {
        transcribing.value = false;
      }
    };
    rec.start();
    recording.value = true;
    timer = setTimeout(() => stop(), 60_000);
  }

  function stop() {
    if (rec && rec.state !== 'inactive') rec.stop();
  }

  function toggle() {
    return recording.value ? stop() : start();
  }

  onBeforeUnmount(() => {
    if (rec && rec.state !== 'inactive') {
      rec.onstop = null;
      rec.stop();
    }
    cleanup();
  });

  return { recording, supported, toggle, transcribing };
}

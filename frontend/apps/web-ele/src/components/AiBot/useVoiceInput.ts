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
        const text = await transcribeAiAudio(await blobToBase64(blob), mime);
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

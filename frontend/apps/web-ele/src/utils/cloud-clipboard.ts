/**
 * 云机文字复制到本机
 *
 * 云机通过主控 WebRtcClient 的 EmitType.cloudClipData 事件回传文字，
 * 单控与群控都需要把它写入本机剪贴板：优先 Clipboard API，
 * 失败时退回 execCommand（必须在用户点击回调里调用）。
 */

/** 自动复制：不需要用户手势，失败不抛错 */
export async function copyTextToLocal(text: string): Promise<boolean> {
  if (!text) return false;
  if (navigator.clipboard?.writeText) {
    try {
      await navigator.clipboard.writeText(text);
      return true;
    } catch {
      // 非安全上下文 / 权限被拒时走兜底
    }
  }
  return legacyCopy(text);
}

/** execCommand 兜底复制，需要用户手势 */
export function legacyCopy(text: string): boolean {
  const previous = document.activeElement;
  const input = document.createElement('textarea');
  input.value = text;
  input.readOnly = true;
  Object.assign(input.style, {
    left: '-9999px',
    opacity: '0',
    position: 'fixed',
    top: '0',
  });

  let copied = false;
  const onCopy = (event: ClipboardEvent) => {
    if (!event.clipboardData) return;
    event.preventDefault();
    event.clipboardData.setData('text/plain', text);
    copied = true;
  };

  document.body.append(input);
  document.addEventListener('copy', onCopy, true);
  try {
    input.focus();
    input.select();
    input.setSelectionRange(0, text.length);
    return document.execCommand('copy') && copied;
  } catch {
    return false;
  } finally {
    document.removeEventListener('copy', onCopy, true);
    input.remove();
    if (previous instanceof HTMLElement && previous.isConnected) {
      previous.focus({ preventScroll: true });
    }
  }
}

/** 从 Content-Disposition 解析文件名（与旧版 axios 下载一致） */
export function parseFilenameFromContentDisposition(
  contentDisposition?: string | null,
): string | undefined {
  if (!contentDisposition) return undefined;
  try {
    const decoded = decodeURI(String(contentDisposition));
    const filenameRegex = /filename[^;=\n]*=((['"]).*?\2|[^;\n]*)/;
    const matches = filenameRegex.exec(decoded);
    const name = matches?.[1]?.replace(/['"]/g, '').trim();
    return name || undefined;
  } catch {
    return undefined;
  }
}

export type BlobDownloadPayload = {
  blob: Blob;
  filename?: string;
};

/**
 * socialClient 文件下载：拦截器返回完整 response（含 data: Blob、headers），
 * 勿直接 new Blob([result])，否则会写成 [object Object]。
 */
export function resolveBlobDownloadResponse(
  result: unknown,
  fallbackFilename?: string,
): BlobDownloadPayload {
  if (result instanceof Blob) {
    return { blob: result, filename: fallbackFilename };
  }

  if (result && typeof result === 'object') {
    const response = result as {
      data?: unknown;
      headers?: Record<string, string>;
    };
    const { data } = response;

    if (data instanceof Blob) {
      const headers = response.headers || {};
      const contentDisposition =
        headers['content-disposition'] || headers['Content-Disposition'] || '';
      const filename =
        parseFilenameFromContentDisposition(contentDisposition) ||
        fallbackFilename;
      return { blob: data, filename };
    }

    if (data instanceof ArrayBuffer) {
      return { blob: new Blob([data]), filename: fallbackFilename };
    }
  }

  throw new Error('Invalid file download response');
}

export function triggerBrowserFileDownload(blob: Blob, filename: string) {
  const a = document.createElement('a');
  a.href = URL.createObjectURL(blob);
  a.download = filename;
  document.body.append(a);
  a.click();
  a.remove();
  URL.revokeObjectURL(a.href);
}

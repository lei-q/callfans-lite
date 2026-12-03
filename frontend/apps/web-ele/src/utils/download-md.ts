export function downloadMd(content: unknown, fileName = '文档.md'): boolean {
  if (content == null || typeof content !== 'string') {
    return false;
  }
  try {
    const blob = new Blob([content], { type: 'text/markdown;charset=utf-8' });
    const downloadUrl = URL.createObjectURL(blob);
    const a = document.createElement('a');
    a.href = downloadUrl;
    a.download = fileName;
    a.style.display = 'none';
    document.body.appendChild(a);
    a.click();
    document.body.removeChild(a);
    URL.revokeObjectURL(downloadUrl);
    return true;
  } catch (err) {
    console.error('Markdown下载失败：', err);
    return false;
  }
}

/**
 * 极简、安全的 Markdown 渲染（模型输出是不可信文本）：先整体 HTML 转义，再只还原
 * **加粗**、`代码`、「- / 1. 」列表和换行。不支持链接/图片/原始 HTML，所以不会注入标签。
 */
export function escapeHtml(s: string): string {
  return s
    .replaceAll('&', '&amp;')
    .replaceAll('<', '&lt;')
    .replaceAll('>', '&gt;')
    .replaceAll('"', '&quot;')
    .replaceAll("'", '&#39;');
}

function inline(s: string): string {
  return s
    .replaceAll(/`([^`\n]+)`/g, '<code>$1</code>')
    .replaceAll(/\*\*([^*\n]+)\*\*/g, '<strong>$1</strong>');
}

export function renderMarkdown(text: string): string {
  const lines = escapeHtml(text.replaceAll('\r\n', '\n')).split('\n');
  const out: string[] = [];
  let list: 'ol' | 'ul' | null = null;
  const close = () => {
    if (list) out.push(`</${list}>`);
    list = null;
  };
  for (const line of lines) {
    const ul = /^ {0,6}[*-] (.*)$/.exec(line);
    const ol = /^ {0,6}\d{1,3}[).] (.*)$/.exec(line);
    const h = /^(#{1,3}) (.*)$/.exec(line.trim());
    const m = ul || ol;
    if (h) {
      close();
      const level = Math.min(5, (h[1]?.length ?? 1) + 2);
      out.push(`<h${level}>${inline(h[2] ?? '')}</h${level}>`);
    } else if (m) {
      const kind = ul ? 'ul' : 'ol';
      if (list !== kind) {
        close();
        out.push(`<${kind}>`);
        list = kind;
      }
      out.push(`<li>${inline(m[1] ?? '')}</li>`);
    } else {
      close();
      out.push(line.trim() ? `<p>${inline(line)}</p>` : '');
    }
  }
  close();
  return out.join('');
}

import { describe, expect, it } from 'vitest';

import { renderMarkdown } from '../markdown';

describe('renderMarkdown', () => {
  it('渲染加粗、代码、列表', () => {
    const h = renderMarkdown('1. **设备 ID 为空**：查 `172.25.58.4`\n- 项目');
    expect(h).toContain(
      '<ol><li><strong>设备 ID 为空</strong>：查 <code>172.25.58.4</code></li></ol>',
    );
    expect(h).toContain('<ul><li>项目</li></ul>');
  });

  it('原始 HTML 一律被转义，不会生成标签', () => {
    const h = renderMarkdown(
      '<img src=x onerror=alert(1)> **a** <script>x</script>',
    );
    expect(h).not.toContain('<img');
    expect(h).not.toContain('<script');
    expect(h).toContain('&lt;img');
  });
});

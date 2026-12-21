import { formatProcessUrl } from '#/utils/asset-url';

const VIDEO_TYPES = new Set(['mp4', 'mov', 'avi', 'wmv', 'flv', 'webm', 'mkv']);

export function isMaterialVideo(fileType?: string) {
  return VIDEO_TYPES.has(fileType?.toLowerCase() ?? '');
}

export function getMaterialVideoCoverUrl(fileUrl?: string, fileType?: string) {
  if (!fileUrl || !['avi', 'wmv'].includes(fileType?.toLowerCase() ?? '')) {
    return '';
  }
  const url = new URL(
    formatProcessUrl(fileUrl) || fileUrl,
    window.location.origin,
  );
  if (
    url.origin !== window.location.origin ||
    !url.pathname.startsWith('/social/oss/view/')
  ) {
    return '';
  }
  url.searchParams.set('preview', 'cover');
  return `${url.pathname}${url.search}`;
}

/** 从 Content-Disposition 解析下载文件名（对齐旧项目素材库下载） */
export function parseMaterialDownloadFilename(
  contentDisposition?: string,
  fallback = 'download.xlsx',
) {
  if (!contentDisposition) return fallback;
  const decoded = decodeURI(contentDisposition);
  const utf8Match = /filename\*=UTF-8''([^;\n]+)/i.exec(decoded);
  if (utf8Match?.[1]) {
    try {
      return decodeURIComponent(utf8Match[1]);
    } catch {
      return utf8Match[1];
    }
  }
  const filenameRegex = /filename[^;=\n]*=((['"]).*?\2|[^;\n]*)/;
  const matches = filenameRegex.exec(decoded);
  return matches?.[1]?.replace(/['"]/g, '') || fallback;
}

/** 按关键词过滤文件夹树 */
export function filterTree(
  nodes: Array<Record<string, any>>,
  searchValue: string,
): Array<Record<string, any>> {
  return nodes
    .map((node) => {
      if (node.children) {
        const filteredChildren = filterTree(node.children, searchValue);
        if (filteredChildren.length) {
          return { ...node, children: filteredChildren };
        }
      }
      if (
        node.folderName &&
        String(node.folderName).toLowerCase().includes(searchValue)
      ) {
        return node;
      }
      return null;
    })
    .filter(Boolean) as Array<Record<string, any>>;
}

/** 根据选中 id 列表从树中收集文件夹节点 */
export function traverseTree(
  nodes: Array<Record<string, any>>,
  folderList: Array<Record<string, any>>,
  selectedId: Array<number | string>,
) {
  nodes.forEach((node) => {
    if (selectedId.includes(node.id)) {
      const folder = { ...node, name: node.folderName };
      delete folder.children;
      folderList.push(folder);
    }
    if (node.children && node.children.length > 0) {
      traverseTree(node.children, folderList, selectedId);
    }
  });
}

import { router } from '#/router';

export function openViewFilePage(fileUrl: string) {
  const url = fileUrl?.trim();
  if (!url) return;
  const { href } = router.resolve({
    name: 'ViewFile',
    query: { fileUrl: url },
  });
  window.open(href, '_blank');
}

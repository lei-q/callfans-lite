import { describe, expect, it } from 'vitest';

import { extractCloudPreviews } from '#/utils/cloud-preview';

describe('extractCloudPreviews', () => {
  it('解析 social 响应的 data.previews', () => {
    const previews = extractCloudPreviews({
      code: 200,
      data: {
        previews: [
          {
            deviceId: '1002',
            phoneCode: 'P2',
            previewUrl: 'https://preview.example.com/p2.png',
          },
        ],
      },
      msg: 'ok',
    });

    expect(previews).toEqual([
      {
        deviceId: '1002',
        phoneCode: 'P2',
        previewUrl: 'https://preview.example.com/p2.png',
      },
    ]);
  });

  it('兼容顶层 previews，并过滤缺少地址的项', () => {
    const previews = extractCloudPreviews({
      previews: [
        { deviceId: '1002', previewUrl: 'https://preview.example.com/p2.png' },
        { deviceId: '1003', previewUrl: '   ' },
        { deviceId: '1004' },
      ],
    });

    expect(previews).toEqual([
      {
        deviceId: '1002',
        phoneCode: undefined,
        previewUrl: 'https://preview.example.com/p2.png',
      },
    ]);
  });

  it('非对象返回空数组', () => {
    expect(extractCloudPreviews(null)).toEqual([]);
    expect(extractCloudPreviews('x')).toEqual([]);
  });
});

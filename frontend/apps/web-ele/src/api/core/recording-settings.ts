import { createBackendClient } from '#/api/request';

/**
 * 任务录屏设置（Lite 本机后端 /lite/recording-settings）。
 * 保存到 ~/.callfans/config/recording.json，立即生效、不需要重启。
 */
const client = createBackendClient('/lite/recording-settings');

export interface RecordingSettings {
  /** 是否自动录屏 */
  enabled: boolean;
  /** 保留天数（1~365），到期自动删除录像与记录 */
  retentionDays: number;
  /** 码率 bps（200000 ~ 20000000） */
  bitrate: number;
  /** 单段时长秒（30~180，screenrecord 上限 180） */
  segmentSeconds: number;
  /** 单个任务最多分段数（1~200） */
  maxParts: number;
}

const unwrap = (r: any) => r?.data ?? r;

export async function getRecordingSettings(): Promise<RecordingSettings> {
  return unwrap(await client.get(''));
}

export async function saveRecordingSettings(
  body: RecordingSettings,
): Promise<RecordingSettings> {
  return unwrap(await client.put('', body));
}


const DEFAULT_FIELD_WIDTH: Record<string, number> = {
  remark: 150,
  clickRate: 100,
  likeAndCollect: 100,
  avgWatchDuration: 100,
  deviceIp:120,
  publishTime: 160,
  updateTime:160,
  publishDate: 160,
  releaseTime: 160,
  releaseDate: 160,
  // 新数据源补充：标题/描述类需要更宽，数值类保持紧凑
  title: 260,
  content: 260,
  workUrl: 240,
  sourceHomepage: 140,
  nickName: 130,
  accountId: 150,
  suiteName: 140,
  workType: 100,
  workTag: 120,
  deviceNum: 130,
  groupNum: 90,
  totalPosts: 100,
  followers: 100,
  fans: 100,
  exposures: 100,
  views: 100,
  likes: 90,
  comments: 90,
  collects: 90,
  shares: 90,
  fansIncrements: 100,
  followersGained: 110,
  interactions: 110,
  interactionRate: 110,
  completionRate: 110,
  completeRate: 110,
  weightScore: 110,
};

const columnTypeWidth: Record<string, number> = {
  number: 80,
  date: 150,
};

export type BackendCategoryData = {
  sort?: number;
  field?: string;
  fieldData?: Array<{
    id?: string;
    name?: string;
    point?: string;
    isDisplay?: string;
    columnType?: string;
    ellipsis?: string;
    isSort?: string;
  }>;
};

export type TransformedField = {
  id?: string;
  label: string;
  key: string;
  checked: boolean;
  width: number;
  columnType?: string;
  ellipsis: boolean;
  isSort: boolean;
};

export type TransformedCategory = {
  category: string;
  categoryKey: string;
  fields: TransformedField[];
};

export function transformBackendConfig(
  backendConfig: Record<string, BackendCategoryData> | null | undefined,
): TransformedCategory[] {
  if (!backendConfig) return [];

  const sortedEntries = Object.entries(backendConfig)
    .filter(([, categoryData]) => categoryData && categoryData.fieldData)
    .sort(([, a], [, b]) => {
      const sortA = a.sort ?? 0;
      const sortB = b.sort ?? 0;
      return sortA - sortB;
    });

  const result: TransformedCategory[] = [];

  sortedEntries.forEach(([key, categoryData]) => {
    const fields: TransformedField[] = (categoryData.fieldData || []).map((field) => ({
      id: field.id,
      label: field.name || '',
      key: field.point || '',
      checked: field.isDisplay === 'TRUE',
      width:
        DEFAULT_FIELD_WIDTH[field.point || ''] ||
        columnTypeWidth[field.columnType || ''] ||
        100,
      columnType: field.columnType,
      ellipsis: !!(field.ellipsis === 'TRUE'),
      isSort: field.isSort === 'true',
    }));

    result.push({
      category: categoryData.field || '',
      categoryKey: key,
      fields,
    });
  });

  return result;
}

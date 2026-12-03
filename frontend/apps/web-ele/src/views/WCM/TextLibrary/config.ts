import { $t } from '@vben/locales';

export type TableColumn = {
  align?: 'center' | 'left' | 'right';
  className?: string;
  dataIndex: string;
  fixed?: 'left' | 'right';
  labelClassName?: string;
  minWidth?: number;
  slot?: string;
  sortable?: boolean | string;
  title: string;
  width?: number;
};

const COL_CENTER = {
  align: 'center' as const,
  className: 'text-library-cell-center',
  labelClassName: 'text-library-cell-center',
};

export function getColumnsTable(): TableColumn[] {
  return [
    {
      title: $t('textLibrary.directionSetting'),
      dataIndex: 'themeSettings',
      width: 100,
      fixed: 'left',
      slot: 'themeSettings',
      ...COL_CENTER,
    },
    {
      title: $t('textLibrary.customGroup'),
      dataIndex: 'suiteName',
      minWidth: 120,
      slot: 'suiteName',
      ...COL_CENTER,
    },
    {
      title: $t('textLibrary.topic'),
      dataIndex: 'topic',
      minWidth: 120,
      slot: 'topic',
      ...COL_CENTER,
    },
    {
      title: $t('textLibrary.publishCopy'),
      dataIndex: 'textTitle',
      minWidth: 140,
      slot: 'textTitle',
      ...COL_CENTER,
    },
    {
      title: $t('textLibrary.tag'),
      dataIndex: 'hashTags',
      minWidth: 120,
      slot: 'hashTags',
      ...COL_CENTER,
    },
    {
      title: $t('textLibrary.mainTextRef'),
      dataIndex: 'mainTextRef',
      minWidth: 140,
      slot: 'mainTextRef',
      ...COL_CENTER,
    },
    {
      title: $t('textLibrary.mainText'),
      dataIndex: 'mainText',
      minWidth: 140,
      slot: 'mainText',
      ...COL_CENTER,
    },
    {
      title: $t('textLibrary.keyword'),
      dataIndex: 'keyWords',
      minWidth: 120,
      slot: 'keyWords',
      ...COL_CENTER,
    },
    {
      title: $t('textLibrary.coverText'),
      dataIndex: 'coverText',
      minWidth: 120,
      slot: 'coverText',
      ...COL_CENTER,
    },
    {
      title: $t('textLibrary.generationDate'),
      dataIndex: 'generationTime',
      width: 160,
      sortable: 'custom',
      ...COL_CENTER,
    },
    {
      title: $t('textLibrary.execState'),
      dataIndex: 'execState',
      width: 100,
      slot: 'execState',
      ...COL_CENTER,
      className: 'text-library-exec-state-col text-library-cell-center',
      labelClassName: 'text-library-exec-state-col text-library-cell-center',
    },
    {
      title: $t('common.status'),
      dataIndex: 'state',
      width: 100,
      slot: 'state',
      ...COL_CENTER,
      className: 'text-library-state-col text-library-cell-center',
      labelClassName: 'text-library-state-col text-library-cell-center',
    },
    {
      title: $t('textLibrary.relatedInfo'),
      dataIndex: 'taskRef',
      width: 160,
      slot: 'taskRef',
      ...COL_CENTER,
    },
  ];
}

export const EDITABLE_LIST = [
  'suiteName',
  'topic',
  'textTitle',
  'hashTags',
  'mainTextRef',
  'mainText',
  'keyWords',
  'coverText',
] as const;

export function fieldPropToColumn(prop: string) {
  return prop === 'textTitle' ? 'title' : prop;
}

export function columnToFieldProp(column: string) {
  return column === 'title' ? 'textTitle' : column;
}

/** 与新增行、旧项目默认 columnState 一致 */
export const DEFAULT_COLUMN_STATE: Record<string, string> = {
  title: 'ENABLE',
  topic: 'ENABLE',
  hashTags: 'ENABLE',
  keyWords: 'ENABLE',
  mainText: 'ENABLE',
  coverText: 'ENABLE',
  mainTextRef: 'ENABLE',
};

export function parseColumnState(raw: unknown): Record<string, any> {
  if (!raw) return {};
  if (typeof raw === 'string') {
    try {
      const parsed = JSON.parse(raw);
      return typeof parsed === 'object' && parsed ? { ...parsed } : {};
    } catch {
      return {};
    }
  }
  if (typeof raw === 'object') {
    return { ...(raw as Record<string, any>) };
  }
  return {};
}

export function normalizeTextLibraryRow(row: Record<string, any>) {
  row.columnState = parseColumnState(row.columnState);
  return row;
}

/** 发布文案等：columnState 可能用 title 或 textTitle，写入时双写 */
export function applyColumnStateChange(
  columnState: Record<string, any>,
  column: string,
  type: string,
) {
  const next = { ...columnState, [column]: type };
  if (column === 'title') next.textTitle = type;
  if (column === 'textTitle') next.title = type;
  return next;
}

/** 可编辑列展示值（textTitle 列数据在 record.textTitle，fieldProp 为 title） */
export function getEditableRowValue(
  record: Record<string, any>,
  fieldProp: string,
) {
  if (fieldProp === 'title') {
    return record.textTitle ?? record.title;
  }
  return record[fieldProp];
}

/** 读取 columnState 中某列状态（兼容 title / textTitle 等不同 key） */
export function getColumnStateValue(
  columnState: Record<string, any> | null | undefined,
  column: string,
) {
  if (!columnState || typeof columnState !== 'object' || !column) return undefined;
  if (columnState[column] != null) return columnState[column];
  const alt = columnToFieldProp(column);
  if (alt !== column && columnState[alt] != null) return columnState[alt];
  const alt2 = fieldPropToColumn(column);
  if (alt2 !== column && columnState[alt2] != null) return columnState[alt2];
  return undefined;
}

export function isColumnFieldDisabled(
  columnState: Record<string, any> | null | undefined,
  column: string,
) {
  return getColumnStateValue(columnState, column) === 'DISABLED';
}

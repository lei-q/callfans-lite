import { nextTick, ref, watch, type Ref } from 'vue';

/** 行主键是否在选中列表中（number / string 主键兼容） */
export function isRowKeySelected(
  selected: Array<number | string>,
  rowId: unknown,
): boolean {
  return rowId != null && selected.some((key) => key == rowId);
}

type RowRecord = Record<string, any>;

export function useElTableSelectionSync(options: {
  tableRef: Ref<{ clearSelection: () => void; toggleRowSelection: (row: RowRecord, selected?: boolean) => void } | undefined>;
  selectedRowKeys: () => Array<number | string>;
  tableData: () => RowRecord[];
  getRowId: (row: RowRecord) => number | string | null | undefined;
  onClearSelected: () => void;
  pagination?: () => { current: number; pageSize: number };
}) {
  const syncingSelection = ref(false);

  function syncTableSelection() {
    const table = options.tableRef.value;
    if (!table) return;

    syncingSelection.value = true;
    table.clearSelection();

    const selected = options.selectedRowKeys();
    if (selected.length) {
      for (const row of options.tableData()) {
        const id = options.getRowId(row);
        if (isRowKeySelected(selected, id)) {
          table.toggleRowSelection(row, true);
        }
      }
    }

    nextTick(() => {
      syncingSelection.value = false;
    });
  }

  watch(options.selectedRowKeys, () => nextTick(syncTableSelection), { deep: true });
  watch(options.tableData, () => nextTick(syncTableSelection));

  if (options.pagination) {
    watch(
      () => {
        const { current, pageSize } = options.pagination!();
        return [current, pageSize] as const;
      },
      (next, prev) => {
        if (!prev || (next[0] === prev[0] && next[1] === prev[1])) return;
        options.onClearSelected();
        nextTick(() => options.tableRef.value?.clearSelection());
      },
    );
  }

  function guardSelectionChange<T>(handler: () => T): T | undefined {
    if (syncingSelection.value) return;
    return handler();
  }

  return { syncingSelection, syncTableSelection, guardSelectionChange };
}

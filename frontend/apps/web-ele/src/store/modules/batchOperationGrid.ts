import { defineStore } from 'pinia';
export type BatchOperationGridCell = {
  accountIndex: number;
  fieldProp: string;
  rowIndex: number;
};

export const useBatchOperationGridStore = defineStore('batchOperationGrid', {
  state: () => ({
    selectedGridCells: [] as BatchOperationGridCell[],
  }),
  actions: {
    setSelectedGridCells(cells: BatchOperationGridCell[]) {
      this.selectedGridCells = cells;
    },
    clearSelectedGridCells() {
      this.selectedGridCells = [];
    },
  },
});

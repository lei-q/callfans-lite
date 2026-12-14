import type { InjectionKey, Ref } from 'vue';
import { ref } from 'vue';

/**
 * 每个合规表单拥有独立的抽屉状态，避免多个页面/表单之间互相影响。
 */
export interface ComplianceDrawerState {
  /** 当前表单唯一的 teleport 容器 id */
  slotId: string;
  open: Ref<boolean>;
  dismissed: Ref<boolean>;
  riskCount: Ref<number>;
  openDrawer: () => void;
  closeDrawer: () => void;
  setRiskCount: (id: symbol, count: number) => void;
  removeField: (id: symbol) => void;
}

export const complianceDrawerKey: InjectionKey<ComplianceDrawerState | null> =
  Symbol('complianceDrawer');

let drawerSeq = 0;

export function createComplianceDrawer(): ComplianceDrawerState {
  const open = ref(false);
  const dismissed = ref(false);
  const riskCount = ref(0);
  const riskCounts = new Map<symbol, number>();
  const slotId = `compliance-drawer-slot-${++drawerSeq}`;

  function refreshRiskCount() {
    riskCount.value = [...riskCounts.values()].reduce(
      (sum, count) => sum + count,
      0,
    );
  }

  return {
    slotId,
    open,
    dismissed,
    riskCount,
    openDrawer() {
      open.value = true;
      dismissed.value = false;
    },
    closeDrawer() {
      open.value = false;
      dismissed.value = true;
    },
    setRiskCount(id, count) {
      riskCounts.set(id, count);
      refreshRiskCount();
    },
    removeField(id) {
      riskCounts.delete(id);
      refreshRiskCount();
    },
  };
}
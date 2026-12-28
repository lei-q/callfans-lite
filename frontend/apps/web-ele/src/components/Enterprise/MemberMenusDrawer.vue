<script setup lang="ts">
import type {
  CatalogPermission,
  EnterpriseMember,
  MemberMenuCatalogResult,
} from '#/api/core/enterprise-member-menus';

import type { UnknownSection } from './member-menu-utils';

import { computed, h, ref, watch } from 'vue';

import { $t } from '@vben/locales';

import { ElMessage, ElMessageBox } from 'element-plus';

import {
  enterpriseMemberMenuError,
  getEnterpriseMemberCatalogApi,
  getEnterpriseMemberPermissionsApi,
  getEnterpriseMembersApi,
  saveEnterpriseMemberPermissionsApi,
} from '#/api/core/enterprise-member-menus';

import MemberMenuTreeNode from './MemberMenuTreeNode.vue';
import { buildCatalogView, riskType, sameCodeSets } from './member-menu-utils';

const props = defineProps<{ modelValue: boolean }>();
const emit = defineEmits<{ 'update:modelValue': [value: boolean] }>();

const members = ref<EnterpriseMember[]>([]);
const memberKeyword = ref('');
const membersLoading = ref(false);
const membersError = ref('');

const catalog = ref<MemberMenuCatalogResult | null>(null);
const catalogLoading = ref(false);
const catalogError = ref('');

const selectedMember = ref<EnterpriseMember | null>(null);
const selectedSet = ref<Set<string>>(new Set());
const initialSet = ref<Set<string>>(new Set());
const permsLoading = ref(false);
const permsError = ref('');
const saving = ref(false);
const saveError = ref('');

let loadSeq = 0;

const catalogView = computed(() => buildCatalogView(catalog.value));
const filteredMembers = computed(() => {
  const kw = memberKeyword.value.trim().toLowerCase();
  if (!kw) return members.value;
  return members.value.filter((m) =>
    [m.username, m.displayName, m.email, m.memberRef]
      .filter(Boolean)
      .some((v) => String(v).toLowerCase().includes(kw)),
  );
});
const dirty = computed(() => !sameCodeSets(selectedSet.value, initialSet.value));
const nonCatalogSelected = computed(() =>
  [...selectedSet.value].filter(
    (code) => !catalogView.value.catalogCodes.has(code),
  ),
);
const hasCatalogContent = computed(
  () =>
    catalogView.value.appSections.length > 0 ||
    catalogView.value.unknownSections.length > 0,
);

function resetState() {
  members.value = [];
  memberKeyword.value = '';
  membersError.value = '';
  catalog.value = null;
  catalogError.value = '';
  selectedMember.value = null;
  selectedSet.value = new Set();
  initialSet.value = new Set();
  permsError.value = '';
  saveError.value = '';
}

async function loadMembers() {
  membersLoading.value = true;
  membersError.value = '';
  try {
    const r = await getEnterpriseMembersApi();
    members.value = Array.isArray(r?.members) ? r.members : [];
    if (selectedMember.value) {
      const refreshed = members.value.find(
        (m) => m.memberRef === selectedMember.value?.memberRef,
      );
      selectedMember.value = refreshed || null;
    }
    if (!selectedMember.value) {
      const first = members.value.find((m) => m.active);
      if (first) await selectMember(first, true);
    }
  } catch (e) {
    membersError.value = enterpriseMemberMenuError(
      e,
      $t('memberMenus.loadMembersFailed'),
    );
  } finally {
    membersLoading.value = false;
  }
}

async function loadCatalog() {
  catalogLoading.value = true;
  catalogError.value = '';
  try {
    catalog.value = await getEnterpriseMemberCatalogApi();
  } catch (e) {
    catalogError.value = enterpriseMemberMenuError(
      e,
      $t('memberMenus.loadCatalogFailed'),
    );
  } finally {
    catalogLoading.value = false;
  }
}

async function loadMemberPermissions(member: EnterpriseMember) {
  const seq = ++loadSeq;
  permsLoading.value = true;
  permsError.value = '';
  saveError.value = '';
  selectedSet.value = new Set();
  initialSet.value = new Set();
  try {
    const r = await getEnterpriseMemberPermissionsApi(member.memberRef);
    if (seq !== loadSeq) return;
    const selected = Array.isArray(r?.selected)
      ? r.selected.filter((c): c is string => typeof c === 'string')
      : [];
    selectedSet.value = new Set(selected);
    initialSet.value = new Set(selected);
  } catch (e) {
    if (seq !== loadSeq) return;
    permsError.value = enterpriseMemberMenuError(
      e,
      $t('memberMenus.loadPermissionsFailed'),
    );
  } finally {
    if (seq === loadSeq) permsLoading.value = false;
  }
}

async function selectMember(member: EnterpriseMember, skipConfirm = false) {
  if (!member.active) return;
  if (selectedMember.value?.memberRef === member.memberRef) return;
  if (!skipConfirm && dirty.value) {
    try {
      await ElMessageBox.confirm(
        $t('memberMenus.unsavedSwitchMessage'),
        $t('memberMenus.unsavedSwitchTitle'),
        {
          confirmButtonText: $t('memberMenus.discard'),
          cancelButtonText: $t('memberMenus.cancel'),
          type: 'warning',
        },
      );
    } catch {
      return;
    }
  }
  selectedMember.value = member;
  await loadMemberPermissions(member);
}

function toggleCodes(codes: string[], checked: boolean) {
  const next = new Set(selectedSet.value);
  for (const code of codes) {
    if (checked) next.add(code);
    else next.delete(code);
  }
  selectedSet.value = next;
}

function toggleSingle(perm: CatalogPermission, checked: boolean) {
  toggleCodes([perm.code], checked);
}

function appLabel(appId: string) {
  if (appId === '4') return $t('memberMenus.appSocial');
  if (appId === '15') return 'Platform';
  return appId
    ? $t('memberMenus.appOther', { appId })
    : $t('memberMenus.sectionOther');
}

function unknownLabel(section: UnknownSection) {
  const app =
    section.appName ||
    (section.appId ? appLabel(section.appId) : $t('memberMenus.sectionOther'));
  const group =
    section.groupLabel ||
    section.groupName ||
    $t('memberMenus.sectionOther');
  return app && app !== group ? `${app} / ${group}` : group;
}

function onDrawerModelValue(value: boolean) {
  emit('update:modelValue', value);
}

function onToggleSingle(perm: CatalogPermission, value: unknown) {
  toggleSingle(perm, Boolean(value));
}

function onToggleCode(code: string, value: unknown) {
  toggleCodes([code], Boolean(value));
}

function labelForCode(code: string) {
  return catalogView.value.permissionByCode.get(code)?.description || code;
}

function summarize(codes: string[]) {
  const labels = codes.map(labelForCode);
  const shown = labels.slice(0, 4).join('、');
  return labels.length > 4
    ? `${shown}… ${$t('memberMenus.confirmSummaryMore', { count: labels.length })}`
    : shown;
}

async function handleSave() {
  const member = selectedMember.value;
  if (
    !member ||
    saving.value ||
    permsLoading.value ||
    permsError.value ||
    catalogLoading.value ||
    catalogError.value
  ) return;
  const current = selectedSet.value;
  const initial = initialSet.value;
  const added = [...current].filter((c) => !initial.has(c));
  const removed = [...initial].filter((c) => !current.has(c));
  const highRisk = added.filter(
    (c) => catalogView.value.permissionByCode.get(c)?.risk === '高',
  );
  const clear = current.size === 0;
  const isSelf = !!member.isSelf;

  const lines: string[] = [];
  if (added.length > 0) {
    lines.push(
      $t('memberMenus.confirmSummaryAdded', {
        count: added.length,
        items: summarize(added),
      }),
    );
  }
  if (removed.length > 0) {
    lines.push(
      $t('memberMenus.confirmSummaryRemoved', {
        count: removed.length,
        items: summarize(removed),
      }),
    );
  }
  if (added.length > 0 || removed.length > 0) lines.push('');
  lines.push($t('memberMenus.confirmNote'));
  if (highRisk.length > 0) {
    lines.push($t('memberMenus.confirmHighRisk', { items: summarize(highRisk) }));
  }
  if (isSelf) lines.push($t('memberMenus.confirmSelf'));
  if (clear) lines.push($t('memberMenus.confirmClear'));

  try {
    await ElMessageBox.confirm(
      h(
        'div',
        {
          style:
            'white-space: pre-line; line-height: 1.7; max-height: 50vh; overflow-y: auto;',
        },
        lines.join('\n'),
      ),
      $t('memberMenus.confirmTitle'),
      {
        cancelButtonText: $t('memberMenus.cancel'),
        confirmButtonText: $t('memberMenus.confirmSave'),
        type: highRisk.length > 0 || clear || isSelf ? 'warning' : 'info',
      },
    );
  } catch {
    return;
  }

  if (isSelf || clear) {
    try {
      await ElMessageBox.confirm(
        $t('memberMenus.confirmAgainMessage'),
        $t('memberMenus.confirmAgainTitle'),
        {
          cancelButtonText: $t('memberMenus.cancel'),
          confirmButtonText: $t('memberMenus.confirmAgainButton'),
          type: 'warning',
        },
      );
    } catch {
      return;
    }
  }

  saving.value = true;
  saveError.value = '';
  try {
    const res = await saveEnterpriseMemberPermissionsApi(member.memberRef, {
      email: member.email || undefined,
      permissions: [...current],
      username: member.username || undefined,
    });
    const next = new Set(
      Array.isArray(res?.selected) ? res.selected : [...current],
    );
    selectedSet.value = next;
    initialSet.value = new Set(next);
    ElMessage.success($t('memberMenus.saved'));
  } catch (e) {
    saveError.value = enterpriseMemberMenuError(e, $t('memberMenus.saveFailed'));
    ElMessage.error(saveError.value);
  } finally {
    saving.value = false;
  }
}

async function requestClose() {
  if (dirty.value) {
    try {
      await ElMessageBox.confirm(
        $t('memberMenus.unsavedCloseMessage'),
        $t('memberMenus.unsavedCloseTitle'),
        {
          confirmButtonText: $t('memberMenus.discard'),
          cancelButtonText: $t('memberMenus.cancel'),
          type: 'warning',
        },
      );
    } catch {
      return;
    }
  }
  emit('update:modelValue', false);
}

async function handleBeforeClose(done: () => void) {
  if (dirty.value) {
    try {
      await ElMessageBox.confirm(
        $t('memberMenus.unsavedCloseMessage'),
        $t('memberMenus.unsavedCloseTitle'),
        {
          confirmButtonText: $t('memberMenus.discard'),
          cancelButtonText: $t('memberMenus.cancel'),
          type: 'warning',
        },
      );
    } catch {
      return;
    }
  }
  done();
}

watch(
  () => props.modelValue,
  (open) => {
    if (!open) {
      loadSeq++;
      resetState();
      return;
    }
    resetState();
    void Promise.allSettled([loadMembers(), loadCatalog()]);
  },
);
</script>

<template>
  <el-drawer
    :append-to-body="false"
    :before-close="handleBeforeClose"
    :close-on-click-modal="false"
    :model-value="modelValue"
    :with-header="false"
    class="member-menus-drawer"
    size="100%"
    @update:model-value="onDrawerModelValue"
  >
    <div class="mm-drawer">
      <header class="mm-header">
        <div class="mm-header__text">
          <h2>{{ $t('memberMenus.title') }}</h2>
          <p>{{ $t('memberMenus.subtitle') }}</p>
        </div>
        <el-button text @click="requestClose">
          {{ $t('memberMenus.close') }}
        </el-button>
      </header>

      <div class="mm-body">
        <aside class="mm-sidebar">
          <div class="mm-sidebar__title">{{ $t('memberMenus.members') }}</div>
          <el-input
            v-model="memberKeyword"
            class="mm-search"
            clearable
            :placeholder="$t('memberMenus.searchPlaceholder')"
          />
          <div class="mm-member-list">
            <div v-if="membersLoading" class="mm-state">
              {{ $t('memberMenus.loading') }}
            </div>
            <div v-else-if="membersError" class="mm-state mm-state--error">
              <span>{{ membersError }}</span>
              <el-button link type="primary" @click="loadMembers">
                {{ $t('memberMenus.retry') }}
              </el-button>
            </div>
            <div v-else-if="filteredMembers.length === 0" class="mm-state">
              {{
                members.length === 0
                  ? $t('memberMenus.noMembers')
                  : $t('memberMenus.noMatchingMembers')
              }}
            </div>
            <template v-else>
              <button
                v-for="member in filteredMembers"
                :key="member.memberRef"
                :class="[
                  'mm-member',
                  {
                    'is-active':
                      selectedMember?.memberRef === member.memberRef,
                    'is-disabled': !member.active,
                  },
                ]"
                :disabled="!member.active"
                type="button"
                @click="selectMember(member)"
              >
                <div class="mm-member__main">
                  <span class="mm-member__name">
                    {{
                      member.displayName ||
                      member.username ||
                      member.email ||
                      member.memberRef
                    }}
                  </span>
                  <el-tag v-if="member.isSelf" size="small" type="success">
                    {{ $t('memberMenus.selfTag') }}
                  </el-tag>
                  <el-tag v-if="!member.active" size="small" type="info">
                    {{ $t('memberMenus.disabledTag') }}
                  </el-tag>
                </div>
                <div class="mm-member__sub">
                  {{ [member.username, member.email].filter(Boolean).join(' · ') || member.memberRef }}
                </div>
              </button>
            </template>
          </div>
        </aside>

        <main class="mm-main">
          <div v-if="!selectedMember" class="mm-empty">
            <div class="mm-empty__title">{{ $t('memberMenus.emptyMemberTitle') }}</div>
            <div class="mm-empty__desc">{{ $t('memberMenus.emptyMemberDesc') }}</div>
          </div>
          <template v-else>
            <div class="mm-main__head">
              <div>
                <div class="mm-main__member">
                  {{
                    selectedMember.displayName ||
                    selectedMember.username ||
                    selectedMember.email ||
                    selectedMember.memberRef
                  }}
                </div>
                <div class="mm-main__note">{{ $t('memberMenus.permissionsNote') }}</div>
              </div>
              <el-button
                :disabled="
                  !dirty ||
                  saving ||
                  permsLoading ||
                  !!permsError ||
                  catalogLoading ||
                  !!catalogError
                "
                :loading="saving"
                type="primary"
                @click="handleSave"
              >
                {{ saving ? $t('memberMenus.saving') : $t('memberMenus.save') }}
              </el-button>
            </div>

            <el-alert
              v-if="saveError"
              class="mm-alert"
              :closable="false"
              :title="saveError"
              type="error"
              show-icon
            />

            <div v-if="permsLoading" class="mm-state mm-state--center">
              {{ $t('memberMenus.loading') }}
            </div>
            <div v-else-if="permsError" class="mm-state mm-state--center mm-state--error">
              <span>{{ permsError }}</span>
              <el-button link type="primary" @click="loadMemberPermissions(selectedMember)">
                {{ $t('memberMenus.retry') }}
              </el-button>
            </div>
            <div v-else-if="catalogLoading" class="mm-state mm-state--center">
              {{ $t('memberMenus.loading') }}
            </div>
            <div v-else-if="catalogError" class="mm-state mm-state--center mm-state--error">
              <span>{{ catalogError }}</span>
              <el-button link type="primary" @click="loadCatalog">
                {{ $t('memberMenus.retry') }}
              </el-button>
            </div>
            <div v-else class="mm-catalog">
              <div v-if="!hasCatalogContent && nonCatalogSelected.length === 0" class="mm-empty">
                <div class="mm-empty__desc">{{ $t('memberMenus.emptyCatalog') }}</div>
              </div>

              <section
                v-for="section in catalogView.appSections"
                :key="`app-${section.appId}`"
                class="mm-section"
              >
                <div class="mm-section__title">
                  {{ appLabel(section.appId) }}
                </div>
                <div class="mm-section__body">
                  <MemberMenuTreeNode
                    v-for="root in section.roots"
                    :key="root.key"
                    :node="root"
                    :selected="selectedSet"
                    @toggle="toggleCodes"
                  />
                </div>
              </section>

              <section
                v-for="section in catalogView.unknownSections"
                :key="section.key"
                class="mm-section"
              >
                <div class="mm-section__title">{{ unknownLabel(section) }}</div>
                <div class="mm-section__body">
                  <div
                    v-for="perm in section.items"
                    :key="perm.code"
                    class="mm-perm-row"
                  >
                    <el-checkbox
                      :model-value="selectedSet.has(perm.code)"
                      @change="onToggleSingle(perm, $event)"
                    />
                    <div class="mm-perm-row__body">
                      <div class="mm-perm-row__title">
                        <code>{{ perm.code }}</code>
                        <el-tag
                          v-if="perm.risk"
                          size="small"
                          :type="riskType(perm.risk)"
                          effect="plain"
                        >
                          {{ perm.risk }}
                        </el-tag>
                      </div>
                      <div v-if="perm.description" class="mm-perm-row__desc">
                        {{ perm.description }}
                      </div>
                    </div>
                  </div>
                </div>
              </section>

              <section
                v-if="nonCatalogSelected.length > 0"
                class="mm-section"
              >
                <div class="mm-section__title">
                  {{ $t('memberMenus.extraSelected') }}
                </div>
                <div class="mm-section__body">
                  <div
                    v-for="code in nonCatalogSelected"
                    :key="code"
                    class="mm-perm-row"
                  >
                    <el-checkbox
                      :model-value="selectedSet.has(code)"
                      @change="onToggleCode(code, $event)"
                    />
                    <div class="mm-perm-row__body">
                      <div class="mm-perm-row__title">
                        <code>{{ code }}</code>
                      </div>
                    </div>
                  </div>
                </div>
              </section>
            </div>
          </template>
        </main>
      </div>
    </div>
  </el-drawer>
</template>

<style scoped>
.member-menus-drawer :deep(.el-drawer__body) {
  padding: 0;
}

.mm-drawer {
  display: flex;
  flex-direction: column;
  width: 100%;
  height: 100%;
  background: var(--el-bg-color-page, #f5f7fa);
  color: var(--el-text-color-primary);
}

.mm-header {
  display: flex;
  align-items: center;
  justify-content: space-between;
  padding: 14px 20px;
  background: var(--el-bg-color, #ffffff);
  border-bottom: 1px solid var(--el-border-color-lighter);
}

.mm-header__text h2 {
  margin: 0;
  font-size: 17px;
  font-weight: 600;
}

.mm-header__text p {
  margin: 4px 0 0;
  font-size: 12px;
  color: var(--el-text-color-secondary);
}

.mm-body {
  display: flex;
  flex: 1;
  min-height: 0;
}

.mm-sidebar {
  display: flex;
  flex-direction: column;
  width: 300px;
  padding: 14px 12px;
  background: var(--el-bg-color, #ffffff);
  border-right: 1px solid var(--el-border-color-lighter);
}

.mm-sidebar__title {
  padding: 0 4px 8px;
  font-size: 13px;
  font-weight: 600;
}

.mm-search {
  margin-bottom: 10px;
}

.mm-member-list {
  flex: 1;
  min-height: 0;
  overflow-y: auto;
}

.mm-member {
  display: block;
  width: 100%;
  padding: 9px 10px;
  margin-bottom: 4px;
  text-align: left;
  cursor: pointer;
  background: transparent;
  border: 1px solid transparent;
  border-radius: 8px;
}

.mm-member:hover:not(.is-disabled) {
  background: var(--el-fill-color-light);
}

.mm-member.is-active {
  background: var(--el-color-primary-light-9);
  border-color: var(--el-color-primary-light-5);
}

.mm-member.is-disabled {
  cursor: not-allowed;
  opacity: 0.55;
}

.mm-member__main {
  display: flex;
  flex-wrap: wrap;
  gap: 6px;
  align-items: center;
}

.mm-member__name {
  font-size: 13px;
  font-weight: 500;
}

.mm-member__sub {
  margin-top: 3px;
  overflow: hidden;
  font-size: 12px;
  color: var(--el-text-color-secondary);
  text-overflow: ellipsis;
  white-space: nowrap;
}

.mm-main {
  display: flex;
  flex: 1;
  flex-direction: column;
  min-width: 0;
  min-height: 0;
  overflow-y: auto;
  background: var(--el-bg-color, #ffffff);
}

.mm-main__head {
  position: sticky;
  top: 0;
  z-index: 2;
  display: flex;
  gap: 12px;
  align-items: center;
  justify-content: space-between;
  padding: 14px 20px;
  background: var(--el-bg-color, #ffffff);
  border-bottom: 1px solid var(--el-border-color-lighter);
}

.mm-main__member {
  font-size: 15px;
  font-weight: 600;
}

.mm-main__note {
  margin-top: 4px;
  font-size: 12px;
  color: var(--el-text-color-secondary);
}

.mm-catalog {
  padding: 16px 20px 32px;
}

.mm-alert {
  margin: 12px 20px 0;
}

.mm-section {
  margin-bottom: 18px;
  border: 1px solid var(--el-border-color-lighter);
  border-radius: 10px;
}

.mm-section__title {
  padding: 10px 14px;
  font-size: 13px;
  font-weight: 600;
  background: var(--el-fill-color-light);
  border-bottom: 1px solid var(--el-border-color-lighter);
}

.mm-section__body {
  padding: 8px 14px;
}

.mm-perm-row {
  display: flex;
  gap: 8px;
  align-items: flex-start;
  padding: 6px 0;
}

.mm-perm-row__body {
  min-width: 0;
  flex: 1;
}

.mm-perm-row__title {
  display: flex;
  flex-wrap: wrap;
  gap: 8px;
  align-items: center;
  line-height: 22px;
}

.mm-perm-row__desc {
  font-size: 12px;
  color: var(--el-text-color-secondary);
}

.mm-state {
  display: flex;
  gap: 8px;
  align-items: center;
  padding: 12px 10px;
  font-size: 13px;
  color: var(--el-text-color-secondary);
}

.mm-state--center {
  flex: 1;
  justify-content: center;
  padding: 60px 20px;
}

.mm-state--error {
  color: var(--el-color-danger);
}

.mm-empty {
  display: flex;
  flex: 1;
  flex-direction: column;
  gap: 8px;
  align-items: center;
  justify-content: center;
  padding: 80px 20px;
  text-align: center;
}

.mm-empty__title {
  font-size: 15px;
  font-weight: 600;
}

.mm-empty__desc {
  font-size: 13px;
  color: var(--el-text-color-secondary);
}
</style>

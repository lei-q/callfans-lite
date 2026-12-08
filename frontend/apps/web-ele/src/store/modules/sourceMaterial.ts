import { ref } from 'vue';

import { defineStore } from 'pinia';

import {
  getMaterialFolderTreeApi,
  getMaterialTagListApi,
  getMaterialTagListTotalApi,
  getMaterialTagTotalApi,
  getMaterialTotalApi,
  postMaterialListApi,
  postMaterialTotalNumApi,
} from '#/api/core/source-material';

function readNumberStorage(key: string, fallback: number) {
  try {
    const raw = localStorage.getItem(key);
    if (!raw) return fallback;
    const parsed = JSON.parse(raw);
    return typeof parsed === 'number' ? parsed : fallback;
  } catch {
    return fallback;
  }
}

function writeNumberStorage(key: string, value: number) {
  localStorage.setItem(key, JSON.stringify(value));
}

function sortTreeByField(
  tree: Array<Record<string, any>>,
  field: string,
): Array<Record<string, any>> {
  return [...tree]
    .sort((a, b) => (a?.[field] || 0) - (b?.[field] || 0))
    .map((node) => ({
      ...node,
      children:
        node.children && node.children.length
          ? sortTreeByField(node.children, field)
          : [],
    }));
}

export const useSourceMaterialStore = defineStore('sourceMaterial', () => {
  const folderTree = ref<Array<Record<string, any>>>([]);
  const materialList = ref<Array<Record<string, any>>>([]);
  const materialListTotalNum = ref<Record<string, any>>({});
  const totalCount = ref(0);
  const tagList = ref<Array<Record<string, any>>>([]);
  const tagListTotal = ref<Record<string, any>>({});
  const tagTotal = ref<Record<string, any>>({});
  const folderActive = ref<Record<string, any>>({});
  const currentPage = ref(1);
  const pageSize = ref(60);
  const checkMaterials = ref<Array<Record<string, any>>>([]);
  const checkMaterialIds = ref<Array<number | string>>([]);
  const materialTypeTotal = ref<Record<string, any>>({});
  const materialClassify = ref<Record<string, any>>({});
  const activeMaterialClassify = ref('');
  const selectedTags = ref<Array<number | string>>([]);
  const selectedFolders = ref<Array<number | string>>([]);
  const selectedScores = ref<number[]>([]);
  const searchQuery = ref('');
  const materialSliderWidth = ref(
    readNumberStorage('materialSliderWidth', 220),
  );
  const splitPaneDefaultPercent = ref(
    readNumberStorage('splitPaneDefaultPercent', 83),
  );

  function setFolderTree(value: Array<Record<string, any>>) {
    folderTree.value = value;
  }

  function setTagList(value: Array<Record<string, any>>) {
    tagList.value = value;
  }

  function setTagTotal(value: Record<string, any>) {
    tagTotal.value = value;
  }

  function setTagListTotal(value: Record<string, any>) {
    tagListTotal.value = value;
  }

  function setMaterialList(value: Array<Record<string, any>>) {
    materialList.value = value;
  }

  function setMaterialListTotalNum(value: Record<string, any>) {
    materialListTotalNum.value = value;
  }

  function setMaterialTotalCount(value: number) {
    totalCount.value = value;
  }

  function setMaterialType(value: Record<string, any>) {
    materialClassify.value = value;
    activeMaterialClassify.value = value.name || '';
  }

  function setActiveMaterialClassify(value: string) {
    activeMaterialClassify.value = value;
  }

  function setFolderActive(value: Record<string, any>) {
    folderActive.value = value;
    checkMaterials.value = [];
    checkMaterialIds.value = [];
  }

  function setCurrentPage(value: number) {
    currentPage.value = value;
  }

  function setCheckMaterialIds(value: Array<number | string>) {
    checkMaterialIds.value = value;
  }

  function setCheckMaterials(value: Array<Record<string, any>>) {
    checkMaterials.value = value;
  }

  function setMaterialTypeTotal(value: Record<string, any>) {
    materialTypeTotal.value = value;
  }

  function setSelectedTags(value: Array<number | string>) {
    selectedTags.value = value;
  }

  function setSelectedFolders(value: Array<number | string>) {
    selectedFolders.value = value;
  }

  function setSelectedScores(value: number[]) {
    selectedScores.value = value;
  }

  function setSearchQuery(value: string) {
    searchQuery.value = value;
  }

  function resetFilterConditions() {
    selectedTags.value = [];
    selectedFolders.value = [];
    selectedScores.value = [];
    searchQuery.value = '';
    checkMaterials.value = [];
    checkMaterialIds.value = [];
  }

  function setMaterialSliderWidth(value: number) {
    materialSliderWidth.value = value;
    writeNumberStorage('materialSliderWidth', value);
  }

  function setSplitPaneDefaultPercent(value: number) {
    splitPaneDefaultPercent.value = value;
    writeNumberStorage('splitPaneDefaultPercent', value);
  }

  function buildListParams() {
    return {
      current: currentPage.value,
      size: pageSize.value,
      materialClassify: activeMaterialClassify.value,
      onlyFolderIds: selectedFolders.value,
      folderId: folderActive.value?.id || null,
      fileScores: selectedScores.value,
      tagIds: selectedTags.value,
      fileName: searchQuery.value,
    };
  }

  async function getMaterialTypeTotal() {
    try {
      const res: any = await getMaterialTotalApi();
      const data: Record<string, any> = {};
      const payload = res?.data || {};
      Object.keys(payload).forEach((key) => {
        data[key.toUpperCase()] = payload[key];
      });
      setMaterialTypeTotal(data);
    } catch {
      setMaterialTypeTotal({});
    }
  }

  async function getFolderTree() {
    try {
      const res: any = await getMaterialFolderTreeApi();
      setFolderTree(sortTreeByField(res?.data || [], 'sortIndex'));
    } catch {
      setFolderTree([]);
    }
  }

  async function getTagList(params?: Record<string, any>) {
    try {
      const res: any = await getMaterialTagListApi(params);
      setTagList(res?.data || []);
    } catch {
      setTagList([]);
    }
  }

  async function getTagListTotal() {
    try {
      const res: any = await getMaterialTagListTotalApi();
      const data: Record<string, any> = {};
      const payload = res?.data || {};
      Object.keys(payload).forEach((key) => {
        data[key.toUpperCase()] = payload[key];
      });
      setTagListTotal(data);
    } catch {
      setTagListTotal({});
    }
  }

  async function getTagTotal(params?: Record<string, any>) {
    try {
      const res: any = await getMaterialTagTotalApi(params);
      setTagTotal(res?.data || {});
    } catch {
      setTagTotal({});
    }
  }

  async function getMaterialTotalNum() {
    try {
      const res: any = await postMaterialTotalNumApi(buildListParams());
      setMaterialListTotalNum(res?.data || {});
    } catch {
      setMaterialListTotalNum({});
    }
  }

  async function getMaterialList() {
    let tempList: Array<Record<string, any>> = [];
    let nextTotal = 0;
    try {
      const res: any = await postMaterialListApi(buildListParams());
      tempList = (res?.data?.records || []).map((el: Record<string, any>) => ({
        ...el,
        isLoading: true,
      }));
      nextTotal = res?.data?.total || 0;
    } catch {
      tempList = [];
      nextTotal = 0;
    } finally {
      setMaterialList(
        currentPage.value === 1
          ? tempList
          : [...materialList.value, ...tempList],
      );
      setMaterialTotalCount(nextTotal);
    }
  }

  function resetMaterialList() {
    setMaterialList([]);
    setMaterialListTotalNum({});
    setMaterialTotalCount(0);
    setCurrentPage(1);
  }

  function $reset() {
    resetMaterialList();
    resetFilterConditions();
    folderTree.value = [];
    tagList.value = [];
    tagListTotal.value = {};
    tagTotal.value = {};
    materialTypeTotal.value = {};
    checkMaterialIds.value = [];
    checkMaterials.value = [];
  }

  return {
    $reset,
    activeMaterialClassify,
    checkMaterialIds,
    checkMaterials,
    currentPage,
    folderActive,
    folderTree,
    getFolderTree,
    getMaterialList,
    getMaterialTotalNum,
    getMaterialTypeTotal,
    getTagList,
    getTagListTotal,
    getTagTotal,
    materialClassify,
    materialList,
    materialListTotalNum,
    materialSliderWidth,
    materialTypeTotal,
    pageSize,
    resetFilterConditions,
    resetMaterialList,
    searchQuery,
    selectedFolders,
    selectedScores,
    selectedTags,
    setActiveMaterialClassify,
    setCheckMaterialIds,
    setCheckMaterials,
    setCurrentPage,
    setFolderActive,
    setMaterialList,
    setMaterialSliderWidth,
    setMaterialType,
    setSearchQuery,
    setSelectedFolders,
    setSelectedScores,
    setSelectedTags,
    setSplitPaneDefaultPercent,
    splitPaneDefaultPercent,
    tagList,
    tagListTotal,
    tagTotal,
    totalCount,
  };
});

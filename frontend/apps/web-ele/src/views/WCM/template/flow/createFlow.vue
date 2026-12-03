<script setup lang="ts">
import type { Graph as X6Graph } from '@antv/x6';

import {
  computed,
  nextTick,
  onDeactivated,
  onMounted,
  onUnmounted,
  provide,
  ref,
  watch,
} from 'vue';
import { preferences } from '@vben/preferences';
import { useRoute } from 'vue-router';

import { $t } from '@vben/locales';
import { Graph } from '@antv/x6';
import { Export } from '@antv/x6-plugin-export';
import { History } from '@antv/x6-plugin-history';
import { Keyboard } from '@antv/x6-plugin-keyboard';
import { Selection } from '@antv/x6-plugin-selection';
import { getTeleport, register } from '@antv/x6-vue-shape';
import { ElMessage } from 'element-plus';

import {
  getWcmTemplateDetailApi,
  getWcmTemplateExecutionNowApi,
  postWcmTemplateExecuteFlowApi,
  putWcmTemplateCancelApi,
} from '#/api';
import { useWcmTemplateStore } from '#/store/modules/wcmTemplate';
import { formatProcessUrl } from '#/utils/asset-url';
import { textLibraryFieldsCache } from '#/utils/textLibraryFieldsCache';

import ConfigPanel from './components/ConfigPanel.vue';
import ContextMenu from './components/ContextMenu.vue';
import DragSidebar from './components/DragSidebar.vue';
import GraphConfigContainer from './components/GraphConfigContainer.vue';
import SmartUpload from './components/SmartUpload.vue';
import TaskList from './components/TaskList.vue';
import AudioNode from './components/widget/AudioNode.vue';
import DocumentNode from './components/widget/DocumentNode.vue';
import DynamicConfigNode from './components/widget/DynamicConfigNode.vue';
import ImageNode from './components/widget/ImageNode.vue';
import TextBoxNode from './components/widget/TextBoxNode.vue';
import VideoNode from './components/widget/VideoNode.vue';
import { isWorkflowParamValueEmpty } from './workflowParamValidation';

import './flow-dark-theme.css';
import './flow-x6-foreign-object.css';

function getFlowCanvasTheme() {
  const isDark =
    document.documentElement.classList.contains('dark') ||
    document.body.classList.contains('dark');
  return {
    isDark,
    /** 仅用于外层容器；勿写入 Graph.background，否则会盖住网格层 */
    background: isDark ? '#1e1e1e' : '#ffffff',
    gridColor: isDark ? '#4a4a4a' : '#d0d0d0',
  };
}

function applyFlowCanvasTheme() {
  const theme = getFlowCanvasTheme();
  const container = document.getElementById('graph-container');
  if (container) {
    container.style.background = theme.background;
  }
  if (!graph.value) return;
  graph.value.drawGrid({
    type: 'dot',
    args: {
      color: theme.gridColor,
      thickness: 1,
    },
  });
  graph.value.showGrid();
}

async function refreshGraphLayout() {
  await nextTick();
  if (!graph.value) return;
  graph.value.resize();
  graph.value.showGrid();
}

const props = withDefaults(
  defineProps<{
    showOptions?: boolean;
    externalTemplateData?: Record<string, any> | null;
    externalComponentId?: null | number | string;
    zoomLevel?: number;
  }>(),
  {
    showOptions: true,
    externalTemplateData: null,
    externalComponentId: null,
    zoomLevel: 50,
  },
);

provide('textLibraryFieldsCache', textLibraryFieldsCache);

/** X6 节点挂到主应用上下文，才能使用 Element Plus / i18n（官方 teleport 方案） */
const TeleportContainer = getTeleport();

const route = useRoute();
const wcmTemplateStore = useWcmTemplateStore();

const graph = ref<X6Graph | null>(null);
provide('getGraph', () => graph.value);
const graphConfigContainerRef = ref<InstanceType<
  typeof GraphConfigContainer
> | null>(null);
const dragSidebarRef = ref<InstanceType<typeof DragSidebar> | null>(null);
const smartUploadRef = ref<InstanceType<typeof SmartUpload> | null>(null);
const taskListRef = ref<InstanceType<typeof TaskList> | null>(null);

provide('graphConfigContainer', graphConfigContainerRef);

const droppedComponents = ref<Array<Record<string, any>>>([]);
const selectedIdx = ref<null | number>(null);
const visible = ref(false);
const editConfig = ref<null | Record<string, any>>(null);
const canRedo = ref(false);
const canUndo = ref(false);
const contextMenu = ref({
  visible: false,
  x: 0,
  y: 0,
  targetType: '',
  targetItem: null as any,
});
const showUploadModal = ref(false);
const pendingNode = ref<null | { event: DragEvent; item: Record<string, any> }>(
  null,
);
const uploadType = ref('');
const uploadFile = ref<null | { name: string; url: string }>(null);
const uploadLoading = ref(false);
const currentSelectedTask = ref<null | number | string>(null);
const previousCanvasState = ref<any>(null);
const isExecuting = ref(false);
const templateData = ref<null | Record<string, any>>(null);
const showBackButton = ref(false);

let executionTimer: ReturnType<typeof setInterval> | null = null;

const componentId = computed(() => {
  if (props.externalComponentId != null && props.externalComponentId !== '') {
    return props.externalComponentId;
  }
  return route.params.id as string | undefined;
});

const selectedComponent = computed(() =>
  selectedIdx.value === null
    ? null
    : droppedComponents.value[selectedIdx.value],
);

const startNodeText = computed(() => $t('wcm.startNode'));
const endNodeText = computed(() => $t('wcm.endNode'));

const uploadAccept = computed(() => {
  switch (uploadType.value) {
    case 'image':
      return '.jpg,.jpeg,.png,.bmp,.gif';
    case 'video':
      return '.mp4,.mov,.avi,.wmv,.flv,.webm,.mkv';
    case 'audio':
      return '.wav,.mp3,.aac,.flac,.ogg,.wma,.aiff,.ape,.m4a';
    case 'document':
      return '.pdf,.doc,.docx,.xls,.xlsx,.ppt,.pptx,.txt';
    default:
      return '';
  }
});

const uploadTitle = computed(() => {
  switch (uploadType.value) {
    case 'image':
      return $t('wcm.uploadImage');
    case 'video':
      return $t('wcm.uploadVideo');
    case 'audio':
      return $t('wcm.uploadAudio');
    case 'document':
      return $t('wcm.uploadDocument');
    default:
      return $t('wcm.uploadFile');
  }
});

const uploadTypeLabel = computed(() => {
  switch (uploadType.value) {
    case 'image':
      return $t('wcm.image');
    case 'video':
      return $t('wcm.video');
    case 'audio':
      return $t('wcm.audio');
    case 'document':
      return $t('wcm.document');
    default:
      return $t('wcm.file');
  }
});

function clearGraphConfigError() {
  graphConfigContainerRef.value?.showError('');
}

function renderExternalTemplateData(templateDataValue: Record<string, any>) {
  try {
    templateData.value = templateDataValue;

    nextTick(() => {
      graphConfigContainerRef.value?.updateFormData(templateDataValue);
    });

    if (templateDataValue.assembles && graph.value) {
      const graphData = templateDataValue.assembles;
      graph.value.fromJSON(graphData);
      nextTick(() => {
        normalizeGraphNodeSizesAfterLoad();
      });

      if (templateDataValue.currentRowId) {
        graph.value.getNodes().forEach((node) => {
          const nodeData = node.getData();
          if (nodeData) {
            node.setData({
              ...nodeData,
              currentRowId: templateDataValue.currentRowId,
            });
          }
        });
      }

      if (props.zoomLevel !== 50) {
        const scale = props.zoomLevel / 100;
        graph.value.zoomTo(scale);
      } else {
        graph.value.zoomToFit({
          padding: 20,
          maxScale: 1.0,
          minScale: 0.1,
          allowBlank: false,
        });
      }

      nextTick(() => {
        saveCurrentCanvasState();
      });
    }
  } catch (error) {
    console.error('渲染外部模板数据失败:', error);
  }
}

async function getTemplateDetail() {
  try {
    const id = componentId.value;
    if (!id) return;
    const result: any = await getWcmTemplateDetailApi(id);
    if (result && result.data) {
      const data = result.data;
      templateData.value = data;
      nextTick(() => {
        graphConfigContainerRef.value?.updateFormData(data);
      });

      if (data.assembles && graph.value) {
        graph.value.fromJSON(data.assembles);
        nextTick(() => {
          normalizeGraphNodeSizesAfterLoad();
          saveCurrentCanvasState();
        });
      }
    }
  } catch (error) {
    console.error('获取模板详情失败:', error);
  }
}

async function handleRefreshTemplateDetail() {
  try {
    await getTemplateDetail();
  } catch {
    ElMessage.error($t('wcm.refreshTemplateDetailFailed'));
  }
}

function changeDrawerVisible(
  drawerVisible: boolean,
  config?: Record<string, any> | null,
) {
  visible.value = drawerVisible;
  if (!drawerVisible) {
    editConfig.value = null;
  } else if (config !== undefined) {
    editConfig.value = config;
  }
}

function handleConfigAdded(newConfig: Record<string, any>) {
  const sidebar = dragSidebarRef.value as {
    handleConfigAdded?: (config: Record<string, any>) => void;
    loadCustomConfigs?: () => void;
  } | null;
  if (sidebar?.handleConfigAdded) {
    sidebar.handleConfigAdded(newConfig);
  } else {
    sidebar?.loadCustomConfigs?.();
  }
}

async function handleTaskSelected(data: Record<string, any>) {
  try {
    const { id, assembles, execDetail, failureReason } = data;
    nextTick(() => {
      updateAllNodesStatus();
    });

    clearGraphConfigError();

    if (failureReason) {
      showGlobalError(failureReason);
    }

    if (assembles && assembles.length && graph.value) {
      saveCurrentCanvasState();

      graph.value.batchUpdate(() => {
        graph.value!.fromJSON(assembles);
      });
      if (execDetail && execDetail.length) {
        const mergedAssembles = mergeExecutionStatusToAssembles(
          assembles,
          execDetail,
        );
        graph.value.fromJSON(mergedAssembles);
      }
      nextTick(() => {
        normalizeGraphNodeSizesAfterLoad();
      });
      currentSelectedTask.value = id;
      showBackButton.value = true;
      graph.value.cleanHistory();

      if (taskListRef.value) {
        taskListRef.value.isCollapsed = true;
      }

      ElMessage.success($t('wcm.loadedTaskCanvasData', { bp: data.bp }));
    } else {
      ElMessage.warning($t('wcm.taskHasNoCanvasData'));
    }
  } catch {
    ElMessage.error($t('wcm.rerenderCanvasFailed'));
  }
}

function mergeExecutionStatusToAssembles(assembles: any[], execDetail: any[]) {
  if (!assembles || !execDetail) return assembles;

  const executionMap = new Map();
  execDetail.forEach((detail) => {
    executionMap.set(detail.id, {
      id: detail.id,
      componentResultFlag: detail.componentResultFlag,
      componentResult: detail.componentResult,
      errorMsg: detail.errorMsg,
      componentType: detail.componentType,
      engineType: detail.engineType,
      fileType: detail.fileType,
      params: detail.params,
      responseConfigs: detail.responseConfigs,
    });
  });

  const mergedAssembles = JSON.parse(JSON.stringify(assembles));
  mergedAssembles.forEach((item: any) => {
    if (item.shape === 'dag-dynamic-config' && item.data && item.data.id) {
      const compId = item.data.id;
      const executionStatus = executionMap.get(compId);

      if (executionStatus) {
        if (!item.data.execNowDetail) {
          item.data.execNowDetail = [];
        }
        item.data.execNowDetail = [executionStatus];
      }
    }
  });

  return mergedAssembles;
}

function clearGraph() {
  if (graph.value) {
    graph.value.clearCells();
    graph.value.centerContent();
    graph.value.zoomToFit({ padding: 20 });
  }
}

function registerCustomNodes() {
  register({
    shape: 'dag-audio',
    component: AudioNode,
  });
  register({
    shape: 'dag-video',
    width: 240,
    height: 100,
    component: VideoNode,
  });
  register({
    shape: 'dag-image',
    component: ImageNode,
  });
  register({
    shape: 'dag-document',
    component: DocumentNode,
  });
  register({
    shape: 'dag-textbox',
    component: TextBoxNode,
    data: {
      hasSelectedTask: !!currentSelectedTask.value,
    },
  });
  register({
    shape: 'dag-dynamic-config',
    component: DynamicConfigNode,
    data: {
      name: '动态配置',
      workflowRequest: [],
      execNowDetail: [],
      isExecuting: isExecuting.value,
      hasSelectedTask: !!currentSelectedTask.value,
      currentRowId: props.externalTemplateData?.currentRowId || null,
    },
    ports: {
      groups: {
        widget: {
          position: 'absolute',
          attrs: {
            circle: {
              r: 0,
              magnet: true,
              stroke: 'transparent',
              strokeWidth: 0,
              fill: 'transparent',
              cursor: 'crosshair',
            },
          },
          markup: [
            {
              tagName: 'circle',
              selector: 'circle',
            },
          ],
        },
      },
    },
  });
}

function initGraph() {
  const startLabel = startNodeText.value;
  const endLabel = endNodeText.value;

  const canvasTheme = getFlowCanvasTheme();

  graph.value = new Graph({
    container: document.getElementById('graph-container')!,
    // 与旧项目一致启用网格；勿设置 background，实色背景会遮住点阵（见 X6 #3133）
    grid: {
      size: 10,
      visible: true,
      type: 'dot',
      args: {
        color: canvasTheme.gridColor,
        thickness: 1,
      },
    },
    mousewheel: {
      enabled: true,
      zoomAtMousePosition: true,
      modifiers: 'ctrl',
      minScale: 0.5,
      maxScale: 3,
    },
    panning: {
      enabled: true,
      eventTypes: ['leftMouseDown', 'mouseWheel'],
    },
    connecting: {
      allowBlank: false,
      allowPort: true,
      allowNode: false,
      allowEdge: false,
      anchor: 'center',
      connector: {
        name: 'rounded',
        args: {
          radius: 2,
        },
      },
      router: {
        name: 'er',
        args: {
          direction: 'H',
          offset: 16,
          min: 8,
        },
      },
      connectionPoint: 'anchor',
      snap: {
        radius: 20,
        enabled: true,
      },
      validateConnection({
        sourceView,
        targetView,
        sourceMagnet,
        targetMagnet,
      }) {
        if (!sourceMagnet || !targetMagnet) return false;

        const sourcePort = sourceMagnet.getAttribute('port-group');
        const targetPort = targetMagnet.getAttribute('port-group');

        const sourceData = sourceView.cell.getData() || {};
        const targetData = targetView.cell.getData() || {};
        const sourceType = sourceData.type;
        const targetType = targetData.type;
        const basicWidgets = ['audio', 'image', 'video', 'document', 'text'];
        const isSourceBasic = basicWidgets.includes(sourceType);
        const isTargetBasic = basicWidgets.includes(targetType);

        if (sourcePort === 'widget') {
          return false;
        }
        if (targetPort === 'widget') {
          return isSourceBasic;
        }
        if (isSourceBasic || isTargetBasic) {
          return false;
        }

        const sourceShape = sourceView.cell.shape;
        const targetShape = targetView.cell.shape;
        const isSourceCustom =
          sourceShape === 'dag-dynamic-config' ||
          sourceView.cell.attrs?.label?.text === startLabel ||
          sourceView.cell.attrs?.label?.text === endLabel;
        const isTargetCustom =
          targetShape === 'dag-dynamic-config' ||
          targetView.cell.attrs?.label?.text === startLabel ||
          targetView.cell.attrs?.label?.text === endLabel;

        if (isSourceCustom && isTargetCustom) {
          if (sourcePort === 'left') {
            return false;
          }
          if (targetPort === 'right') {
            return false;
          }
          if (sourcePort === 'right' && targetPort === 'left') {
            return true;
          }
          return false;
        }
        return true;
      },
      createEdge() {
        return this.createEdge({
          shape: 'edge',
          attrs: {
            line: {
              stroke: '#5F95FF',
              strokeWidth: 2,
              targetMarker: {
                name: 'classic',
                size: 8,
              },
            },
          },
          router: {
            name: 'er',
            args: {
              direction: 'H',
              offset: 16,
              min: 8,
            },
          },
          connector: {
            name: 'rounded',
            args: {
              radius: 12,
            },
          },
        });
      },
    },
    highlighting: {
      magnetAdsorbed: {
        name: 'stroke',
        args: {
          attrs: {
            fill: '#5F95FF',
            stroke: '#5F95FF',
          },
        },
      },
      magnetAvailable: {
        name: 'stroke',
        args: {
          attrs: {
            fill: '#52c41a',
            stroke: '#52c41a',
            strokeWidth: 2,
          },
        },
      },
    },
    resizing: true,
    rotating: true,
    keyboard: true,
    clipboard: true,
  });

  graph.value.use(
    new History({
      enabled: true,
    }),
  );
  graph.value.use(
    new Selection({
      enabled: true,
      multiple: false,
      movable: true,
      strict: true,
      showNodeSelectionBox: false,
      showEdgeSelectionBox: false,
    }),
  );

  graph.value.on('history:change', () => {
    canRedo.value = graph.value!.canRedo();
    canUndo.value = graph.value!.canUndo();
  });
  graph.value.use(new Export());
  graph.value.use(
    new Keyboard({
      enabled: true,
      global: true,
    }),
  );
  graph.value.bindKey('ctrl+z', () => {
    graph.value!.undo();
    return false;
  });
  graph.value.bindKey('ctrl+y', () => {
    graph.value!.redo();
    return false;
  });

  setupWidgetConnection();
  graph.value.on('node:click', () => {});
  graph.value.on('node:selected', () => {});
  graph.value.on('node:unselected', () => {});

  graph.value.on('blank:click', () => {
    selectedIdx.value = null;
    hideContextMenu();
  });
  setupContextMenu();
  applyFlowCanvasTheme();
  void refreshGraphLayout();
}

function addDefaultNodes() {
  if (!graph.value) return;

  graph.value.addNode({
    id: 'start-node',
    x: 50,
    y: 40,
    width: 100,
    height: 40,
    attrs: {
      body: {
        fill: 'rgb(183, 235, 143)',
        stroke: 'rgb(183, 235, 143)',
        rx: 6,
        ry: 6,
      },
      label: {
        text: startNodeText.value,
        fill: '#fff',
        fontSize: 16,
        fontWeight: 'bold',
      },
    },
    ports: {
      groups: {
        right: {
          position: 'right',
          attrs: {
            circle: {
              r: 6,
              magnet: true,
              stroke: '#C2C8D5',
              strokeWidth: 1,
              fill: '#fff',
            },
          },
        },
      },
      items: [{ id: 'start-port', group: 'right' }],
    },
  });

  graph.value.addNode({
    id: 'end-node',
    x: 50,
    y: 400,
    width: 100,
    height: 40,
    attrs: {
      body: {
        fill: 'rgb(255, 173, 210)',
        stroke: 'rgb(255, 173, 210)',
        rx: 6,
        ry: 6,
      },
      label: {
        text: endNodeText.value,
        fill: '#fff',
        fontSize: 16,
        fontWeight: 'bold',
      },
    },
    ports: {
      groups: {
        left: {
          position: 'left',
          attrs: {
            circle: {
              r: 6,
              magnet: true,
              stroke: '#C2C8D5',
              strokeWidth: 1,
              fill: '#fff',
            },
          },
        },
      },
      items: [{ id: 'end-port', group: 'left' }],
    },
  });

  nextTick(() => {
    saveCurrentCanvasState();
  });
}

function onConnectWidgetEvent(event: Event) {
  showConnectionSelector((event as CustomEvent).detail);
}

function setupWidgetConnection() {
  if (!graph.value) return;

  graph.value.on('edge:connected', ({ edge, isNew }) => {
    if (isNew) {
      handleEdgeConnection(edge);
    }
  });

  window.addEventListener('connect-widget', onConnectWidgetEvent);
}

function handleEdgeConnection(edge: any) {
  if (!graph.value) return;

  const sourceNode = edge.getSourceNode();
  const targetNode = edge.getTargetNode();
  if (!sourceNode || !targetNode) return;

  const sourceNodeText = sourceNode.attrs?.label?.text;
  const targetNodeText = targetNode.attrs?.label?.text;

  if (targetNodeText === startNodeText.value) {
    graph.value.removeEdge(edge);
    return;
  }

  if (sourceNodeText === endNodeText.value) {
    graph.value.removeEdge(edge);
    return;
  }

  if (sourceNodeText === startNodeText.value) {
    const outgoingEdges = graph.value.getOutgoingEdges(sourceNode);
    const existingOutgoingEdges = outgoingEdges
      ? outgoingEdges.filter((e: any) => e.id !== edge.id)
      : [];
    if (existingOutgoingEdges.length > 0) {
      graph.value.removeEdge(edge);
      return;
    }
  }

  if (targetNodeText === endNodeText.value) {
    const incomingEdges = graph.value.getIncomingEdges(targetNode);
    const existingIncomingEdges = incomingEdges
      ? incomingEdges.filter((e: any) => e.id !== edge.id)
      : [];
    if (existingIncomingEdges.length > 0) {
      graph.value.removeEdge(edge);
      return;
    }
  }

  validateSingleLineConnection(sourceNode, targetNode, edge);

  const sourcePortId = edge.getSourcePortId();
  const targetPortId = edge.getTargetPortId();

  if (targetPortId?.startsWith('widget-')) {
    const sourceData = sourceNode.getData() || {};
    const targetData = targetNode.getData() || {};
    const paramId = targetPortId.replace('widget-', '');
    const param = targetData.workflowRequest?.find(
      (p: any) => p.id === paramId && p.type === 'widget',
    );
    if (param) {
      if (!canConnectWidget(param, targetData)) {
        graph.value.removeEdge(edge);
        ElMessage.warning($t('wcm.widgetConnectionLimitReached'));
        return;
      }
      connectWidgetToParam(param, sourceData, targetData);
      updateConnectionPointStyle(targetNode, paramId, true);
    }
  }
  updateNodeRelationships(sourceNode, targetNode, edge);
}

function showConnectionSelector(data: {
  nodeData: Record<string, any>;
  param: Record<string, any>;
}) {
  const { param, nodeData } = data;
  if (param.type !== 'widget') return;
  const availableNodes = getAvailableNodes(nodeData);
  if (availableNodes.length > 0) {
    const targetData = availableNodes[0].getData() || {};
    connectWidgetToParam(param, targetData, nodeData);
  }
}

function getAvailableNodes(currentNodeData: Record<string, any>) {
  if (!graph.value) return [];
  return graph.value.getNodes().filter((node) => {
    const data = node.getData() || {};
    return (
      data.id !== currentNodeData.id &&
      data.type === 'dag-dynamic-config' &&
      data.workflowRequest?.some((param: any) => param.type === 'widget')
    );
  });
}

function connectWidgetToParam(
  param: Record<string, any>,
  widgetData: Record<string, any>,
  nodeData: Record<string, any>,
) {
  const updatedData = { ...nodeData };
  if (updatedData.workflowRequest) {
    const paramIndex = updatedData.workflowRequest.findIndex(
      (p: any) => p.id === param.id,
    );
    if (paramIndex !== -1) {
      const currentParam = updatedData.workflowRequest[paramIndex];
      if (param.mode === 'array') {
        if (!currentParam.connectedWidgets) {
          currentParam.connectedWidgets = [];
        }
        if (!currentParam.widgetValue) {
          currentParam.widgetValue = [];
        }
        const existingWidgetIndex = currentParam.connectedWidgets.findIndex(
          (widget: any) => widget.id === widgetData.id,
        );
        const existingValueIndex = currentParam.widgetValue.findIndex(
          (value: any) => value === widgetData.id,
        );
        if (existingWidgetIndex === -1 && existingValueIndex === -1) {
          currentParam.connectedWidgets.push(widgetData);
          currentParam.widgetValue.push(getWidgetValue(widgetData));
        }
        currentParam.connectedWidget = widgetData;
      } else {
        currentParam.connectedWidget = widgetData;
        currentParam.widgetValue = [getWidgetValue(widgetData)];
      }
    }
  }

  const node = graph.value?.getNodes().find((n) => {
    const data = n.getData() || {};
    return data.id === nodeData.id;
  });
  if (node) {
    node.setData(updatedData);
  }
}

function updateConnectionPointStyle(
  node: any,
  paramId: string,
  isConnected: boolean,
) {
  const portId = `widget-${paramId}`;
  const color = isConnected ? '#52c41a' : '#40a9ff';
  node.setPortProp(portId, 'attrs/circle/stroke', color);
  node.setPortProp(portId, 'attrs/circle/fill', isConnected ? color : '#fff');
}

function updateNodeRelationships(sourceNode: any, targetNode: any, _edge: any) {
  try {
    const sourceData = sourceNode.getData() || {};
    const targetData = targetNode.getData() || {};
    const sourceShape = sourceNode.shape;
    const targetShape = targetNode.shape;
    if (
      sourceShape &&
      sourceShape.startsWith('dag-') &&
      sourceShape !== 'dag-dynamic-config'
    ) {
      return;
    }
    if (
      targetShape &&
      targetShape.startsWith('dag-') &&
      targetShape !== 'dag-dynamic-config'
    ) {
      return;
    }
    if (sourceData.id !== targetData.id) {
      const updatedSourceData = {
        ...sourceData,
        target: targetData.id || targetNode.id,
      };
      sourceNode.setData(updatedSourceData);
    }
    if (targetData.id !== sourceData.id) {
      const updatedTargetData = {
        ...targetData,
        source: sourceData.id || sourceNode.id,
      };
      targetNode.setData(updatedTargetData);
    }
  } catch (error) {
    console.error('更新节点关联关系失败:', error);
  }
}

function canConnectWidget(
  param: Record<string, any>,
  _targetData: Record<string, any>,
) {
  try {
    if (param.mode === 'array') {
      return true;
    }
    if (param.mode === 'single') {
      const hasConnection =
        param.connectedWidget && Object.keys(param.connectedWidget).length > 0;
      if (hasConnection) {
        return false;
      }
      return true;
    }
    return true;
  } catch {
    return true;
  }
}

function getWidgetValue(widgetData: Record<string, any>) {
  return widgetData.id;
}

function validateSingleLineConnection(
  sourceNode: any,
  targetNode: any,
  edge: any,
) {
  if (!graph.value) return false;

  const sourceShape = sourceNode.shape;
  const targetShape = targetNode.shape;
  const targetPortId = edge.getTargetPortId();

  if (targetPortId?.startsWith('widget-')) {
    return true;
  }

  if (sourceShape === 'dag-dynamic-config') {
    const outgoingEdges = graph.value.getOutgoingEdges(sourceNode);
    const existingOutgoingEdges = outgoingEdges
      ? outgoingEdges.filter(
          (e: any) => e.id !== edge.id && graph.value!.hasCell(e.id),
        )
      : [];
    if (existingOutgoingEdges.length > 0) {
      graph.value.removeEdge(edge);
      return false;
    }
  }

  if (targetShape === 'dag-dynamic-config') {
    const incomingEdges = graph.value.getIncomingEdges(targetNode);
    const existingIncomingEdges = incomingEdges
      ? incomingEdges.filter(
          (e: any) =>
            e.id !== edge.id &&
            graph.value!.hasCell(e.id) &&
            !e.getTargetPortId()?.startsWith('widget-'),
        )
      : [];
    if (existingIncomingEdges.length > 0) {
      graph.value.removeEdge(edge);
      return false;
    }
  }
  return true;
}

function getActualWidgetType(type: string, shape: string) {
  if (['image', 'video', 'audio', 'document', 'text'].includes(type)) {
    return type;
  }
  if (shape) {
    const shapeTypeMap: Record<string, string> = {
      'dag-image': 'image',
      'dag-video': 'video',
      'dag-audio': 'audio',
      'dag-document': 'document',
      'dag-textbox': 'text',
    };
    return shapeTypeMap[shape] || type;
  }
  return type;
}

function onAddComponent(item: Record<string, any>) {
  droppedComponents.value.push(item);
  selectedIdx.value = droppedComponents.value.length - 1;
}

function onSelectComponent(idx: number) {
  selectedIdx.value = idx;
}

/** 基础小部件画布尺寸，与旧项目 DragSidebar.nodeConfig 一致 */
const BASIC_WIDGET_NODE_SIZE: Record<
  string,
  { height: number; width: number }
> = {
  'dag-audio': { width: 180, height: 50 },
  'dag-document': { width: 180, height: 60 },
  'dag-image': { width: 100, height: 100 },
  'dag-textbox': { width: 180, height: 40 },
  'dag-video': { width: 240, height: 100 },
};

function applyBasicWidgetNodeSize(config: Record<string, any>) {
  const size = BASIC_WIDGET_NODE_SIZE[config.shape];
  if (size) {
    config.width = size.width;
    config.height = size.height;
  }
}

/** 加载画布后修正异常撑高的节点（foreignObject body 100% 链导致） */
function normalizeGraphNodeSizesAfterLoad() {
  if (!graph.value) return;
  const canvasEl = document.getElementById('graph-container');
  const canvasMaxHeight = canvasEl?.clientHeight
    ? Math.floor(canvasEl.clientHeight * 0.95)
    : 1200;
  const TEXTBOX_MAX_HEIGHT = 300;
  const DYNAMIC_MIN_HEIGHT = 80;

  graph.value.getNodes().forEach((node) => {
    const current = node.getSize();

    if (node.shape === 'dag-dynamic-config') {
      if (current.height > canvasMaxHeight) {
        node.resize(240, DYNAMIC_MIN_HEIGHT);
      }
      return;
    }

    const size = BASIC_WIDGET_NODE_SIZE[node.shape];
    if (!size) return;

    if (node.shape === 'dag-textbox') {
      const height = Math.min(
        TEXTBOX_MAX_HEIGHT,
        Math.max(size.height, current.height),
      );
      if (current.width !== size.width || current.height !== height) {
        node.resize(size.width, height);
      }
      return;
    }

    if (current.height > canvasMaxHeight) {
      node.resize(size.width, size.height);
      return;
    }
    if (current.width !== size.width || current.height !== size.height) {
      node.resize(size.width, size.height);
    }
  });
}

function addNode(option: Record<string, any>) {
  if (!graph.value) return;

  if (isExecuting.value) {
    ElMessage.error($t('wcm.workflowExecutingCannotAddNode'));
    return;
  }
  if (currentSelectedTask.value) {
    ElMessage.error($t('wcm.viewingTaskDetail'));
    return;
  }
  if (
    !option ||
    typeof option.x === 'undefined' ||
    typeof option.y === 'undefined'
  ) {
    return;
  }
  if (!option.shape) {
    option.shape = 'dag-textbox';
  }

  const p = graph.value.pageToLocal(option.x, option.y);
  const finalConfig = Object.assign({}, option, {
    x: p.x,
    y: p.y,
  });
  applyBasicWidgetNodeSize(finalConfig);

  const autoNumberedName = generateNodeName(finalConfig);
  updateNodeName(finalConfig, autoNumberedName);

  try {
    const node = graph.value.addNode(finalConfig);
    const nodeData = node.getData() || {};
    node.setData({
      ...nodeData,
      id: node.id,
      componentId: node.id,
      componentName: autoNumberedName,
    });

    droppedComponents.value.push({
      componentId: node.id,
      shape: finalConfig.shape,
      componentName: autoNumberedName,
      ...finalConfig,
    });
  } catch (error) {
    console.error('添加节点时出错:', error);
  }
}

function onDrop(event: DragEvent) {
  const data = event.dataTransfer?.getData('widget');
  if (!data) return;
  const item = JSON.parse(data);
  const offsetX = item.__offsetX || 0;
  const offsetY = item.__offsetY || 0;
  const x = event.pageX - offsetX;
  const y = event.pageY - offsetY;
  const nodeType = item.data?.type || item.type;
  if (['image', 'video', 'audio', 'document'].includes(nodeType)) {
    pendingNode.value = { item, event };
    uploadType.value = nodeType;
    nextTick(() => {
      const el = smartUploadRef.value?.$el as HTMLElement | undefined;
      const input = el?.querySelector('input[type=file]');
      if (input) (input as HTMLInputElement).click();
    });
    return;
  }
  item.x = x;
  item.y = y;
  addNode(item);
}

function handleSmartUploadSuccess({
  url,
  name,
}: {
  name: string;
  url: string;
}) {
  if (pendingNode.value) {
    const { item, event } = pendingNode.value;
    const offsetX = item.__offsetX || 0;
    const offsetY = item.__offsetY || 0;
    const x = event.pageX - offsetX;
    const y = event.pageY - offsetY;
    if (!item.data) item.data = {};
    item.data.url = formatProcessUrl(url);
    item.data.fileName = name;
    item.x = x;
    item.y = y;
    addNode(item);
    pendingNode.value = null;
    uploadType.value = '';
  }
}

function handleSmartUploadError(_file?: File) {
  ElMessage.error($t('wcm.uploadFailedOrTypeError'));
  pendingNode.value = null;
  uploadType.value = '';
}

function cancelUpload() {
  showUploadModal.value = false;
  pendingNode.value = null;
  uploadType.value = '';
  uploadFile.value = null;
}

async function customRequest({
  file,
  onSuccess,
  onError,
}: {
  file: File;
  onError: (e: unknown) => void;
  onSuccess: (response: any, file: File) => void;
}) {
  uploadLoading.value = true;
  try {
    setTimeout(() => {
      const fakeUrl = URL.createObjectURL(file);
      uploadFile.value = {
        url: fakeUrl,
        name: file.name,
      };
      onSuccess({ data: { fileUrl: fakeUrl } }, file);
      uploadLoading.value = false;
    }, 1000);
  } catch (e) {
    onError(e);
    uploadLoading.value = false;
  }
}

function handleUploadChange(info: any) {
  if (info.file.status === 'done' && uploadFile.value && pendingNode.value) {
    const { item, event } = pendingNode.value;
    const offsetX = item.__offsetX || 0;
    const offsetY = item.__offsetY || 0;
    const x = event.pageX - offsetX;
    const y = event.pageY - offsetY;
    item.url = uploadFile.value.url;
    item.fileName = uploadFile.value.name;
    const sidebar = dragSidebarRef.value as {
      nodeConfig?: (
        dragItem: Record<string, any>,
        px: number,
        py: number,
      ) => Record<string, any>;
    } | null;
    const nodeConfig = sidebar?.nodeConfig?.(item, x, y);
    if (nodeConfig) {
      addNode(nodeConfig);
    }
    pendingNode.value = null;
    uploadType.value = '';
    uploadFile.value = null;
  } else if (info.file.status === 'error') {
    ElMessage.error($t('wcm.uploadFailed'));
    pendingNode.value = null;
    uploadType.value = '';
    uploadFile.value = null;
  }
}

function setupContextMenu() {
  if (!graph.value) return;

  graph.value.on('node:contextmenu', ({ e, node }: any) => {
    e.preventDefault();
    if (!isExecuting.value && !currentSelectedTask.value) {
      showContextMenu(e, 'node', node);
    }
  });
  graph.value.on('edge:contextmenu', ({ e, edge }: any) => {
    e.preventDefault();
    if (!isExecuting.value && !currentSelectedTask.value) {
      showContextMenu(e, 'edge', edge);
    }
  });
  graph.value.on('blank:contextmenu', ({ e }: any) => {
    e.preventDefault();
    hideContextMenu();
  });
  document.addEventListener('click', hideContextMenu);
}

function showContextMenu(event: MouseEvent, type: string, item: any) {
  contextMenu.value = {
    visible: true,
    x: event.clientX,
    y: event.clientY,
    targetType: type,
    targetItem: item,
  };
}

function hideContextMenu() {
  contextMenu.value.visible = false;
}

function handleDelete(deleteData: { item: any; type: string }) {
  const { type, item } = deleteData;
  if (type === 'node') {
    deleteNode(item);
  } else if (type === 'edge') {
    deleteEdge(item);
  }
}

function deleteNode(node: any) {
  if (!node || !graph.value) return;

  const nodeData = node.getData() || {};
  if (nodeData && nodeData.id) {
    const index = droppedComponents.value.findIndex(
      (comp) => comp.id === nodeData.id,
    );
    if (index !== -1) {
      droppedComponents.value.splice(index, 1);
    }
    clearWidgetConnections(nodeData.id);
  }
  graph.value.removeNode(node);
  selectedIdx.value = null;
}

function clearWidgetConnections(deletedWidgetId: string) {
  if (!graph.value) return;

  try {
    const allNodes = graph.value.getNodes();

    allNodes.forEach((node) => {
      const nodeData = node.getData() || {};

      if (nodeData.workflowRequest && Array.isArray(nodeData.workflowRequest)) {
        let needUpdate = false;

        nodeData.workflowRequest.forEach((param: any) => {
          if (param.type === 'widget') {
            if (param.mode === 'array') {
              if (
                param.connectedWidgets &&
                Array.isArray(param.connectedWidgets)
              ) {
                const filteredWidgets = param.connectedWidgets.filter(
                  (widget: any) => widget.id !== deletedWidgetId,
                );
                if (filteredWidgets.length !== param.connectedWidgets.length) {
                  param.connectedWidgets = filteredWidgets;
                  param.widgetValue = param.widgetValue
                    ? param.widgetValue.filter(
                        (value: any) => value !== deletedWidgetId,
                      )
                    : [];
                  if (
                    param.connectedWidget &&
                    param.connectedWidget.id === deletedWidgetId
                  ) {
                    param.connectedWidget = null;
                  }
                  needUpdate = true;
                }
              }
            } else if (
              param.connectedWidget &&
              param.connectedWidget.id === deletedWidgetId
            ) {
              param.connectedWidget = null;
              param.widgetValue = [];
              param.connectedWidgets = [];
              needUpdate = true;
            }
          }
        });

        if (needUpdate) {
          node.setData(nodeData);
          nextTick(() => {
            updateAllConnectionPointStyles(node);
          });
        }
      }
    });
  } catch (error) {
    console.error('清理小部件连接引用失败:', error);
  }
}

function updateAllConnectionPointStyles(node: any) {
  try {
    const nodeData = node.getData() || {};

    if (nodeData.workflowRequest && Array.isArray(nodeData.workflowRequest)) {
      nodeData.workflowRequest.forEach((param: any) => {
        if (param.type === 'widget') {
          const paramId = param.id;
          const hasConnection =
            (param.connectedWidget &&
              Object.keys(param.connectedWidget).length > 0) ||
            (param.connectedWidgets && param.connectedWidgets.length > 0);
          updateConnectionPointStyle(node, paramId, hasConnection);
        }
      });
    }
  } catch (error) {
    console.error('更新连接点样式失败:', error);
  }
}

function deleteEdge(edge: any) {
  if (!edge || !graph.value) return;
  clearEdgeConnections(edge);
  resetNodeConnectionState(edge);
  graph.value.removeEdge(edge);
}

function resetNodeConnectionState(edge: any) {
  try {
    const sourceNode = edge.getSourceNode();
    const targetNode = edge.getTargetNode();
    const targetPort = edge.getTargetPortId();

    if (sourceNode && targetNode) {
      const sourceData = sourceNode.getData() || {};
      const targetData = targetNode.getData() || {};

      if (sourceData.target) {
        delete sourceData.target;
        sourceNode.setData(sourceData);
      }

      if (targetData.source) {
        delete targetData.source;
        targetNode.setData(targetData);
      }
    }

    if (targetNode && targetPort && targetPort.startsWith('widget-')) {
      const paramId = targetPort.replace('widget-', '');
      updateConnectionPointStyle(targetNode, paramId, false);
    }
  } catch (error) {
    console.error('重置节点连接状态失败:', error);
  }
}

function clearEdgeConnections(edge: any) {
  try {
    const sourceNode = edge.getSourceNode();
    const targetNode = edge.getTargetNode();
    const sourcePort = edge.getSourcePortId();
    const targetPort = edge.getTargetPortId();

    if (targetNode && targetPort && targetPort.startsWith('widget-')) {
      removeWidgetFromParam(targetNode, targetPort, sourceNode);
    }

    if (sourceNode && sourcePort && sourcePort.startsWith('widget-')) {
      removeWidgetFromParam(sourceNode, sourcePort, targetNode);
    }
  } catch (error) {
    console.error('清理连线连接状态失败:', error);
  }
}

function removeWidgetFromParam(
  configNode: any,
  portId: string,
  widgetNode: any,
) {
  try {
    const configData = configNode.getData() || {};
    if (!configData?.workflowRequest) return;
    const paramId = portId.replace('widget-', '');
    const widgetId = widgetNode.id;
    const updatedConfigData = { ...configData };
    updatedConfigData.workflowRequest = [...configData.workflowRequest];
    const paramIndex = updatedConfigData.workflowRequest.findIndex(
      (p: any) => p.id === paramId,
    );
    if (paramIndex !== -1) {
      const currentParam = updatedConfigData.workflowRequest[paramIndex];
      if (currentParam.mode === 'array') {
        if (
          currentParam.connectedWidgets &&
          Array.isArray(currentParam.connectedWidgets)
        ) {
          currentParam.connectedWidgets = currentParam.connectedWidgets.filter(
            (widget: any) => widget.id !== widgetId,
          );
        }
        if (
          currentParam.widgetValue &&
          Array.isArray(currentParam.widgetValue)
        ) {
          currentParam.widgetValue = currentParam.widgetValue.filter(
            (id: any) => id !== widgetId,
          );
        }
        if (
          currentParam.connectedWidget &&
          currentParam.connectedWidget.id === widgetId
        ) {
          currentParam.connectedWidget = null;
        }
      } else {
        currentParam.connectedWidgets = [];
        currentParam.connectedWidget = null;
        currentParam.widgetValue = [];
      }
      configNode.setData(updatedConfigData);
      triggerPortStyleUpdate(configNode, paramId);
    }
  } catch (error) {
    console.error('移除小部件失败:', error);
  }
}

function triggerPortStyleUpdate(node: any, paramId: string) {
  if (!graph.value) return;
  nextTick(() => {
    const nodeView = graph.value!.findViewByCell(node);
    const component = (nodeView as any)?.$refs?.nodeComponent;
    if (component) {
      if (component.forceUpdatePortStyle) {
        component.forceUpdatePortStyle(paramId);
      }
      if (component.updateAllPortStyles) {
        component.updateAllPortStyles();
      }
    }
  });
}

function addTaskToList(taskData: Record<string, any>) {
  const taskList = taskListRef.value as {
    addTask?: (data: Record<string, any>) => void;
  } | null;
  taskList?.addTask?.(taskData);
}

function updateTaskStatus(
  batchNo: string,
  status: string,
  actualTime?: string,
) {
  const taskList = taskListRef.value as {
    updateTaskStatus?: (no: string, s: string, time?: string) => void;
  } | null;
  taskList?.updateTaskStatus?.(batchNo, status, actualTime);
}

function generateNodeName(option: Record<string, any>) {
  const originalName =
    option.data?.componentName || option.componentName || '节点';
  const baseName = originalName.includes('#')
    ? originalName.split('#')[0]
    : originalName;
  const existingNames = graph.value
    ? graph.value
        .getNodes()
        .map((node) => {
          const nodeData = node.getData() || {};
          return nodeData.componentName || nodeData.name || '';
        })
        .filter((name) => name)
    : [];

  const sameBaseNames = existingNames
    .filter((name) => name.startsWith(`${baseName}#`))
    .map((name) => {
      const match = name.match(
        new RegExp(
          `^${baseName.replace(/[.*+?^${}()|[\]\\]/g, '\\$&')}#(\\d+)$`,
        ),
      );
      return match ? Number.parseInt(match[1], 10) : 0;
    })
    .filter((num) => !Number.isNaN(num))
    .sort((a, b) => a - b);

  let nextNumber = 1;
  for (const num of sameBaseNames) {
    if (num === nextNumber) {
      nextNumber++;
    } else {
      break;
    }
  }

  return `${baseName}#${nextNumber}`;
}

function updateNodeName(option: Record<string, any>, newName: string) {
  if (option.data) {
    option.data.componentName = newName;
  }
  option.componentName = newName;
}

function clearEditConfig() {
  editConfig.value = null;
}

function updateAllNodesStatus() {
  if (!graph.value) return;

  const nodes = graph.value.getNodes();
  const configurableNodes = nodes.filter(
    (node) =>
      node.shape === 'dag-dynamic-config' || node.shape === 'dag-textbox',
  );

  configurableNodes.forEach((node) => {
    const currentData = node.getData() || {};
    const updatedData = {
      ...currentData,
      isExecuting: isExecuting.value,
      hasSelectedTask: !!currentSelectedTask.value,
    };
    node.setData(updatedData);

    nextTick(() => {
      const nodeView = graph.value!.findViewByCell(node);
      if (nodeView && (nodeView as any).cellView) {
        (nodeView as any).cellView.forceUpdate();
      }
    });
  });
}

async function handleBackToPreviousCanvas() {
  try {
    await getTemplateDetail();
    await getCurrentExecution();
    graph.value?.cleanHistory();
    currentSelectedTask.value = null;
    showBackButton.value = false;
    clearGraphConfigError();

    if (taskListRef.value) {
      taskListRef.value.selectedTaskId = null;
    }

    nextTick(() => {
      updateAllNodesStatus();
    });

    ElMessage.success($t('wcm.returnToEditingCanvas'));
  } catch {
    ElMessage.error($t('wcm.returnToEditingCanvasFailed'));
  }
}

function saveCurrentCanvasState() {
  if (graph.value) {
    previousCanvasState.value = graph.value.toJSON();
  }
}

async function handleExecuteTemplate() {
  if (isExecuting.value) {
    ElMessage.warning($t('wcm.templateExecutingPleaseWait'));
    return;
  }

  if (!componentId.value) {
    ElMessage.warning($t('wcm.pleaseSaveTemplateFirst'));
    return;
  }

  clearGraphConfigError();

  try {
    const result: any = await postWcmTemplateExecuteFlowApi(componentId.value);
    getCurrentExecution();
    // 与旧项目 axios 拦截器一致：失败时拦截器已 message.error，此处不再二次提示
  } catch {
    // 旧项目同样不在 catch 里重复弹错
  }
}

async function getCurrentExecution() {
  if (!componentId.value) return;
  const response: any = await getWcmTemplateExecutionNowApi(componentId.value);
  if (response && response.data) {
    const currentStatus = response.data.executionStatus;
    isExecuting.value =
      currentStatus === 'IN_EXECUTION' || currentStatus === 'BE_EXECUTED';

    nextTick(() => {
      updateAllNodesStatus();
    });

    if (currentStatus === 'FAIL' && response.data.failureReason) {
      showGlobalError(response.data.failureReason);
    }

    if (response.data.execNowDetail) {
      updateNodesExecutionStatus(response.data.execNowDetail);
    }

    if (currentStatus === 'IN_EXECUTION' || currentStatus === 'BE_EXECUTED') {
      if (!executionTimer) {
        startExecutionTimer();
      }
    } else {
      clearExecutionTimer();
    }
  } else {
    clearExecutionTimer();
    isExecuting.value = false;
  }
}

function startExecutionTimer() {
  clearExecutionTimer();
  if (isExecuting.value) {
    executionTimer = setInterval(() => {
      getCurrentExecution();
    }, 5000);
  }
}

function clearExecutionTimer() {
  if (executionTimer) {
    clearInterval(executionTimer);
    executionTimer = null;
  }
}

function showGlobalError(errorMessage: string) {
  graphConfigContainerRef.value?.showError(errorMessage);
}

function updateNodesExecutionStatus(execNowDetail: any[]) {
  if (!graph.value || !execNowDetail) return;
  const nodes = graph.value.getNodes();
  const dynamicConfigNodes = nodes.filter(
    (node) => node.shape === 'dag-dynamic-config',
  );
  dynamicConfigNodes.forEach((node) => {
    const nodeData = { ...node.getData(), componentId: node.id };
    if (nodeData && nodeData.componentId) {
      const executionStatus = execNowDetail.find(
        (item) => item.id === nodeData.componentId,
      );
      if (executionStatus) {
        const updatedData = { ...nodeData, execNowDetail: [executionStatus] };
        node.setData(updatedData);
        nextTick(() => {
          const nodeView = graph.value!.findViewByCell(node);
          const component = (nodeView as any)?.$refs?.nodeComponent;
          if (component?.$forceUpdate) {
            component.$forceUpdate();
          }
        });
      }
    }
  });
}

async function handleCancelTask() {
  if (!componentId.value) {
    ElMessage.warning($t('wcm.pleaseSaveTemplateFirst'));
    return;
  }

  clearExecutionTimer();

  try {
    const result: any = await putWcmTemplateCancelApi(componentId.value);
    ElMessage.success($t('wcm.taskCancelled'));
    await getCurrentExecution();
    isExecuting.value = false;
    updateAllNodesStatus();
    graph.value?.cleanHistory();
    currentSelectedTask.value = null;
    if (taskListRef.value) {
      taskListRef.value.selectedTaskId = null;
    }
    saveCurrentCanvasState();
  } catch {
    /* error toasted by interceptor */
  }
}

function handleRefreshTaskList() {
  taskListRef.value?.refreshTaskList();
}

function validateWorkflowIntegrity() {
  if (!graph.value) return false;

  const nodes = graph.value.getNodes();
  const startNode = nodes.find(
    (node) => node.attrs?.label?.text === startNodeText.value,
  );
  if (!startNode) {
    return false;
  }

  const endNode = nodes.find(
    (node) => node.attrs?.label?.text === endNodeText.value,
  );
  if (!endNode) {
    return false;
  }

  const startOutgoingEdges = graph.value.getOutgoingEdges(startNode);
  if (!startOutgoingEdges || startOutgoingEdges.length === 0) {
    return false;
  }

  const endIncomingEdges = graph.value.getIncomingEdges(endNode);
  if (!endIncomingEdges || endIncomingEdges.length === 0) {
    return false;
  }

  if (!validatePortConnections()) {
    return false;
  }

  const isolatedNodes = nodes.filter((node) => {
    const nodeText = node.attrs?.label?.text;
    if (nodeText === startNodeText.value || nodeText === endNodeText.value) {
      return false;
    }
    const incomingEdges = graph.value!.getIncomingEdges(node);
    const outgoingEdges = graph.value!.getOutgoingEdges(node);
    return (
      (!incomingEdges || incomingEdges.length === 0) &&
      (!outgoingEdges || outgoingEdges.length === 0)
    );
  });

  if (isolatedNodes.length > 0) {
    return false;
  }

  return true;
}

function validatePortConnections() {
  if (!graph.value) return false;

  const nodes = graph.value.getNodes();
  const dynamicConfigNodes = nodes.filter(
    (node) => node.shape === 'dag-dynamic-config',
  );

  for (const node of dynamicConfigNodes) {
    const incomingEdges = graph.value.getIncomingEdges(node);
    const outgoingEdges = graph.value.getOutgoingEdges(node);

    if (!incomingEdges || incomingEdges.length === 0) {
      return false;
    }

    if (!outgoingEdges || outgoingEdges.length === 0) {
      return false;
    }

    const nodeData = node.getData() || {};
    const workflowRequest = nodeData.workflowRequest || [];
    for (const param of workflowRequest) {
      if (param.type === 'widget' && param.required) {
        const hasWidgetConnection = hasWidgetPortConnection(node, param.id);
        if (!hasWidgetConnection) {
          return false;
        }
      }
    }
  }

  return true;
}

function hasWidgetPortConnection(node: any, paramId: string) {
  if (!graph.value) return false;
  const edges = graph.value.getEdges();
  const widgetPortId = `widget-${paramId}`;
  return edges.some(
    (edge) =>
      edge.getTargetNode()?.id === node.id &&
      edge.getTargetPortId() === widgetPortId,
  );
}

function validateRequiredFields() {
  if (!graph.value) return false;

  const nodes = graph.value.getNodes();
  const dynamicConfigNodes = nodes.filter(
    (node) => node.shape === 'dag-dynamic-config',
  );

  for (const node of dynamicConfigNodes) {
    const nodeData = node.getData() || {};
    const workflowRequest = nodeData.workflowRequest || [];

    for (const param of workflowRequest) {
      if (param.required && isWorkflowParamValueEmpty(param)) {
        ElMessage.error(
          $t('wcm.paramRequired', {
            componentName: nodeData.componentName || nodeData.name,
            paramName: param.displayName || param.paramName,
          }),
        );
        return false;
      }
    }
  }

  return true;
}

async function validateBeforeSave() {
  await nextTick();
  if (!validateWorkflowIntegrity()) {
    ElMessage.error($t('wcm.unconnectedRequiredPorts'));
    return false;
  }

  if (!validateRequiredFields()) {
    return false;
  }

  return true;
}

watch(
  () => props.externalTemplateData,
  (newVal) => {
    if (newVal && graph.value) {
      renderExternalTemplateData(newVal);
    }
  },
  { deep: true, immediate: false },
);

watch(
  () => props.zoomLevel,
  (newVal) => {
    if (graph.value && newVal) {
      const scale = newVal / 100;
      graph.value.zoomTo(scale);
    }
  },
  { immediate: false },
);

watch(
  () => preferences.theme.mode,
  () => {
    applyFlowCanvasTheme();
    void refreshGraphLayout();
  },
);

onMounted(async () => {
  // 全量组件（翻译缓存），与旧项目 getTempDictConfig 一致，只请求一次
  await wcmTemplateStore.fetchSystemComponents();

  registerCustomNodes();
  initGraph();

  if (props.externalTemplateData) {
    renderExternalTemplateData(props.externalTemplateData);
  } else if (componentId.value) {
    getTemplateDetail();
    getCurrentExecution();
  } else {
    addDefaultNodes();
  }
});

onUnmounted(() => {
  document.removeEventListener('click', hideContextMenu);
  window.removeEventListener('connect-widget', onConnectWidgetEvent);
  clearExecutionTimer();
});

onDeactivated(() => {
  clearExecutionTimer();
});

defineExpose({
  validateBeforeSave,
  renderExternalTemplateData,
  getTemplateDetail,
  saveCurrentCanvasState,
  graph,
});
</script>

<template>
  <div class="flow-container">
    <GraphConfigContainer
      v-if="showOptions"
      ref="graphConfigContainerRef"
      :graph="graph"
      :template-data="templateData"
      :can-redo="canRedo"
      :can-undo="canUndo"
      :is-executing="isExecuting"
      :show-back-button="showBackButton"
      :has-selected-task="!!currentSelectedTask"
      :validate-before-save="validateBeforeSave"
      @back-to-previous-canvas="handleBackToPreviousCanvas"
      @execute-template="handleExecuteTemplate"
      @cancel-task="handleCancelTask"
      @refresh-task-list="handleRefreshTaskList"
      @refresh-template-detail="handleRefreshTemplateDetail"
    />

    <div id="container" class="main-layout">
      <div v-if="showOptions" class="left-sidebar">
        <DragSidebar
          ref="dragSidebarRef"
          :is-executing="isExecuting"
          :has-selected-task="!!currentSelectedTask"
          :is-edit-mode="!!componentId"
          @add-node="addNode"
          @change-drawer-visible="changeDrawerVisible"
        />
      </div>

      <div
        id="graph-container"
        class="center-canvas"
        @dragover.prevent
        @drop="onDrop"
      ></div>

      <ConfigPanel
        v-if="showOptions"
        :visible="visible"
        :edit-config="editConfig"
        @change-drawer-visible="changeDrawerVisible"
        @config-added="handleConfigAdded"
        @clear-edit-config="clearEditConfig"
      />
    </div>

    <SmartUpload
      v-if="showOptions"
      ref="smartUploadRef"
      :type="uploadType"
      :accept="uploadAccept"
      :on-success="handleSmartUploadSuccess"
      :on-error="handleSmartUploadError"
      style="display: none"
    />

    <ContextMenu
      v-if="showOptions"
      :visible="contextMenu.visible"
      :x="contextMenu.x"
      :y="contextMenu.y"
      :target-type="contextMenu.targetType"
      :target-item="contextMenu.targetItem"
      @delete="handleDelete"
      @close="hideContextMenu"
    />

    <TaskList
      v-if="showOptions && componentId"
      ref="taskListRef"
      :is-executing="isExecuting"
      @task-selected="handleTaskSelected"
    />

    <TeleportContainer />
  </div>
</template>

<style scoped>
.flow-container {
  width: 100%;
  height: 100%;
  min-height: 0;
  overflow: hidden;
  display: flex;
  flex-direction: column;
  box-sizing: border-box;
  padding-top: 8px;
  background-color: #fff;
}

.main-layout {
  display: flex;
  flex: 1 1 0;
  min-height: 0;
  overflow: hidden;
}

.left-sidebar {
  display: flex;
  flex-direction: column;
  flex-shrink: 0;
  width: 292px;
  min-width: 280px;
  max-width: 292px;
  min-height: 0;
  overflow: hidden;
  background-color: #f5f5f5;
  border-right: 1px solid #e0e0e0;
}

.left-sidebar :deep(.sidebar) {
  flex: 1;
  min-height: 0;
  height: auto;
}

.center-canvas,
#graph-container {
  flex: 1;
  height: 100%;
  position: relative;
  overflow: hidden;
  background: #fff;
}

/* X6 背景层保持透明，网格才能显示在画布上 */
:deep(.x6-graph-background) {
  background-color: transparent !important;
}

.canvas-container {
  width: 100%;
  height: 100%;
  position: relative;
}

:deep(.x6-edge) {
  transition: all 0.2s ease;
}

:deep(.x6-port-body) {
  transition: all 0.2s ease;
}

.workflow-executing {
  animation: executing-pulse 1.5s infinite;
}

.workflow-success {
  border: 3px solid #52c41a !important;
  box-shadow: 0 0 10px rgba(82, 196, 26, 0.3);
}

.workflow-error {
  border: 3px solid #ff4d4f !important;
  box-shadow: 0 0 10px rgba(255, 77, 79, 0.3);
}

@keyframes executing-pulse {
  0% {
    border-color: #1890ff;
    box-shadow: 0 0 5px rgba(24, 144, 255, 0.5);
  }
  50% {
    border-color: #40a9ff;
    box-shadow: 0 0 15px rgba(64, 169, 255, 0.8);
  }
  100% {
    border-color: #1890ff;
    box-shadow: 0 0 5px rgba(24, 144, 255, 0.5);
  }
}

.node-error-box {
  position: absolute;
  background: #fff2f0;
  border: 2px solid #ff4d4f;
  border-radius: 6px;
  padding: 12px;
  min-width: 200px;
  max-width: 300px;
  box-shadow: 0 4px 12px rgba(0, 0, 0, 0.15);
  z-index: 1000;
  font-family:
    -apple-system, BlinkMacSystemFont, 'Segoe UI', Roboto, 'Helvetica Neue',
    Arial, sans-serif;
}

.node-error-box .error-header {
  color: #ff4d4f;
  font-weight: bold;
  font-size: 14px;
  margin-bottom: 8px;
  border-bottom: 1px solid #ffccc7;
  padding-bottom: 4px;
}

.node-error-box .error-content {
  color: #434343;
  font-size: 13px;
  margin-bottom: 8px;
  line-height: 1.4;
  word-wrap: break-word;
}

.node-error-box .error-node {
  color: #8c8c8c;
  font-size: 12px;
  font-style: italic;
}

.workflow-status-indicator {
  position: fixed;
  top: 20px;
  right: 20px;
  background: #1890ff;
  color: white;
  padding: 8px 16px;
  border-radius: 20px;
  font-size: 14px;
  font-weight: 500;
  box-shadow: 0 2px 8px rgba(24, 144, 255, 0.3);
  z-index: 1001;
  animation: status-bounce 2s infinite;
}

.workflow-status-indicator.success {
  background: #52c41a;
  box-shadow: 0 2px 8px rgba(82, 196, 26, 0.3);
}

.workflow-status-indicator.error {
  background: #ff4d4f;
  box-shadow: 0 2px 8px rgba(255, 77, 79, 0.3);
}

@keyframes status-bounce {
  0%,
  20%,
  50%,
  80%,
  100% {
    transform: translateY(0);
  }
  40% {
    transform: translateY(-5px);
  }
  60% {
    transform: translateY(-3px);
  }
}

.canvas-disabled {
  pointer-events: none;
  opacity: 0.7;
  filter: grayscale(30%);
}

.canvas-disabled::after {
  content: '工作流执行中，画布已锁定';
  position: absolute;
  top: 50%;
  left: 50%;
  transform: translate(-50%, -50%);
  background: rgba(0, 0, 0, 0.7);
  color: white;
  padding: 20px 40px;
  border-radius: 8px;
  font-size: 16px;
  font-weight: 500;
  z-index: 999;
  pointer-events: none;
}

.fixed-error-message {
  position: absolute;
  top: -80px;
  left: 50%;
  transform: translateX(-50%);
  background: #fff2f0;
  border: 2px solid #ff4d4f;
  border-radius: 6px;
  padding: 12px;
  min-width: 250px;
  box-shadow: 0 4px 12px rgba(0, 0, 0, 0.15);
  z-index: 1000;
  font-family:
    -apple-system, BlinkMacSystemFont, 'Segoe UI', Roboto, 'Helvetica Neue',
    Arial, sans-serif;
}

.fixed-error-message::before {
  content: '执行异常';
  display: block;
  color: #ff4d4f;
  font-weight: bold;
  font-size: 14px;
  margin-bottom: 8px;
  border-bottom: 1px solid #ffccc7;
  padding-bottom: 4px;
}

.fixed-error-message::after {
  content: '调用ComfyUI画图失败: java.net.SocketTimeoutException: Connect timed out';
  display: block;
  color: #434343;
  font-size: 13px;
  margin-bottom: 8px;
  line-height: 1.4;
  word-wrap: break-word;
}
</style>

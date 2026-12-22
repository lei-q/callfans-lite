import { createBackendClient } from '#/api/request';

/** AI 异常处理（Lite 本机后端 /lite/ai/incidents） */
const client = createBackendClient('/lite/ai/incidents');

export interface AiIncidentContext {
  message: string;
  pagePath?: string;
  pageTitle?: string;
  method?: string;
  apiPath?: string;
  httpStatus?: number;
  bizCode?: string;
  requestId?: string;
  params?: Record<string, any>;
  clientLogs?: string[];
  time?: string;
}

export interface AiIncidentPending {
  id: string;
  tool: string;
  details: Record<string, string>;
  args: Record<string, any>;
}

export interface AiIncidentStep {
  tool: string;
  ok: boolean;
  message: string;
}

export interface AiIncidentNextStep {
  type?: string;
  title?: string;
  detail?: string;
  action?: string;
}

export interface AiIncidentRecommendation {
  type?: string;
  confidence?: string;
  title?: string;
  reason?: string;
  action?: string;
  expected?: string;
  fallback?: string;
}

export interface AiIncidentReport {
  status: string;
  reasonCategory: string;
  reasonDetail: string;
  rootCause: string;
  summary: string;
  actions: string[];
  verification: string;
  suggestions: string[];
  classification?: string;
  codeBugEvidence?: string;
  nextSteps?: AiIncidentNextStep[];
  recommendations?: AiIncidentRecommendation[];
}

export interface AiIncidentAutoFix {
  attempted?: boolean;
  success?: boolean;
  reason?: string;
  message?: string;
  at?: string;
}

export interface AiIncident {
  id: number;
  createdAt: string;
  updatedAt?: string;
  operatorName?: string;
  pagePath?: string;
  pageTitle?: string;
  apiMethod?: string;
  apiPath?: string;
  httpStatus?: null | number;
  bizCode?: string;
  requestId?: string;
  errorMessage?: string;
  notConfigured?: boolean;
  message?: string;
  purchaseUrl?: string;
  status: 'FAILED' | 'NEED_CONFIRM' | 'PROCESSING' | 'RESOLVED' | 'UNRESOLVED' | string;
  reasonCategory?: string;
  reasonDetail?: string;
  summary?: string;
  rootCause?: string;
  reportMarkdown?: string;
  report?: AiIncidentReport;
  simpleSummary?: string;
  simpleReportMarkdown?: string;
  steps?: AiIncidentStep[];
  pending?: AiIncidentPending[];
  modelName?: string;
  costMs?: null | number;
  resolvedBy?: string;
  userFeedback?: string;
  userFeedbackNote?: string;
  falsePositive?: boolean;
  classification?: string;
  errorContext?: Record<string, any>;
  backendContext?: Record<string, any>;
  conversationId?: string;
  autoFix?: AiIncidentAutoFix;
}

export interface AiIncidentPage {
  current: number;
  records: AiIncident[];
  size: number;
  total: number;
}

export interface AiIncidentStats {
  overview: {
    total: number;
    resolved: number;
    unresolved: number;
    failed: number;
    needConfirm: number;
    processing: number;
    falsePositive: number;
    today: number;
    avgCostMs: number;
    resolvedRate: number;
  };
  byStatus: Array<{ status?: string; k?: string; count?: number; c?: number }>;
  byReason: Array<{ reason_category: string; count: number }>;
  byPage: Array<{ page_path: string; count: number; unresolved: number }>;
  byDay: Array<{ date: string; count: number; resolved: number }>;
}

const unwrap = (r: any) => r?.data ?? r;

export async function submitAiIncident(context: AiIncidentContext): Promise<AiIncident> {
  return unwrap(await client.post('', context, { timeout: 220_000 }));
}

export async function confirmAiIncident(id: number, actionId: string, approve: boolean): Promise<AiIncident> {
  return unwrap(await client.post(`/${id}/confirm`, { actionId, approve }, { timeout: 220_000 }));
}

export async function getAiIncidentDetail(id: number): Promise<AiIncident> {
  return unwrap(await client.get(`/${id}`));
}

export async function getAiIncidentPage(params: {
  current?: number;
  size?: number;
  status?: string;
  reasonCategory?: string;
  keyword?: string;
  from?: string;
  to?: string;
}): Promise<AiIncidentPage> {
  return unwrap(await client.get('', { params }));
}

export async function getAiIncidentStats(days = 7): Promise<AiIncidentStats> {
  return unwrap(await client.get('/stats', { params: { days } }));
}

export async function directFixAiIncident(id: number): Promise<AiIncident> {
  return unwrap(await client.post(`/${id}/fix`, {}, { timeout: 220_000 }));
}

export async function reanalyzeAiIncident(id: number): Promise<AiIncident> {
  return unwrap(await client.post(`/${id}/reanalyze`, {}, { timeout: 220_000 }));
}

export async function submitAiIncidentFeedback(
  id: number,
  body: {
    feedback: 'FALSE_POSITIVE' | 'RESOLVED' | 'UNRESOLVED';
    note?: string;
    reasonCategory?: string;
    reasonDetail?: string;
  },
): Promise<AiIncident> {
  return unwrap(await client.post(`/${id}/feedback`, body));
}

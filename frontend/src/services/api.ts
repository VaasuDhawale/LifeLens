const DEFAULT_TIMEOUT_MS = 10_000;
export const MAX_QUERY_LENGTH = 500;

export type SearchMode = "exact" | "keyword" | "hybrid" | "semantic";
export type BackendSearchResult = { path: string; score?: number; title?: string | null; snippet?: string | null; metadata?: Record<string, unknown> };
export type BackendSearchResponse = { query: string; results: BackendSearchResult[]; count: number };
export type MatchExplanation = { matchedKeywords: string[]; filenameMatch: boolean; contentMatch: boolean; keywordScore: number | null; semanticSimilarity: number | null; finalScore: number | null; occurrenceCount: number; searchMode: string; summary: string };
export type SearchResult = { id: string; fileName: string; fileType: string; filePath: string; previewUrl: string | null; score: number | null; snippet: string; metadata: Record<string, unknown>; matchExplanation: MatchExplanation };
export type HealthResponse = { status: string; app_name: string; version: string; environment: string };
export type IndexingStatusResponse = { state: "idle" | "running" | "paused" | "error"; indexed_files: number; pending_files: number; index_location: string };
export type IndexingResponse =
  | { status: "accepted" }
  | { status: "completed"; summary: { scanned_files: number; indexed_files: number; skipped_files: number; failed_files: number } };
export type BackendCapabilities = {
  library: boolean;
  upload: boolean;
  remove: boolean;
  visualText: boolean;
  visualImage: boolean;
};
export type IndexedFile = { path: string; file_name: string; file_type: string; indexed: boolean; size_bytes: number | null; modified_at: string | null; metadata: Record<string, unknown> };
export type FileListResponse = { files: IndexedFile[]; count: number };
export type FileCluster = { title: string; files: { path: string; file_name: string; file_type: string; metadata: Record<string, unknown> }[]; size: number; average_similarity: number; source: string };
export type ClusterResponse = { clusters: FileCluster[]; count: number };

export class ApiError extends Error {
  constructor(message: string, readonly kind: "validation" | "http" | "network" | "timeout", readonly status?: number, readonly detail?: unknown) {
    super(message);
    this.name = "ApiError";
  }
}

const configuredBaseUrl = import.meta.env.MODE === "windows" ? "" : import.meta.env.VITE_API_BASE_URL?.trim() || "";
export const API_BASE_URL = normalizeBaseUrl(configuredBaseUrl);
function normalizeBaseUrl(value: string) {
  if (!value || value === "/") return "";
  if (value.startsWith("/") && !value.startsWith("//") && !value.includes("\\")) {
    return value.replace(/\/$/, "");
  }
  const url = new URL(value);
  if (!["http:", "https:"].includes(url.protocol) || url.username || url.password || url.search || url.hash) {
    throw new Error("VITE_API_BASE_URL must be an HTTP(S) URL or a same-origin path.");
  }
  return url.toString().replace(/\/$/, "");
}
function apiUrl(path: string) { return `${API_BASE_URL}${path}`; }

type RequestOptions = RequestInit & { timeoutMs?: number };

async function request<TResponse>(path: string, options: RequestOptions = {}): Promise<TResponse> {
  const { timeoutMs = DEFAULT_TIMEOUT_MS, signal: callerSignal, headers: inputHeaders, ...init } = options;
  const controller = new AbortController();
  let timedOut = false;
  const timeout = window.setTimeout(() => { timedOut = true; controller.abort(); }, timeoutMs);
  const abortFromCaller = () => controller.abort();
  callerSignal?.addEventListener("abort", abortFromCaller, { once: true });
  if (callerSignal?.aborted) controller.abort();
  try {
    const response = await fetch(apiUrl(path), { ...init, headers: new Headers(inputHeaders), signal: controller.signal });
    if (!response.ok) {
      const payload = await response.json().catch(() => null);
      const detail = payload && typeof payload === "object" ? (payload as { detail?: unknown }).detail : null;
      throw new ApiError(describeApiError(detail, response.status), response.status === 422 ? "validation" : "http", response.status, detail);
    }
    if (response.status === 204) return undefined as TResponse;
    try {
      return await response.json() as TResponse;
    } catch (error) {
      if (controller.signal.aborted) throw error;
      throw new ApiError("The backend returned an unexpected response.", "http", response.status);
    }
  } catch (error) {
    if (error instanceof ApiError || callerSignal?.aborted) throw error;
    if (timedOut) throw new ApiError("The backend took too long to respond. Please try again.", "timeout");
    throw new ApiError("Cannot reach the local backend. Check that it is running and try again.", "network");
  } finally {
    window.clearTimeout(timeout);
    callerSignal?.removeEventListener("abort", abortFromCaller);
  }
}

function describeApiError(detail: unknown, status: number) {
  if (typeof detail === "string" && detail.trim()) return detail;
  if (Array.isArray(detail)) return "Please correct the request values and try again.";
  return `Request failed (${status}).`;
}
function requestJson<TResponse>(path: string, options: RequestOptions = {}) {
  const headers = new Headers(options.headers);
  headers.set("Content-Type", "application/json");
  return request<TResponse>(path, { ...options, headers });
}

export async function searchFiles(query: string, signal?: AbortSignal, threshold = 0.45, mode: SearchMode = "hybrid", limit = 24, fileTypes: string[] = []) {
  const payload = await requestJson<BackendSearchResponse>("/api/v1/search", { method: "POST", signal, timeoutMs: 120_000, body: JSON.stringify({ query, threshold, mode, limit, file_types: fileTypes }) });
  return { ...payload, results: payload.results.map(normalizeSearchResult) };
}
export async function getBackendCapabilities(signal: AbortSignal): Promise<BackendCapabilities> {
  const { paths } = await request<{ paths: Record<string, Record<string, unknown>> }>("/openapi.json", { signal });
  return {
    library: Boolean(paths["/api/v1/files"]?.get),
    upload: Boolean(paths["/api/v1/files/upload"]?.post),
    remove: Boolean(paths["/api/v1/files"]?.delete),
    visualText: Boolean(paths["/api/v1/search/visual"]?.get),
    visualImage: Boolean(paths["/api/v1/search/visual/image"]?.post),
  };
}

export function getHealth(signal?: AbortSignal) { return request<HealthResponse>("/api/v1/health", { signal, timeoutMs: 3_500 }); }
export function getIndexingStatus(signal?: AbortSignal) { return request<IndexingStatusResponse>("/api/v1/index/status", { signal, timeoutMs: 3_500 }); }
export function indexPath(path: string, recursive = true) { return requestJson<IndexingResponse>("/api/v1/index/path", { method: "POST", body: JSON.stringify({ path, recursive }), timeoutMs: 120_000 }); }
export function listFiles(limit = 100, offset = 0, signal?: AbortSignal) { return request<FileListResponse>(`/api/v1/files?${new URLSearchParams({ limit: String(limit), offset: String(offset) })}`, { signal }); }
export function getFileMetadata(path: string, signal?: AbortSignal) { return request<IndexedFile>(`/api/v1/files/metadata?${new URLSearchParams({ path })}`, { signal }); }
export function removeFileFromIndex(path: string) { return request<{ path: string; removed_from_index: boolean; source_deleted: false }>(`/api/v1/files?${new URLSearchParams({ path })}`, { method: "DELETE" }); }
export function uploadFile(file: File) { const body = new FormData(); body.set("upload", file); return request<{ status: "indexed"; file: IndexedFile }>("/api/v1/files/upload", { method: "POST", body, timeoutMs: 120_000 }); }
export function getClusters(signal?: AbortSignal, threshold = 0.72, minSize = 2, limit = 8) { return request<ClusterResponse>(`/api/v1/clusters?${new URLSearchParams({ threshold: String(threshold), min_size: String(minSize), limit: String(limit) })}`, { signal }); }
export async function searchVisualText(query: string, signal?: AbortSignal) {
  const data = await request<BackendSearchResponse>(`/api/v1/search/visual?${new URLSearchParams({ q: query })}`, { signal, timeoutMs: 120_000 });
  return data.results.map(normalizeSearchResult);
}

export async function searchVisualImage(file: File, signal?: AbortSignal) {
  const body = new FormData();
  body.set("upload", file);
  const data = await request<BackendSearchResponse>("/api/v1/search/visual/image", { method: "POST", body, signal, timeoutMs: 120_000 });
  return data.results.map(normalizeSearchResult);
}
export function getPreviewUrl(filePath: string, download = false) {
  const url = new URL(apiUrl("/api/v1/files/preview"), window.location.origin);
  url.searchParams.set("path", filePath);
  if (download) url.searchParams.set("download", "true");
  return url.toString();
}
export function isPreviewableFileType(fileType: string) { return ["image", "pdf", "text"].includes(fileType); }

function normalizeSearchResult(result: BackendSearchResult): SearchResult {
  const filePath = String(result.path || ""); const metadata = result.metadata || {}; const fileName = String(result.title || metadata.file_name || getFileName(filePath)); const fileType = getFileType(filePath, metadata); const score = typeof result.score === "number" ? result.score : null; const matchExplanation = normalizeMatchExplanation(metadata, score);
  return { id: `${filePath}-${score ?? "scoreless"}`, fileName, fileType, filePath, previewUrl: fileType === "image" ? getPreviewUrl(filePath) : null, score, snippet: result.snippet || "", metadata, matchExplanation };
}
function normalizeMatchExplanation(metadata: Record<string, unknown>, fallbackScore: number | null): MatchExplanation {
  const nestedExplanation = isRecord(metadata.match_explanation) ? metadata.match_explanation : {}; const source = { ...metadata, ...nestedExplanation }; const matchedKeywords = Array.isArray(source.matched_keywords) ? source.matched_keywords.map(String).filter(Boolean) : []; const filenameMatch = Boolean(source.filename_match); const contentMatch = Boolean(source.content_match); const semanticSimilarity = readNumeric(source.semantic_similarity); const keywordScore = readNumeric(source.keyword_score); const finalScore = readNumeric(source.final_score) ?? fallbackScore; const occurrenceCount = Math.max(0, Math.round(readNumeric(source.occurrence_count) ?? 0)); const searchMode = String(source.search_mode || "hybrid");
  return { matchedKeywords, filenameMatch, contentMatch, keywordScore, semanticSimilarity, finalScore, occurrenceCount, searchMode, summary: buildMatchSummary({ matchedKeywords, filenameMatch, contentMatch, semanticSimilarity, occurrenceCount, searchMode }) };
}
function buildMatchSummary({ matchedKeywords, filenameMatch, contentMatch, semanticSimilarity, occurrenceCount, searchMode }: Pick<MatchExplanation, "matchedKeywords" | "filenameMatch" | "contentMatch" | "semanticSimilarity" | "occurrenceCount" | "searchMode">) {
  const reasons: string[] = []; if (filenameMatch) reasons.push("filename contains query keywords"); if (contentMatch) reasons.push("extracted content contains query keywords"); if (semanticSimilarity !== null && semanticSimilarity > 0) reasons.push(`Semantic similarity ${semanticSimilarity.toFixed(2)}`); if (matchedKeywords.length > 0) reasons.push(`${matchedKeywords.length} matched keyword${matchedKeywords.length === 1 ? "" : "s"}`); if (occurrenceCount > 0) reasons.push(`${occurrenceCount} exact occurrence${occurrenceCount === 1 ? "" : "s"}`); return reasons.length ? reasons.join("; ") : `${searchMode} ranking signals matched this file`;
}
function readNumeric(value: unknown) { return typeof value === "number" && Number.isFinite(value) ? value : null; }
function isRecord(value: unknown): value is Record<string, unknown> { return Boolean(value) && typeof value === "object" && !Array.isArray(value); }
function getFileName(filePath: string) { return filePath.split(/[\\/]/).pop() || filePath || "Untitled file"; }
function getExtension(filePath: string) { const parts = getFileName(filePath).split("."); return parts.length > 1 ? String(parts.pop()).toLowerCase() : ""; }
function getFileType(filePath: string, metadata: Record<string, unknown>) { const explicitType = metadata.file_type || metadata.type; if (explicitType) return normalizeType(String(explicitType)); const extension = getExtension(filePath); if (["png", "jpg", "jpeg", "webp", "gif", "bmp", "tif", "tiff", "ppm"].includes(extension)) return "image"; if (["mp4", "mov", "mkv", "avi", "webm"].includes(extension)) return "video"; if (extension === "pdf" || extension === "docx") return extension; if (["txt", "md", "csv", "json", "log"].includes(extension)) return "text"; return extension || "file"; }
function normalizeType(type: string) { const normalized = type.toLowerCase(); return normalized === "note" || normalized === "document" ? "text" : normalized; }

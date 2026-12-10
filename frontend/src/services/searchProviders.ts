import {
  getBackendCapabilities,
  getHealth,
  getIndexingStatus,
  getPreviewUrl,
  searchFiles,
  searchVisualImage,
  searchVisualText,
  type SearchMode,
  type SearchResult,
} from "./api.ts";

export type SourceDevice = "desktop" | "laptop" | "android";

export type SharedSearchQuery = {
  query: string;
  mode: SearchMode | "visual_text" | "visual_image";
  limit: number;
  threshold: number;
  fileTypes: string[];
};

export type SharedMatchEvidence = {
  matchedKeywords: string[];
  filenameMatch: boolean;
  contentMatch: boolean;
  keywordScore: number | null;
  semanticSimilarity: number | null;
  visualSimilarity: number | null;
  occurrenceCount: number;
  summary: string;
};

export type SharedPreviewReference = {
  previewUrl: string | null;
  downloadUrl: string | null;
  opaqueFileId: string | null;
  previewable: boolean;
};

export type SharedRankingInfo = {
  score: number | null;
  searchMode: string;
  matchSources: string[];
};

export type SharedSearchResult = {
  fileId: string;
  fileName: string;
  fileType: string;
  sourceDevice: SourceDevice;
  snippet: string;
  evidence: SharedMatchEvidence;
  preview: SharedPreviewReference;
  ranking: SharedRankingInfo;
};

export type ProviderCapabilityStatus = {
  available: boolean;
  sourceDevice: SourceDevice;
  offlineCapable: boolean;
  readOnly: boolean;
  supportsExact: boolean;
  supportsKeyword: boolean;
  supportsSemantic: boolean;
  supportsHybrid: boolean;
  supportsVisualText: boolean;
  supportsVisualImage: boolean;
  indexedFiles: number;
  reason?: string;
};

export interface SearchProvider {
  readonly sourceDevice: SourceDevice;
  getCapabilityStatus(signal?: AbortSignal): Promise<ProviderCapabilityStatus>;
  search(request: SharedSearchQuery, signal?: AbortSignal): Promise<SharedSearchResult[]>;
}

function toSharedResult(result: SearchResult, sourceDevice: SourceDevice): SharedSearchResult {
  const visualSim =
    typeof result.metadata.visual_similarity === "number" ? result.metadata.visual_similarity : null;
  const matchSources = Array.isArray(result.metadata.match_sources)
    ? result.metadata.match_sources.map(String)
    : [];

  return {
    fileId: result.id,
    fileName: result.fileName,
    fileType: result.fileType,
    sourceDevice,
    snippet: result.snippet,
    evidence: {
      matchedKeywords: result.matchExplanation.matchedKeywords,
      filenameMatch: result.matchExplanation.filenameMatch,
      contentMatch: result.matchExplanation.contentMatch,
      keywordScore: result.matchExplanation.keywordScore,
      semanticSimilarity: result.matchExplanation.semanticSimilarity,
      visualSimilarity: visualSim,
      occurrenceCount: result.matchExplanation.occurrenceCount,
      summary: result.matchExplanation.summary,
    },
    preview: {
      previewUrl: result.previewUrl ?? (result.filePath ? getPreviewUrl(result.filePath) : null),
      downloadUrl: result.filePath ? getPreviewUrl(result.filePath, true) : null,
      opaqueFileId: null,
      previewable: ["image", "pdf", "text"].includes(result.fileType),
    },
    ranking: {
      score: result.score,
      searchMode: result.matchExplanation.searchMode,
      matchSources,
    },
  };
}

/**
 * Local desktop provider backed by the localhost FastAPI service.
 */
export class DesktopLocalSearchProvider implements SearchProvider {
  readonly sourceDevice: SourceDevice = "desktop";

  async getCapabilityStatus(signal?: AbortSignal): Promise<ProviderCapabilityStatus> {
    try {
      const [health, indexStatus, caps] = await Promise.all([
        getHealth(signal),
        getIndexingStatus(signal),
        getBackendCapabilities(signal ?? new AbortController().signal),
      ]);
      const available = health.status === "ok";
      return {
        available,
        sourceDevice: this.sourceDevice,
        offlineCapable: true,
        readOnly: false,
        supportsExact: available,
        supportsKeyword: available,
        supportsSemantic: available,
        supportsHybrid: available,
        supportsVisualText: caps.visualText,
        supportsVisualImage: caps.visualImage,
        indexedFiles: indexStatus.indexed_files,
      };
    } catch {
      return {
        available: false,
        sourceDevice: this.sourceDevice,
        offlineCapable: true,
        readOnly: false,
        supportsExact: false,
        supportsKeyword: false,
        supportsSemantic: false,
        supportsHybrid: false,
        supportsVisualText: false,
        supportsVisualImage: false,
        indexedFiles: 0,
        reason: "Local backend unreachable.",
      };
    }
  }

  async search(request: SharedSearchQuery, signal?: AbortSignal): Promise<SharedSearchResult[]> {
    if (request.mode === "visual_text") {
      const results = await searchVisualText(request.query, signal);
      return results.map((item) => toSharedResult(item, this.sourceDevice));
    }
    if (request.mode === "visual_image") {
      throw new Error("Use searchVisualImage(file) for image-to-image queries.");
    }
    const response = await searchFiles(
      request.query,
      signal,
      request.threshold,
      request.mode,
      request.limit,
      request.fileTypes,
    );
    return response.results.map((item) => toSharedResult(item, this.sourceDevice));
  }

  async searchByImage(file: File, signal?: AbortSignal): Promise<SharedSearchResult[]> {
    const results = await searchVisualImage(file, signal);
    return results.map((item) => toSharedResult(item, this.sourceDevice));
  }
}

/**
 * Contract for the future on-device Android local search provider (Kotlin/ONNX/SQLite).
 * Runs 100% offline on phone storage without depending on the laptop backend.
 */
export class AndroidLocalSearchProvider implements SearchProvider {
  readonly sourceDevice: SourceDevice = "android";

  async getCapabilityStatus(): Promise<ProviderCapabilityStatus> {
    return {
      available: false,
      sourceDevice: this.sourceDevice,
      offlineCapable: true,
      readOnly: false,
      supportsExact: false,
      supportsKeyword: false,
      supportsSemantic: false,
      supportsHybrid: false,
      supportsVisualText: false,
      supportsVisualImage: false,
      indexedFiles: 0,
      reason: "Android on-device search engine will be implemented in the APK phase.",
    };
  }

  async search(): Promise<SharedSearchResult[]> {
    throw new Error("AndroidLocalSearchProvider is not active in the desktop web build.");
  }
}

/**
 * Contract for querying the paired laptop over an authenticated private-network link.
 */
export class LaptopRemoteSearchProvider implements SearchProvider {
  readonly sourceDevice: SourceDevice = "laptop";

  constructor(
    private readonly baseUrl: string,
    private readonly bearerToken: string,
  ) {}

  async getCapabilityStatus(signal?: AbortSignal): Promise<ProviderCapabilityStatus> {
    if (!this.baseUrl || !this.bearerToken) {
      return {
        available: false,
        sourceDevice: this.sourceDevice,
        offlineCapable: false,
        readOnly: true,
        supportsExact: false,
        supportsKeyword: false,
        supportsSemantic: false,
        supportsHybrid: false,
        supportsVisualText: false,
        supportsVisualImage: false,
        indexedFiles: 0,
        reason: "Laptop pairing credentials are not configured.",
      };
    }
    const response = await fetch(`${this.baseUrl.replace(/\/$/, "")}/api/v1/remote/search?q=ping&limit=1`, {
      headers: { Authorization: `Bearer ${this.bearerToken}` },
      signal,
    });
    const available = response.ok;
    return {
      available,
      sourceDevice: this.sourceDevice,
      offlineCapable: false,
      readOnly: true,
      supportsExact: available,
      supportsKeyword: available,
      supportsSemantic: available,
      supportsHybrid: available,
      supportsVisualText: available,
      supportsVisualImage: false,
      indexedFiles: 0,
      reason: available ? undefined : `Remote endpoint returned HTTP ${response.status}.`,
    };
  }

  async search(request: SharedSearchQuery, signal?: AbortSignal): Promise<SharedSearchResult[]> {
    if (request.mode === "visual_image" || request.mode === "visual_text") {
      throw new Error("Remote visual-only endpoints are deferred to mobile integration.");
    }
    const params = new URLSearchParams({
      q: request.query,
      mode: request.mode,
      limit: String(request.limit),
      threshold: String(request.threshold),
    });
    const base = this.baseUrl.replace(/\/$/, "");
    const response = await fetch(`${base}/api/v1/remote/search?${params.toString()}`, {
      headers: { Authorization: `Bearer ${this.bearerToken}` },
      signal,
    });
    if (!response.ok) {
      throw new Error(`Remote laptop search failed (${response.status}).`);
    }
    const data = (await response.json()) as {
      results: Array<{
        file_id: string;
        file_name: string;
        file_type: string;
        score: number;
        snippet: string | null;
        match_sources: string[];
        preview_path: string | null;
      }>;
    };
    return data.results.map((item) => ({
      fileId: item.file_id,
      fileName: item.file_name,
      fileType: item.file_type,
      sourceDevice: this.sourceDevice,
      snippet: item.snippet ?? "",
      evidence: {
        matchedKeywords: [],
        filenameMatch: false,
        contentMatch: false,
        keywordScore: null,
        semanticSimilarity: null,
        visualSimilarity: null,
        occurrenceCount: 0,
        summary: `Remote laptop ${request.mode} match`,
      },
      preview: {
        previewUrl: item.preview_path ? `${base}${item.preview_path}` : null,
        downloadUrl: null,
        opaqueFileId: item.file_id,
        previewable: Boolean(item.preview_path),
      },
      ranking: {
        score: item.score,
        searchMode: request.mode,
        matchSources: item.match_sources,
      },
    }));
  }
}

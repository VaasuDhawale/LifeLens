import { Capacitor, registerPlugin, type PluginListenerHandle } from "@capacitor/core";

export type AppPlatformMode = "DESKTOP_WEB" | "ANDROID_NATIVE";

export type SourceCategory = "document" | "folder" | "photo_selection" | "photo_library";
export type PermissionStatus = "granted" | "temporary" | "partial" | "revoked" | "denied";
export type ScanStatus = "idle" | "scanning" | "completed" | "cancelled" | "failed";
export type AccessStatus = "accessible" | "cloud_only" | "missing" | "permission_revoked" | "unsupported";

export type NativeSupportedFeatures = {
  exactSearch: boolean;
  keywordSearch: boolean;
  semanticSearch: boolean;
  hybridSearch: boolean;
  visualSearch: boolean;
  remoteLaptop: boolean;
  localIndexing: boolean;
  documentAccess?: boolean;
  folderAccess?: boolean;
  photoPicker?: boolean;
  photoLibrary?: boolean;
  nativePreviews?: boolean;
  roomDatabase?: boolean;
  contentHashing?: boolean;
  incrementalIndexing?: boolean;
  lexicalSearch?: boolean;
};

export type LocalSearchResultItem = {
  fileId: string;
  sourceId: string;
  sourceDevice: "android" | "laptop";
  displayName: string;
  extension: string;
  mimeType: string;
  fileType: string;
  sizeBytes: number;
  modifiedAt: number;
  searchMode: "exact" | "keyword" | "semantic" | "hybrid" | "visual";
  score: number;
  matchedKeywords: string[];
  filenameMatch: boolean;
  contentMatch: boolean;
  phraseMatch: boolean;
  occurrenceCount: number;
  semanticSimilarity?: number;
  lexicalScore?: number;
  visualSimilarity?: number;
  visualMatchKind?: string;
  snippet?: string;
  snippetHighlights: { start: number; end: number }[];
  previewAvailable: boolean;
  extractionSupported: boolean;
  accessStatus: AccessStatus;
};

export type LocalSearchResponse = {
  query: string;
  mode: "exact" | "keyword" | "semantic" | "hybrid" | "visual";
  results: LocalSearchResultItem[];
  total: number;
  offset: number;
  limit: number;
  cancelled: boolean;
  notice?: string;
};

export type NativeModelStatus = {
  installed: boolean;
  compatible: boolean;
  status: string;
  storageBytes: number;
  error?: string;
  modelId?: string;
  modelName?: string;
  modelRevision?: string;
  dimension?: number;
  quantizationFormat?: string;
};

export type VectorIndexStatistics = {
  modelInstalled: boolean;
  indexedDocuments: number;
  pendingEmbeddings: number;
  storedVectors: number;
};

export type VisualModelStatus = {
  installed: boolean;
  compatible: boolean;
  status: string;
  storageBytes: number;
  runtime?: string;
  error?: string;
  modelId?: string;
  modelName?: string;
  modelRevision?: string;
  dimension?: number;
  quantizationFormat?: string;
  license?: string;
};

export type VisualModelCapabilities = {
  installed: boolean;
  compatible: boolean;
  offlineAvailable: boolean;
  textToImage: boolean;
  imageToImage: boolean;
  multilingualVisual: string;
};

export type VisualIndexStatistics = {
  totalImages: number;
  indexedImages: number;
  pendingImages: number;
  failedImages: number;
  storedVisualVectors: number;
  modelId: string;
  modelRevision?: string;
};

export type OcrModelInfo = {
  engineId: string;
  engineName: string;
  version: string;
  script: string;
  bundledOffline: boolean;
  installed: boolean;
  languages: string[];
};

export type ExtractionStatistics = {
  totalFiles: number;
  extractedDocuments: number;
  ocrIndexedImages: number;
  partialFiles: number;
  failedFiles: number;
  pendingFiles: number;
};

export type PairedLaptopRecord = {
  laptopId: string;
  displayName: string;
  baseUrl: string;
  deviceId: string;
  scopes: string[];
  connectionState: string;
  pairedAt: number;
  lastConnectedAt?: number;
};

export type RemoteCapabilities = {
  connected: boolean;
  readOnly?: boolean;
  modes?: string[];
  sharedSources?: { source_id: string; display_name: string }[];
  error?: string;
};

export type SearchIndexStatistics = {
  indexedDocuments: number;
  totalPostings: number;
  totalFiles: number;
};

export type NativePlatformCapabilities = {
  platform: AppPlatformMode;
  androidVersion: string;
  sdkInt: number | null;
  appVersion: string;
  nativeEngineAvailable: boolean;
  localStorageAvailable: boolean;
  photoPermissionStatus?: PermissionStatus;
  supportedFeatures: NativeSupportedFeatures;
};

export type NativeSourceRecord = {
  sourceId: string;
  displayName: string;
  category: SourceCategory;
  permissionStatus: PermissionStatus;
  createdAt: number;
  lastAccessAt: number;
  lastSuccessfulScanAt?: number;
  scanStatus: ScanStatus;
  fileCount: number;
  lastError?: string;
};

export type NativeFileRecord = {
  fileId: string;
  sourceId: string;
  sourceCategory: SourceCategory;
  displayName: string;
  extension: string;
  mimeType: string;
  sizeBytes: number;
  modifiedAt: number;
  accessStatus: AccessStatus;
  indexingStatus?: string;
  extractionStatus?: string;
  previewAvailable: boolean;
  extractionSupported: boolean;
  isCloudOnly: boolean;
  contentHash?: string;
  width?: number;
  height?: number;
  orientation?: number;
  albumName?: string;
};

export type NativePreviewResult =
  | { kind: "image"; dataUrl: string; width: number; height: number; fromCache: boolean }
  | { kind: "text"; text: string; truncated: boolean }
  | { kind: "unavailable"; code: string; message: string };

export type NativeCacheStatus = {
  entryCount: number;
  totalBytes: number;
  maxBytes: number;
};

export type NativeLibraryStatistics = {
  totalSources: number;
  totalDiscoveredFiles: number;
  totalIndexedMetadata: number;
  totalDocuments: number;
  totalImages: number;
  duplicateContentGroups: number;
  pendingFiles: number;
  processedFiles: number;
  failedFiles: number;
  unavailableFiles: number;
  databaseSizeBytes: number;
  previewCacheSizeBytes: number;
  lastSuccessfulScanAt?: number;
};

export type NativeIndexingJob = {
  jobId: string;
  sourceId?: string;
  jobType: string;
  jobState: string;
  progress: number;
  filesDiscovered: number;
  filesProcessed: number;
  filesSkipped: number;
  filesFailed: number;
  cancelled: boolean;
};

export type NativeIndexingError = {
  errorId: number;
  jobId?: string;
  sourceId?: string;
  fileId?: string;
  errorCode: string;
  message: string;
  retryable: boolean;
  createdAt: number;
};

export type NativeStorageUsage = {
  databaseSizeBytes: number;
  previewCacheBytes: number;
  previewCacheEntries: number;
  previewCacheMaxBytes: number;
};

export type NativeDatabaseHealth = {
  healthy: boolean;
  schemaVersion: number;
  sourcesCount: number;
  filesCount: number;
  contentsCount: number;
};

interface LifeLensNativeBridge {
  getPlatformCapabilities(options?: { includeStorageCheck?: boolean }): Promise<NativePlatformCapabilities>;
  pickDocuments(options?: { multiple?: boolean }): Promise<{ cancelled: boolean; sources: NativeSourceRecord[] }>;
  pickFolder(): Promise<{ cancelled: boolean; source?: NativeSourceRecord }>;
  pickPhotos(options?: { multiple?: boolean }): Promise<{ cancelled: boolean; source?: NativeSourceRecord; selectedCount?: number }>;
  requestPhotoLibraryAccess(): Promise<{ permissionStatus: PermissionStatus; source?: NativeSourceRecord }>;
  listSources(): Promise<{ sources: NativeSourceRecord[] }>;
  scanSource(options: { sourceId: string }): Promise<{ source: NativeSourceRecord }>;
  cancelScan(options: { sourceId: string }): Promise<{ cancelled: boolean }>;
  listSourceFiles(options: { sourceId: string; offset?: number; limit?: number }): Promise<{
    files: NativeFileRecord[];
    total: number;
    offset: number;
    limit: number;
  }>;
  getFileMetadata(options: { fileId: string }): Promise<{ file: NativeFileRecord }>;
  getThumbnail(options: { fileId: string }): Promise<NativePreviewResult>;
  getPreview(options: { fileId: string }): Promise<NativePreviewResult>;
  refreshPermissions(): Promise<{ sources: NativeSourceRecord[]; photoPermissionStatus: PermissionStatus }>;
  removeSource(options: { sourceId: string }): Promise<{ removed: boolean; sourceId: string }>;
  clearPreviewCache(): Promise<{ clearedEntries: number; cacheStatus: NativeCacheStatus }>;
  getCacheStatus(): Promise<NativeCacheStatus>;
  startIndexing(options?: { sourceId?: string; background?: boolean }): Promise<Record<string, unknown>>;
  cancelIndexing(options?: { sourceId?: string }): Promise<{ cancelled: boolean }>;
  refreshIndex(options?: { sourceId?: string }): Promise<Record<string, unknown>>;
  retryFailedFiles(): Promise<{ retriedSources: number }>;
  getIndexingStatus(): Promise<{ activeCount: number; isIndexing: boolean; latestJob?: NativeIndexingJob }>;
  getLibraryStatistics(): Promise<NativeLibraryStatistics>;
  getIndexedFiles(options?: { offset?: number; limit?: number }): Promise<{ files: NativeFileRecord[]; total: number }>;
  getIndexingJobs(options?: { limit?: number }): Promise<{ jobs: NativeIndexingJob[] }>;
  getIndexingErrors(options?: { limit?: number }): Promise<{ errors: NativeIndexingError[] }>;
  getStorageUsage(): Promise<NativeStorageUsage>;
  getDatabaseHealth(): Promise<NativeDatabaseHealth>;
  searchLocal(options: {
    query: string;
    mode: "exact" | "keyword" | "semantic" | "hybrid" | "visual";
    threshold?: number;
    limit?: number;
    offset?: number;
    sort?: "relevance" | "name" | "recent" | "oldest" | "size";
    caseSensitive?: boolean;
    fileTypes?: string[];
    sourceId?: string;
  }): Promise<LocalSearchResponse>;
  cancelSearch(): Promise<{ cancelled: boolean }>;
  getSearchIndexStatistics(): Promise<SearchIndexStatistics>;
  getModelStatus(): Promise<NativeModelStatus>;
  importModel(): Promise<{ cancelled: boolean; installed?: boolean; status?: string; error?: string }>;
  removeModel(options?: { modelId?: string }): Promise<{ removed: boolean }>;
  startEmbeddingIndexing(options?: { background?: boolean; requiresCharging?: boolean }): Promise<Record<string, unknown>>;
  cancelEmbeddingIndexing(): Promise<{ cancelled: boolean }>;
  getVectorIndexStatistics(): Promise<VectorIndexStatistics>;
  getVisualModelStatus(): Promise<VisualModelStatus>;
  getVisualModelCapabilities(): Promise<VisualModelCapabilities>;
  importVisualModel(): Promise<{ cancelled: boolean; installed?: boolean; status?: string; error?: string }>;
  removeVisualModel(options?: { modelId?: string }): Promise<{ removed: boolean }>;
  startVisualIndexing(options?: { background?: boolean; requiresCharging?: boolean; retryFailed?: boolean }): Promise<Record<string, unknown>>;
  cancelVisualIndexing(): Promise<{ cancelled: boolean }>;
  retryFailedVisualIndexing(options?: { background?: boolean }): Promise<Record<string, unknown>>;
  getVisualIndexStatistics(): Promise<VisualIndexStatistics>;
  searchVisualText(options: { query: string; threshold?: number; limit?: number; offset?: number }): Promise<LocalSearchResponse>;
  searchSimilarImages(options?: { fileId?: string; threshold?: number; limit?: number }): Promise<LocalSearchResponse>;
  getOcrModelStatus(): Promise<{ models: OcrModelInfo[] }>;
  getExtractionStatistics(): Promise<ExtractionStatistics>;
  startDocumentExtraction(options?: { background?: boolean; scriptHint?: string; retryFailed?: boolean }): Promise<Record<string, unknown>>;
  startOcrIndexing(options?: { background?: boolean; scriptHint?: string; retryFailed?: boolean }): Promise<Record<string, unknown>>;
  cancelExtraction(): Promise<{ cancelled: boolean }>;
  retryFailedExtraction(): Promise<Record<string, unknown>>;
  getExtractedText(options: { fileId: string }): Promise<{ fileId: string; extractionStatus: string; text: string }>;
  getPairedLaptops(): Promise<{ laptops: PairedLaptopRecord[] }>;
  startLaptopPairing(options: { baseUrl: string; challengeId: string; code: string }): Promise<{ status: string; challengeId: string; deviceName: string }>;
  pollLaptopPairingStatus(options: { baseUrl: string; challengeId: string; displayName?: string }): Promise<{ approved: boolean; laptop?: PairedLaptopRecord }>;
  disconnectLaptop(options: { laptopId: string }): Promise<{ disconnected: boolean }>;
  forgetLaptop(options: { laptopId: string }): Promise<{ removed: boolean }>;
  getRemoteCapabilities(options: { laptopId: string }): Promise<RemoteCapabilities>;
  searchLaptop(options: { laptopId: string; query: string; mode: string; limit?: number; offset?: number; threshold?: number; sourceId?: string }): Promise<LocalSearchResponse>;
  getRemotePreview(options: { laptopId: string; fileId: string; thumbnail?: boolean }): Promise<NativePreviewResult>;
  addListener(
    eventName: "sourceAdded" | "scanStarted" | "scanProgress" | "scanCompleted" | "scanCancelled" | "scanFailed" | "permissionChanged",
    listenerFunc: (event: Record<string, unknown>) => void,
  ): Promise<PluginListenerHandle>;
  searchPhone(options: FederatedSearchRequest): Promise<FederatedSearchResponse>;
  searchAllFiles(options: FederatedSearchRequest): Promise<FederatedSearchResponse>;
  cancelFederatedSearch(): Promise<{ cancelled: boolean }>;
  getProviderCapabilities(): Promise<FederatedProviderCapabilities>;
  getProviderStatus(): Promise<{ providers: FederatedProviderStatus[] }>;
  getFederatedSearchStatistics(): Promise<FederatedSearchStatistics>;
  saveFileOffline(options: { laptopId: string; remoteFileId: string }): Promise<{
    success: boolean;
    alreadyCached?: boolean;
    error?: string;
    entry?: OfflineCacheRecord;
  }>;
  cancelOfflineDownload(options: { laptopId: string; remoteFileId: string }): Promise<{ cancelled: boolean }>;
  listOfflineFiles(options?: { laptopId?: string }): Promise<{ files: OfflineCacheRecord[] }>;
  refreshOfflineFile(options: { cacheId: string }): Promise<OfflineSyncSummary>;
  removeOfflineFile(options: { cacheId: string }): Promise<{ removed: boolean }>;
  getOfflineCacheStatus(): Promise<OfflineCacheStatus>;
  setOfflineCacheQuota(options: { quotaMb: number }): Promise<{ quotaBytes: number }>;
  getSyncStatus(): Promise<OfflineSyncStatus>;
  updateSyncSettings(options: {
    autoSyncEnabled?: boolean;
    wifiOnly?: boolean;
    chargingOnly?: boolean;
    purgeRevokedOnSync?: boolean;
  }): Promise<OfflineSyncSettings>;
  syncSelectedFiles(options?: { cacheIds?: string[] }): Promise<OfflineSyncSummary>;
  getOfflinePreview(options: { cacheId: string }): Promise<NativePreviewResult>;
}

export type DuplicateCopyInfo = {
  compositeId: string;
  sourceDeviceId: string;
  sourceDeviceName: string;
  opaqueFileId: string;
  fileName: string;
  providerIdentity: "phone_local" | "offline_cache" | "laptop_remote";
  offlineCacheStatus: string;
  authorized: boolean;
};

export type FederatedSearchRequest = {
  query: string;
  scope?: "phone" | "laptop" | "all";
  mode?: "exact" | "keyword" | "semantic" | "hybrid" | "visual";
  threshold?: number;
  limit?: number;
  offset?: number;
  sort?: "relevance" | "name" | "recent" | "oldest" | "size";
  caseSensitive?: boolean;
  laptopId?: string;
  offlineOnly?: boolean;
  includeCachedOnLaptopOffline?: boolean;
  allowRemoteImageUpload?: boolean;
  referenceImageFileId?: string;
  fileTypes?: string[];
  deviceIds?: string[];
  sourceIds?: string[];
};

export type FederatedSearchResult = {
  compositeId: string;
  sourceDeviceId: string;
  sourceDeviceName: string;
  opaqueSourceId?: string;
  opaqueFileId: string;
  fileName: string;
  fileType: string;
  fileSize?: number;
  modifiedAt?: number;
  searchMode: string;
  providerIdentity: "phone_local" | "offline_cache" | "laptop_remote";
  snippet?: string;
  matchedKeywords: string[];
  filenameMatch: boolean;
  contentMatch: boolean;
  phraseMatch: boolean;
  occurrenceCount: number;
  matchSources: string[];
  matchSummary: string;
  previewAvailable: boolean;
  downloadAvailable: boolean;
  connectionAvailable: boolean;
  offlineCacheStatus: string;
  cacheState?: string;
  rawProviderScore: number;
  semanticSimilarity?: number;
  lexicalScore?: number;
  visualSimilarity?: number;
  fusedScore: number;
  providerRank: number;
  duplicateGroupId?: string;
  duplicateCopies: DuplicateCopyInfo[];
};

export type FederatedProviderStatus = {
  providerIdentity: "phone_local" | "offline_cache" | "laptop_remote";
  deviceId: string;
  deviceName: string;
  available: boolean;
  connectionState: string;
  latencyMs: number;
  resultCount: number;
  error?: string;
};

export type FederatedProviderCapabilities = {
  phoneAvailable: boolean;
  phoneIndexedFiles: number;
  laptopPairedCount: number;
  laptopConnectedCount: number;
  offlineCachedCount: number;
  supportsExact: boolean;
  supportsKeyword: boolean;
  supportsSemantic: boolean;
  supportsHybrid: boolean;
  supportsVisualText: boolean;
  supportsVisualImage: boolean;
};

export type FederatedSearchResponse = {
  requestId: number;
  query: string;
  scope: "phone" | "laptop" | "all";
  mode: string;
  results: FederatedSearchResult[];
  total: number;
  offset: number;
  limit: number;
  partialFailure: boolean;
  providerStatuses: FederatedProviderStatus[];
  cancelled: boolean;
  stale: boolean;
  elapsedMs: number;
  notice?: string;
};

export type FederatedSearchStatistics = {
  totalQueries: number;
  lastPhoneLatencyMs: number;
  lastLaptopLatencyMs: number;
  lastFusionLatencyMs: number;
  lastTotalLatencyMs: number;
  lastPartialFailureCount: number;
};

export type OfflineCacheRecord = {
  cacheId: string;
  laptopId: string;
  laptopDeviceId: string;
  laptopName: string;
  remoteFileId: string;
  remoteSourceId?: string;
  fileName: string;
  fileType: string;
  mimeType: string;
  contentHash: string;
  fileSize: number;
  remoteModifiedAt: number;
  downloadedAt: number;
  lastSyncedAt: number;
  localSourceId: string;
  localFileId: string;
  cacheState: string;
  authorizationState: string;
  errorMessage?: string;
};

export type OfflineCacheStatus = {
  totalFiles: number;
  totalBytes: number;
  quotaBytes: number;
  availableStorageBytes: number;
  staleCount: number;
  revokedCount: number;
};

export type OfflineSyncSettings = {
  autoSyncEnabled: boolean;
  wifiOnly: boolean;
  chargingOnly: boolean;
  purgeRevokedOnSync: boolean;
};

export type OfflineSyncStatus = OfflineSyncSettings & {
  lastSyncedAt: number;
  staleCount: number;
  revokedCount: number;
  totalFiles: number;
};

export type OfflineSyncSummary = {
  checked: number;
  upToDate: number;
  updated: number;
  markedStale: number;
  markedDeleted: number;
  markedRevoked: number;
  failed: number;
  lastSyncedAt: number;
};

export const LifeLensNative = registerPlugin<LifeLensNativeBridge>("LifeLensNative");

export function getPlatformMode(): AppPlatformMode {
  return Capacitor.isNativePlatform() && Capacitor.getPlatform() === "android"
    ? "ANDROID_NATIVE"
    : "DESKTOP_WEB";
}

export function isAndroidNative(): boolean {
  return getPlatformMode() === "ANDROID_NATIVE";
}

export async function fetchNativeCapabilities(): Promise<NativePlatformCapabilities> {
  if (!isAndroidNative()) {
    return {
      platform: "DESKTOP_WEB",
      androidVersion: "n/a",
      sdkInt: null,
      appVersion: "0.1.0",
      nativeEngineAvailable: false,
      localStorageAvailable: false,
      supportedFeatures: {
        exactSearch: true,
        keywordSearch: true,
        semanticSearch: true,
        hybridSearch: true,
        visualSearch: true,
        remoteLaptop: false,
        localIndexing: true,
      },
    };
  }
  return LifeLensNative.getPlatformCapabilities({ includeStorageCheck: true });
}

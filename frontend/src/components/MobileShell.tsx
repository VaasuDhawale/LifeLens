import { useCallback, useEffect, useMemo, useState } from "react";
import {
  CloudOff,
  Download,
  FileText,
  FolderOpen,
  FolderPlus,
  HardDrive,
  Image as ImageIcon,
  Laptop,
  Loader2,
  Moon,
  Plus,
  RefreshCw,
  Search,
  Settings,
  ShieldAlert,
  ShieldCheck,
  Smartphone,
  Sun,
  Trash2,
  X,
} from "lucide-react";

import {
  fetchNativeCapabilities,
  LifeLensNative,
  type LocalSearchResultItem,
  type NativeCacheStatus,
  type NativeFileRecord,
  type NativeIndexingError,
  type NativeLibraryStatistics,
  type NativeModelStatus,
  type NativePlatformCapabilities,
  type NativePreviewResult,
  type NativeSourceRecord,
  type PermissionStatus,
  type SearchIndexStatistics,
  type ExtractionStatistics,
  type OcrModelInfo,
  type PairedLaptopRecord,
  type RemoteCapabilities,
  type VectorIndexStatistics,
  type VisualIndexStatistics,
  type VisualModelStatus,
  type FederatedSearchResult,
  type FederatedProviderStatus,
  type OfflineCacheRecord,
  type OfflineCacheStatus,
  type OfflineSyncStatus,
  type OfflineSyncSettings,
} from "../services/platform.ts";

type MobileTab = "search" | "library" | "photos" | "devices" | "settings";
type MobileSource = "phone" | "laptop" | "all";
type MobileMode = "exact" | "keyword" | "semantic" | "hybrid" | "visual";
type LibraryFilter = "all" | "pdf" | "docx" | "text" | "image" | "other";

const TABS: { id: MobileTab; label: string; icon: typeof Search }[] = [
  { id: "search", label: "Search", icon: Search },
  { id: "library", label: "Library", icon: FolderOpen },
  { id: "photos", label: "Photos", icon: ImageIcon },
  { id: "devices", label: "Devices", icon: Laptop },
  { id: "settings", label: "Settings", icon: Settings },
];

const SOURCES: { id: MobileSource; label: string; icon: typeof Smartphone }[] = [
  { id: "phone", label: "Phone", icon: Smartphone },
  { id: "laptop", label: "Laptop", icon: Laptop },
  { id: "all", label: "All Files", icon: HardDrive },
];

const MODES: { id: MobileMode; label: string }[] = [
  { id: "exact", label: "Exact" },
  { id: "keyword", label: "Keyword" },
  { id: "semantic", label: "Semantic" },
  { id: "hybrid", label: "Hybrid" },
  { id: "visual", label: "Visual" },
];

function formatBytes(bytes: number): string {
  if (bytes < 0) return "Unknown size";
  if (bytes < 1024) return `${bytes} B`;
  if (bytes < 1024 * 1024) return `${(bytes / 1024).toFixed(1)} KB`;
  return `${(bytes / (1024 * 1024)).toFixed(1)} MB`;
}

function matchesFilter(file: NativeFileRecord, filter: LibraryFilter): boolean {
  if (filter === "all") return true;
  const ext = file.extension.toLowerCase();
  if (filter === "pdf") return ext === "pdf" || file.mimeType === "application/pdf";
  if (filter === "docx") return ext === "docx";
  if (filter === "text") return ["txt", "md", "markdown", "csv", "json", "log", "tsv"].includes(ext) || file.mimeType.startsWith("text/");
  if (filter === "image") return file.mimeType.startsWith("image/");
  return !["pdf", "docx", "txt", "md", "markdown", "csv", "json", "log", "tsv"].includes(ext) && !file.mimeType.startsWith("image/") && !file.mimeType.startsWith("text/");
}

export function MobileShell() {
  const [darkMode, setDarkMode] = useState(() => {
    try {
      return window.localStorage.getItem("lifelens-theme") !== "light";
    } catch {
      return true;
    }
  });
  const [tab, setTab] = useState<MobileTab>("search");
  const [source, setSource] = useState<MobileSource>("phone");
  const [mode, setMode] = useState<MobileMode>("hybrid");
  const [query, setQuery] = useState("");
  const [caps, setCaps] = useState<NativePlatformCapabilities | null>(null);
  const [sources, setSources] = useState<NativeSourceRecord[]>([]);
  const [files, setFiles] = useState<NativeFileRecord[]>([]);
  const [filter, setFilter] = useState<LibraryFilter>("all");
  const [thumbnails, setThumbnails] = useState<Record<string, string>>({});
  const [selectedPhotos, setSelectedPhotos] = useState<Set<string>>(new Set());
  const [previewFile, setPreviewFile] = useState<NativeFileRecord | null>(null);
  const [previewPayload, setPreviewPayload] = useState<NativePreviewResult | null>(null);
  const [previewLoading, setPreviewLoading] = useState(false);
  const [cacheStatus, setCacheStatus] = useState<NativeCacheStatus | null>(null);
  const [libraryStats, setLibraryStats] = useState<NativeLibraryStatistics | null>(null);
  const [indexingErrors, setIndexingErrors] = useState<NativeIndexingError[]>([]);
  const [searchStats, setSearchStats] = useState<SearchIndexStatistics | null>(null);
  const [modelStatus, setModelStatus] = useState<NativeModelStatus | null>(null);
  const [vectorStats, setVectorStats] = useState<VectorIndexStatistics | null>(null);
  const [visualModelStatus, setVisualModelStatus] = useState<VisualModelStatus | null>(null);
  const [visualStats, setVisualStats] = useState<VisualIndexStatistics | null>(null);
  const [ocrModels, setOcrModels] = useState<OcrModelInfo[]>([]);
  const [extractionStats, setExtractionStats] = useState<ExtractionStatistics | null>(null);
  const [ocrScriptHint, setOcrScriptHint] = useState<"auto" | "latin" | "devanagari">("auto");
  const [pairedLaptops, setPairedLaptops] = useState<PairedLaptopRecord[]>([]);
  const [remoteCaps, setRemoteCaps] = useState<RemoteCapabilities | null>(null);
  const [pairUrl, setPairUrl] = useState("");
  const [pairChallengeId, setPairChallengeId] = useState("");
  const [pairCode, setPairCode] = useState("");
  const [pairName, setPairName] = useState("My Laptop");
  const [pendingChallengeId, setPendingChallengeId] = useState<string | null>(null);
  const [searchResults, setSearchResults] = useState<LocalSearchResultItem[]>([]);
  const [searchTotal, setSearchTotal] = useState(0);
  const [searchNotice, setSearchNotice] = useState<string | null>(null);
  const [searchLoading, setSearchLoading] = useState(false);
  const [searchThreshold, setSearchThreshold] = useState(0.25);
  const [searchSort, setSearchSort] = useState<"relevance" | "name" | "recent" | "size">("relevance");
  const [searchFilter, setSearchFilter] = useState<LibraryFilter>("all");
  const [offlineOnly, setOfflineOnly] = useState(false);
  const [federatedResults, setFederatedResults] = useState<FederatedSearchResult[]>([]);
  const [providerStatuses, setProviderStatuses] = useState<FederatedProviderStatus[]>([]);
  const [partialFailure, setPartialFailure] = useState(false);
  const [searchOffset, setSearchOffset] = useState(0);
  const [offlineFiles, setOfflineFiles] = useState<OfflineCacheRecord[]>([]);
  const [offlineCacheStatus, setOfflineCacheStatus] = useState<OfflineCacheStatus | null>(null);
  const [syncStatus, setSyncStatus] = useState<OfflineSyncStatus | null>(null);
  const [savingOfflineIds, setSavingOfflineIds] = useState<Record<string, boolean>>({});
  const [syncingOffline, setSyncingOffline] = useState(false);
  const [scanProgress, setScanProgress] = useState<Record<string, number>>({});
  const [busy, setBusy] = useState(false);
  const [errorMsg, setErrorMsg] = useState<string | null>(null);
  const [photoPerm, setPhotoPerm] = useState<PermissionStatus>("denied");

  useEffect(() => {
    try {
      window.localStorage.setItem("lifelens-theme", darkMode ? "dark" : "light");
    } catch {
      // Ignore storage errors in restricted webviews.
    }
  }, [darkMode]);

  const loadAllSourcesAndFiles = useCallback(async () => {
    try {
      const [
        { sources: loadedSources },
        cache,
        stats,
        errs,
        sStats,
        mStatus,
        vStats,
        vmStatus,
        visStats,
        ocrRes,
        extRes,
        lapRes,
        offFilesRes,
        offCacheRes,
        offSyncRes,
        provStatusRes,
      ] = await Promise.all([
        LifeLensNative.listSources(),
        LifeLensNative.getCacheStatus(),
        LifeLensNative.getLibraryStatistics().catch(() => null),
        LifeLensNative.getIndexingErrors({ limit: 10 }).catch(() => ({ errors: [] })),
        LifeLensNative.getSearchIndexStatistics().catch(() => null),
        LifeLensNative.getModelStatus().catch(() => null),
        LifeLensNative.getVectorIndexStatistics().catch(() => null),
        LifeLensNative.getVisualModelStatus().catch(() => null),
        LifeLensNative.getVisualIndexStatistics().catch(() => null),
        LifeLensNative.getOcrModelStatus().catch(() => ({ models: [] })),
        LifeLensNative.getExtractionStatistics().catch(() => null),
        LifeLensNative.getPairedLaptops().catch(() => ({ laptops: [] })),
        LifeLensNative.listOfflineFiles().catch(() => ({ files: [] })),
        LifeLensNative.getOfflineCacheStatus().catch(() => null),
        LifeLensNative.getSyncStatus().catch(() => null),
        LifeLensNative.getProviderStatus().catch(() => ({ providers: [] })),
      ]);
      setSources(loadedSources);
      setCacheStatus(cache);
      setOfflineFiles(offFilesRes.files);
      if (offCacheRes) setOfflineCacheStatus(offCacheRes);
      if (offSyncRes) setSyncStatus(offSyncRes);
      setProviderStatuses(provStatusRes.providers);
      if (stats) setLibraryStats(stats);
      setIndexingErrors(errs.errors);
      if (sStats) setSearchStats(sStats);
      if (mStatus) setModelStatus(mStatus);
      if (vStats) setVectorStats(vStats);
      if (vmStatus) setVisualModelStatus(vmStatus);
      if (visStats) setVisualStats(visStats);
      setOcrModels(ocrRes.models);
      if (extRes) setExtractionStats(extRes);
      setPairedLaptops(lapRes.laptops);

      const allFiles: NativeFileRecord[] = [];
      for (const src of loadedSources) {
        const res = await LifeLensNative.listSourceFiles({ sourceId: src.sourceId, offset: 0, limit: 200 });
        allFiles.push(...res.files);
      }
      setFiles(allFiles);
    } catch (err) {
      setErrorMsg(err instanceof Error ? err.message : "Unable to load local sources.");
    }
  }, []);

  useEffect(() => {
    let active = true;
    fetchNativeCapabilities()
      .then((result) => {
        if (!active) return;
        setCaps(result);
        if (result.photoPermissionStatus) setPhotoPerm(result.photoPermissionStatus);
      })
      .catch((err) => {
        if (active) setErrorMsg(err instanceof Error ? err.message : "Native bridge unavailable.");
      });
    void loadAllSourcesAndFiles();

    const handlesPromise = Promise.all([
      LifeLensNative.addListener("scanProgress", (ev) => {
        const sid = String(ev.sourceId ?? "");
        const count = Number(ev.scannedCount ?? 0);
        if (sid) setScanProgress((prev) => ({ ...prev, [sid]: count }));
      }),
      LifeLensNative.addListener("scanCompleted", () => {
        void loadAllSourcesAndFiles();
      }),
      LifeLensNative.addListener("permissionChanged", (ev) => {
        if (typeof ev.permissionStatus === "string") {
          setPhotoPerm(ev.permissionStatus as PermissionStatus);
        }
        void loadAllSourcesAndFiles();
      }),
    ]);

    return () => {
      active = false;
      void handlesPromise.then((handles) => handles.forEach((h) => void h.remove()));
    };
  }, [loadAllSourcesAndFiles]);

  // Android back-button support
  useEffect(() => {
    const onPopState = () => {
      if (previewFile) {
        setPreviewFile(null);
        setPreviewPayload(null);
      } else if (tab !== "search") {
        setTab("search");
      }
    };
    window.addEventListener("popstate", onPopState);
    return () => window.removeEventListener("popstate", onPopState);
  }, [previewFile, tab]);

  const documentSources = useMemo(
    () => sources.filter((s) => s.category === "document" || s.category === "folder"),
    [sources],
  );
  const photoSources = useMemo(
    () => sources.filter((s) => s.category === "photo_selection" || s.category === "photo_library"),
    [sources],
  );
  const documentFiles = useMemo(
    () => files.filter((f) => (f.sourceCategory === "document" || f.sourceCategory === "folder") && matchesFilter(f, filter)),
    [files, filter],
  );
  const photoFiles = useMemo(
    () => files.filter((f) => f.sourceCategory === "photo_selection" || f.sourceCategory === "photo_library" || f.mimeType.startsWith("image/")),
    [files],
  );

  // Lazy-load thumbnails for visible photos
  useEffect(() => {
    if (tab !== "photos") return;
    let cancelled = false;
    const missing = photoFiles.filter((p) => !thumbnails[p.fileId] && p.accessStatus === "accessible").slice(0, 24);
    if (missing.length === 0) return;
    (async () => {
      for (const item of missing) {
        if (cancelled) break;
        const res = await LifeLensNative.getThumbnail({ fileId: item.fileId }).catch(() => null);
        if (!cancelled && res && res.kind === "image") {
          setThumbnails((prev) => ({ ...prev, [item.fileId]: res.dataUrl }));
        }
      }
    })();
    return () => {
      cancelled = true;
    };
  }, [tab, photoFiles, thumbnails]);

  const handlePickDocuments = async () => {
    setErrorMsg(null);
    setBusy(true);
    try {
      const res = await LifeLensNative.pickDocuments({ multiple: true });
      if (!res.cancelled) await loadAllSourcesAndFiles();
    } catch (err) {
      setErrorMsg(err instanceof Error ? err.message : "Failed to select documents.");
    } finally {
      setBusy(false);
    }
  };

  const handlePickFolder = async () => {
    setErrorMsg(null);
    setBusy(true);
    try {
      const res = await LifeLensNative.pickFolder();
      if (!res.cancelled && res.source) {
        await LifeLensNative.scanSource({ sourceId: res.source.sourceId });
        await loadAllSourcesAndFiles();
      }
    } catch (err) {
      setErrorMsg(err instanceof Error ? err.message : "Failed to authorize folder.");
    } finally {
      setBusy(false);
    }
  };

  const handlePickPhotos = async () => {
    setErrorMsg(null);
    setBusy(true);
    try {
      const res = await LifeLensNative.pickPhotos({ multiple: true });
      if (!res.cancelled) await loadAllSourcesAndFiles();
    } catch (err) {
      setErrorMsg(err instanceof Error ? err.message : "Failed to pick photos.");
    } finally {
      setBusy(false);
    }
  };

  const handleConnectPhotoLibrary = async () => {
    setErrorMsg(null);
    setBusy(true);
    try {
      const res = await LifeLensNative.requestPhotoLibraryAccess();
      setPhotoPerm(res.permissionStatus);
      if (res.source) {
        await LifeLensNative.scanSource({ sourceId: res.source.sourceId });
      }
      await loadAllSourcesAndFiles();
    } catch (err) {
      setErrorMsg(err instanceof Error ? err.message : "Failed to access photo library.");
    } finally {
      setBusy(false);
    }
  };

  const handleRefreshSource = async (sourceId: string) => {
    setErrorMsg(null);
    try {
      await LifeLensNative.scanSource({ sourceId });
      await loadAllSourcesAndFiles();
    } catch (err) {
      setErrorMsg(err instanceof Error ? err.message : "Refresh failed.");
    }
  };

  const handleCancelScan = async (sourceId: string) => {
    await LifeLensNative.cancelScan({ sourceId });
    await loadAllSourcesAndFiles();
  };

  const handleRemoveSource = async (sourceId: string) => {
    await LifeLensNative.removeSource({ sourceId });
    await loadAllSourcesAndFiles();
  };

  // Offline local + Authenticated Laptop search execution
  useEffect(() => {
    if (tab !== "search") return;
    const aiReady = Boolean(modelStatus?.installed);
    const visualReady = Boolean(visualModelStatus?.installed);
    const activeLaptop = pairedLaptops.find((l) => l.connectionState !== "ACCESS_REVOKED") ?? pairedLaptops[0];
    if (source === "all") {
      setSearchResults([]);
      setSearchTotal(0);
      setSearchNotice("All Files unified search arrives in Phase 09. Select Phone or Laptop.");
      setSearchLoading(false);
      return;
    }
    if (source === "laptop") {
      const trimmed = query.trim();
      if (!activeLaptop) {
        setSearchResults([]);
        setSearchTotal(0);
        setSearchNotice("Pair a laptop in the Devices tab to search laptop files.");
        setSearchLoading(false);
        return;
      }
      if (!trimmed) {
        setSearchResults([]);
        setSearchTotal(0);
        setSearchNotice(null);
        setSearchLoading(false);
        return;
      }
      let cancelled = false;
      setSearchLoading(true);
      const timer = window.setTimeout(() => {
        LifeLensNative.searchLaptop({
          laptopId: activeLaptop.laptopId,
          query: trimmed,
          mode,
          limit: 24,
          offset: 0,
          threshold: searchThreshold,
        })
          .then((res) => {
            if (!cancelled && !res.cancelled) {
              setSearchResults(res.results);
              setSearchTotal(res.total);
              setSearchNotice(null);
            }
          })
          .catch((err) => {
            if (!cancelled) setErrorMsg(err instanceof Error ? err.message : "Laptop search failed.");
          })
          .finally(() => {
            if (!cancelled) setSearchLoading(false);
          });
      }, 240);
      return () => {
        cancelled = true;
        window.clearTimeout(timer);
      };
    }
    if (
      (mode === "visual" && !visualReady) ||
      (mode === "semantic" && !aiReady) ||
      (mode === "hybrid" && !aiReady && !visualReady)
    ) {
      setSearchResults([]);
      setSearchTotal(0);
      setSearchNotice(null);
      setSearchLoading(false);
      return;
    }
    const trimmed = query.trim();
    if (!trimmed) {
      void LifeLensNative.cancelFederatedSearch().catch(() => undefined);
      setFederatedResults([]);
      setSearchResults([]);
      setSearchTotal(0);
      setSearchOffset(0);
      setPartialFailure(false);
      setSearchNotice(null);
      setSearchLoading(false);
      return;
    }
    let cancelled = false;
    setSearchLoading(true);
    setSearchOffset(0);
    const timer = window.setTimeout(() => {
      const req = {
        query: trimmed,
        scope: source,
        mode,
        threshold: mode === "visual" ? Math.min(searchThreshold, 0.25) : searchThreshold,
        limit: 24,
        offset: 0,
        sort: searchSort,
        offlineOnly,
        includeCachedOnLaptopOffline: true,
        fileTypes: searchFilter === "all" ? [] : [searchFilter],
      };
      const callPromise =
        source === "phone"
          ? LifeLensNative.searchPhone(req)
          : LifeLensNative.searchAllFiles(req);
      callPromise
        .then((res) => {
          if (!cancelled && !res.cancelled && !res.stale) {
            setFederatedResults(res.results);
            setSearchTotal(res.total);
            setPartialFailure(res.partialFailure);
            setProviderStatuses(res.providerStatuses);
            setSearchNotice(res.notice ?? null);
          }
        })
        .catch((err) => {
          if (!cancelled) setErrorMsg(err instanceof Error ? err.message : "Search failed.");
        })
        .finally(() => {
          if (!cancelled) setSearchLoading(false);
        });
    }, 220);
    return () => {
      cancelled = true;
      window.clearTimeout(timer);
    };
  }, [tab, query, mode, source, offlineOnly, searchThreshold, searchSort, searchFilter, modelStatus?.installed, visualModelStatus?.installed, pairedLaptops]);

  const handleLoadMoreSearch = async () => {
    const trimmed = query.trim();
    if (!trimmed || searchLoading) return;
    const nextOffset = federatedResults.length;
    setSearchLoading(true);
    try {
      const req = {
        query: trimmed,
        scope: source,
        mode,
        threshold: mode === "visual" ? Math.min(searchThreshold, 0.25) : searchThreshold,
        limit: 24,
        offset: nextOffset,
        sort: searchSort,
        offlineOnly,
        includeCachedOnLaptopOffline: true,
        fileTypes: searchFilter === "all" ? [] : [searchFilter],
      };
      const res = source === "phone" ? await LifeLensNative.searchPhone(req) : await LifeLensNative.searchAllFiles(req);
      if (!res.cancelled && !res.stale) {
        setFederatedResults((prev) => [...prev, ...res.results]);
        setSearchTotal(res.total);
        setSearchOffset(nextOffset);
      }
    } catch (err) {
      setErrorMsg(err instanceof Error ? err.message : "Failed to load more results.");
    } finally {
      setSearchLoading(false);
    }
  };

  const handleOpenFederatedPreview = async (item: FederatedSearchResult) => {
    const pseudoFile: NativeFileRecord = {
      fileId: item.opaqueFileId,
      sourceId: item.sourceDeviceId,
      sourceCategory: item.fileType === "image" ? "photo_selection" : "document",
      displayName: item.fileName,
      extension: item.fileName.includes(".") ? item.fileName.split(".").pop() ?? "" : "",
      mimeType: item.fileType === "image" ? "image/jpeg" : item.fileType === "pdf" ? "application/pdf" : "text/plain",
      sizeBytes: item.fileSize ?? 0,
      modifiedAt: item.modifiedAt ?? Date.now(),
      accessStatus: "accessible",
      previewAvailable: item.previewAvailable,
      extractionSupported: true,
      isCloudOnly: false,
    };
    if (item.providerIdentity === "laptop_remote") {
      await handleOpenPreview(pseudoFile, "laptop");
    } else if (item.providerIdentity === "offline_cache") {
      const cacheRecord = offlineFiles.find((c) => c.localFileId === item.opaqueFileId || c.remoteFileId === item.opaqueFileId);
      if (cacheRecord) {
        setPreviewFile(pseudoFile);
        setPreviewPayload(null);
        setPreviewLoading(true);
        try {
          const payload = await LifeLensNative.getOfflinePreview({ cacheId: cacheRecord.cacheId });
          setPreviewPayload(payload);
        } catch (err) {
          setPreviewPayload({ kind: "unavailable", code: "ERROR", message: err instanceof Error ? err.message : "Offline preview failed." });
        } finally {
          setPreviewLoading(false);
        }
      } else {
        await handleOpenPreview(pseudoFile, "android");
      }
    } else {
      await handleOpenPreview(pseudoFile, "android");
    }
  };

  const handleSaveOffline = async (laptopId: string, remoteFileId: string) => {
    const key = `${laptopId}:${remoteFileId}`;
    setSavingOfflineIds((prev) => ({ ...prev, [key]: true }));
    setErrorMsg(null);
    try {
      const res = await LifeLensNative.saveFileOffline({ laptopId, remoteFileId });
      if (!res.success) {
        setErrorMsg(res.error ?? "Unable to save file offline.");
      } else {
        await loadAllSourcesAndFiles();
      }
    } catch (err) {
      setErrorMsg(err instanceof Error ? err.message : "Offline download failed.");
    } finally {
      setSavingOfflineIds((prev) => ({ ...prev, [key]: false }));
    }
  };

  const handleRemoveOffline = async (cacheId: string) => {
    try {
      await LifeLensNative.removeOfflineFile({ cacheId });
      await loadAllSourcesAndFiles();
    } catch (err) {
      setErrorMsg(err instanceof Error ? err.message : "Unable to remove offline copy.");
    }
  };

  const handleRefreshOffline = async (cacheId: string) => {
    try {
      await LifeLensNative.refreshOfflineFile({ cacheId });
      await loadAllSourcesAndFiles();
    } catch (err) {
      setErrorMsg(err instanceof Error ? err.message : "Unable to refresh offline copy.");
    }
  };

  const handleSyncAllOffline = async () => {
    setSyncingOffline(true);
    try {
      await LifeLensNative.syncSelectedFiles();
      await loadAllSourcesAndFiles();
    } catch (err) {
      setErrorMsg(err instanceof Error ? err.message : "Synchronization failed.");
    } finally {
      setSyncingOffline(false);
    }
  };

  const handleUpdateSyncSettings = async (patch: Partial<OfflineSyncSettings>) => {
    try {
      const updated = await LifeLensNative.updateSyncSettings(patch);
      setSyncStatus((prev) => (prev ? { ...prev, ...updated } : null));
    } catch (err) {
      setErrorMsg(err instanceof Error ? err.message : "Unable to update sync settings.");
    }
  };

  const handleUpdateOfflineQuota = async (quotaMb: number) => {
    try {
      const res = await LifeLensNative.setOfflineCacheQuota({ quotaMb });
      setOfflineCacheStatus((prev) => (prev ? { ...prev, quotaBytes: res.quotaBytes } : null));
    } catch (err) {
      setErrorMsg(err instanceof Error ? err.message : "Unable to update cache quota.");
    }
  };

  const handleFindSimilarImages = async (fileId?: string) => {
    setErrorMsg(null);
    setSearchNotice(null);
    setTab("search");
    setMode("visual");
    setSearchLoading(true);
    try {
      const res = await LifeLensNative.searchSimilarImages(fileId ? { fileId, threshold: 0.65, limit: 30 } : { threshold: 0.65, limit: 30 });
      if (!res.cancelled) {
        setSearchResults(res.results);
        setSearchTotal(res.total);
        setSearchNotice(res.notice ?? null);
      }
    } catch (err) {
      setErrorMsg(err instanceof Error ? err.message : "Similar image search failed.");
    } finally {
      setSearchLoading(false);
    }
  };

  const handleOpenPreview = async (file: NativeFileRecord, sourceDevice: "android" | "laptop" = "android") => {
    setPreviewFile(file);
    setPreviewPayload(null);
    setPreviewLoading(true);
    try {
      const payload =
        sourceDevice === "laptop"
          ? await LifeLensNative.getRemotePreview({ laptopId: file.sourceId, fileId: file.fileId })
          : await LifeLensNative.getPreview({ fileId: file.fileId });
      setPreviewPayload(payload);
    } catch (err) {
      setPreviewPayload({
        kind: "unavailable",
        code: "ERROR",
        message: err instanceof Error ? err.message : "Preview failed.",
      });
    } finally {
      setPreviewLoading(false);
    }
  };

  const handleClearCache = async () => {
    const res = await LifeLensNative.clearPreviewCache();
    setCacheStatus(res.cacheStatus);
    setThumbnails({});
  };

  const handleRefreshPermissions = async () => {
    const res = await LifeLensNative.refreshPermissions();
    setSources(res.sources);
    setPhotoPerm(res.photoPermissionStatus);
  };

  const togglePhotoSelect = (fileId: string) => {
    setSelectedPhotos((prev) => {
      const next = new Set(prev);
      if (next.has(fileId)) next.delete(fileId);
      else next.add(fileId);
      return next;
    });
  };

  const surface = darkMode ? "bg-[#050505] text-zinc-100" : "bg-zinc-50 text-zinc-900";
  const card = darkMode ? "border-white/10 bg-white/[0.04]" : "border-zinc-200 bg-white";
  const muted = darkMode ? "text-zinc-400" : "text-zinc-600";

  return (
    <div className={`min-h-screen flex flex-col ${surface} safe-area-top`}>
      <header className={`flex items-center justify-between border-b px-4 py-3 ${darkMode ? "border-white/10 bg-[#090B0A]" : "border-zinc-200 bg-white"}`}>
        <div className="flex items-center gap-2.5">
          <div className="grid size-9 place-items-center rounded-lg border border-emerald-400/30 bg-emerald-400/15 text-emerald-300">
            <ShieldCheck className="size-5" />
          </div>
          <div>
            <h1 className="text-sm font-semibold tracking-tight">LifeLens AI</h1>
            <p className={`text-[11px] ${muted}`}>
              Offline Mobile · {files.length} local file{files.length === 1 ? "" : "s"}
            </p>
          </div>
        </div>
        <button
          type="button"
          onClick={() => setDarkMode((prev) => !prev)}
          aria-label="Toggle theme"
          className={`grid size-11 place-items-center rounded-lg border ${card}`}
        >
          {darkMode ? <Sun className="size-4" /> : <Moon className="size-4" />}
        </button>
      </header>

      <main className="flex-1 overflow-y-auto px-4 py-4 pb-24 space-y-4">
        {errorMsg && (
          <div className="flex items-center justify-between rounded-xl border border-rose-500/30 bg-rose-500/10 px-3 py-2 text-xs text-rose-300">
            <span>{errorMsg}</span>
            <button type="button" onClick={() => setErrorMsg(null)} aria-label="Dismiss error">
              <X className="size-4" />
            </button>
          </div>
        )}

        {tab === "search" && (
          <>
            <div className={`rounded-xl border p-3 ${card}`}>
              <label htmlFor="mobile-search-input" className="sr-only">
                Search phone or laptop files
              </label>
              <div className="flex items-center gap-2">
                <Search className={`size-4 shrink-0 ${muted}`} />
                <input
                  id="mobile-search-input"
                  type="search"
                  value={query}
                  onChange={(e) => setQuery(e.target.value)}
                  placeholder="Search documents, notes, or photos..."
                  className="w-full bg-transparent text-sm outline-none placeholder:text-zinc-500"
                />
              </div>
            </div>

            <div className="flex gap-2 overflow-x-auto pb-1">
              {SOURCES.map((item) => {
                const Icon = item.icon;
                const active = source === item.id;
                return (
                  <button
                    key={item.id}
                    type="button"
                    onClick={() => setSource(item.id)}
                    className={`flex min-h-[44px] shrink-0 items-center gap-1.5 rounded-lg border px-3 text-xs font-medium transition ${
                      active ? "border-emerald-400/40 bg-emerald-400/15 text-emerald-300" : `${card} ${muted}`
                    }`}
                  >
                    <Icon className="size-3.5" />
                    {item.label}
                  </button>
                );
              })}
            </div>

            <div className="flex flex-wrap gap-2">
              {MODES.map((item) => {
                const active = mode === item.id;
                const aiReady = Boolean(modelStatus?.installed);
                const visualReady = Boolean(visualModelStatus?.installed);
                const supported =
                  item.id === "exact" ||
                  item.id === "keyword" ||
                  (item.id === "semantic" && aiReady) ||
                  (item.id === "visual" && visualReady) ||
                  (item.id === "hybrid" && (aiReady || visualReady));
                return (
                  <button
                    key={item.id}
                    type="button"
                    onClick={() => setMode(item.id)}
                    className={`min-h-[40px] rounded-full border px-3 text-xs font-medium transition ${
                      active
                        ? "border-emerald-400/40 bg-emerald-400/15 text-emerald-300"
                        : supported
                          ? `${card} ${muted}`
                          : `${card} text-zinc-500 opacity-60`
                    }`}
                  >
                    {item.label}{supported ? "" : " (Model req.)"}
                  </button>
                );
              })}
              {Boolean(visualModelStatus?.installed) && (
                <button
                  type="button"
                  onClick={() => void handleFindSimilarImages()}
                  className={`min-h-[40px] rounded-full border px-3 text-xs font-medium text-emerald-300 border-emerald-400/35 bg-emerald-400/10`}
                >
                  Search by Photo
                </button>
              )}
            </div>

            {mode !== "exact" && (
              <div className={`flex flex-wrap items-center justify-between gap-2 rounded-xl border px-3 py-2 text-xs ${card}`}>
                <label className="flex items-center gap-2">
                  <span className={muted}>Relevance ≥ {searchThreshold.toFixed(2)}</span>
                  <input
                    type="range"
                    min={0}
                    max={0.9}
                    step={0.05}
                    value={searchThreshold}
                    onChange={(e) => setSearchThreshold(Number(e.target.value))}
                    className="w-24 accent-emerald-400"
                  />
                </label>
                <select
                  value={searchSort}
                  onChange={(e) => setSearchSort(e.target.value as "relevance" | "name" | "recent" | "size")}
                  aria-label="Sort search results"
                  className="rounded-lg border border-white/10 bg-transparent px-2 py-1 text-xs"
                >
                  <option value="relevance" className="bg-zinc-900">Relevance</option>
                  <option value="name" className="bg-zinc-900">Name</option>
                  <option value="recent" className="bg-zinc-900">Recent</option>
                  <option value="size" className="bg-zinc-900">Size</option>
                </select>
              </div>
            )}

            <div className="flex gap-1.5 overflow-x-auto pb-1">
              {(["all", "document", "pdf", "text", "image", "other"] as const).map((f) => (
                <button
                  key={f}
                  type="button"
                  onClick={() => setSearchFilter(f === "document" ? "pdf" : f)}
                  className={`min-h-[34px] shrink-0 rounded-full border px-3 text-xs capitalize ${
                    (f === "document" ? searchFilter === "pdf" : searchFilter === f)
                      ? "border-emerald-400/40 bg-emerald-400/15 text-emerald-300"
                      : `${card} ${muted}`
                  }`}
                >
                  {f}
                </button>
              ))}
              <button
                type="button"
                onClick={() => setOfflineOnly((prev) => !prev)}
                className={`min-h-[34px] shrink-0 rounded-full border px-3 text-xs ${
                  offlineOnly
                    ? "border-emerald-400/40 bg-emerald-400/15 text-emerald-300"
                    : `${card} ${muted}`
                }`}
              >
                Offline only
              </button>
            </div>

            {source === "phone" && (mode === "semantic" || mode === "hybrid") && !modelStatus?.installed ? (
              <section className={`rounded-xl border p-4 text-xs ${card} ${muted}`}>
                {mode.toUpperCase()} search requires installing the local AI model in <strong>Settings → On-Device AI Model</strong>.
              </section>
            ) : !query.trim() ? (
              <section className={`rounded-xl border p-4 space-y-1.5 ${card}`}>
                <h2 className="text-sm font-semibold">
                  {source === "phone"
                    ? "Offline Phone Search Ready"
                    : source === "laptop"
                      ? "Authenticated Laptop Search"
                      : "Unified Cross-Device Search"}
                </h2>
                <p className={`text-xs leading-relaxed ${muted}`}>
                  {searchStats
                    ? `${searchStats.indexedDocuments} phone file(s) · ${offlineFiles.length} offline laptop cop${offlineFiles.length === 1 ? "y" : "ies"} · ${pairedLaptops.length} paired laptop(s).`
                    : `${files.length} local file(s) discovered.`}
                </p>
              </section>
            ) : searchLoading && federatedResults.length === 0 ? (
              <div className={`flex items-center justify-between gap-2 rounded-xl border p-4 text-xs ${card} ${muted}`}>
                <div className="flex items-center gap-2">
                  <Loader2 className="size-4 animate-spin" />
                  Searching {source === "all" ? "Phone & Laptop" : source}…
                </div>
                <button
                  type="button"
                  onClick={() => void LifeLensNative.cancelFederatedSearch().then(() => setSearchLoading(false))}
                  className="rounded-md border border-white/15 px-2 py-1 text-[11px]"
                >
                  Cancel
                </button>
              </div>
            ) : federatedResults.length === 0 ? (
              <section className={`rounded-xl border p-4 space-y-2 text-xs ${card} ${muted}`}>
                {searchNotice && (
                  <div className="flex items-center gap-1.5 text-amber-300">
                    <CloudOff className="size-3.5 shrink-0" />
                    <span>{searchNotice}</span>
                  </div>
                )}
                <div>No {source} {mode} matches found for "{query.trim()}".</div>
              </section>
            ) : (
              <section className="space-y-2">
                <div className={`flex items-center justify-between text-[11px] ${muted}`}>
                  <span>
                    {searchTotal} {source === "all" ? "unified" : source} {mode} result{searchTotal === 1 ? "" : "s"}
                  </span>
                  {partialFailure && (
                    <span className="text-amber-300">Partial results</span>
                  )}
                </div>
                {searchNotice && (
                  <div className="rounded-lg border border-amber-500/30 bg-amber-500/10 px-3 py-2 text-[11px] text-amber-300">
                    {searchNotice}
                  </div>
                )}
                {federatedResults.map((item) => {
                  const sourceBadge =
                    item.offlineCacheStatus === "on_phone"
                      ? "On this phone"
                      : item.offlineCacheStatus === "stale_copy"
                        ? "Stale copy"
                        : item.offlineCacheStatus === "cached_copy"
                          ? "Cached copy"
                          : item.offlineCacheStatus === "available_offline"
                            ? "Available offline"
                            : `On ${item.sourceDeviceName}`;
                  const saveKey = `${item.sourceDeviceId}:${item.opaqueFileId}`;
                  const existingCache = offlineFiles.find(
                    (c) => (c.laptopId === item.sourceDeviceId && c.remoteFileId === item.opaqueFileId) || c.localFileId === item.opaqueFileId,
                  );
                  return (
                    <div
                      key={item.compositeId}
                      className={`w-full rounded-xl border p-3 text-left space-y-2 transition hover:border-emerald-400/40 ${card}`}
                    >
                      <button
                        type="button"
                        onClick={() => void handleOpenFederatedPreview(item)}
                        className="w-full text-left space-y-1.5"
                      >
                        <div className="flex items-center justify-between gap-2">
                          <span className="truncate text-xs font-semibold">{item.fileName}</span>
                          <span className="shrink-0 rounded-full border border-emerald-400/30 bg-emerald-400/10 px-2 py-0.5 text-[10px] text-emerald-300">
                            {sourceBadge}
                          </span>
                        </div>
                        {item.snippet && (
                          <p className={`line-clamp-2 text-[11px] leading-relaxed ${muted}`}>{item.snippet}</p>
                        )}
                        <div className={`text-[10px] ${muted} flex flex-wrap items-center gap-2`}>
                          <span>{item.matchSummary}</span>
                          {item.duplicateCopies.length > 1 && (
                            <span className="rounded border border-white/15 px-1.5 py-0.5 text-[10px]">
                              {item.duplicateCopies.length} copies ({item.duplicateCopies.map((c) => c.sourceDeviceName).join(", ")})
                            </span>
                          )}
                        </div>
                      </button>
                      <div className="flex flex-wrap items-center gap-2 pt-0.5 text-[11px]">
                        <button
                          type="button"
                          onClick={() => void handleOpenFederatedPreview(item)}
                          className="rounded-md border border-white/15 px-2 py-1 text-[11px]"
                        >
                          Preview
                        </button>
                        {item.fileType === "image" && item.providerIdentity !== "laptop_remote" && Boolean(visualModelStatus?.installed) && (
                          <button
                            type="button"
                            onClick={() => void handleFindSimilarImages(item.opaqueFileId)}
                            className="rounded-md border border-emerald-400/35 px-2 py-1 text-[11px] text-emerald-300"
                          >
                            Find Similar
                          </button>
                        )}
                        {item.providerIdentity === "laptop_remote" && item.downloadAvailable && !existingCache && (
                          <button
                            type="button"
                            disabled={Boolean(savingOfflineIds[saveKey])}
                            onClick={() => void handleSaveOffline(item.sourceDeviceId, item.opaqueFileId)}
                            className="flex items-center gap-1 rounded-md border border-emerald-400/35 bg-emerald-400/10 px-2 py-1 text-[11px] text-emerald-300 disabled:opacity-50"
                          >
                            <Download className="size-3" />
                            {savingOfflineIds[saveKey] ? "Saving…" : "Keep Available Offline"}
                          </button>
                        )}
                        {existingCache && (
                          <button
                            type="button"
                            onClick={() => void handleRemoveOffline(existingCache.cacheId)}
                            className="rounded-md border border-rose-500/30 px-2 py-1 text-[11px] text-rose-300"
                          >
                            Remove Offline Copy
                          </button>
                        )}
                      </div>
                    </div>
                  );
                })}
                {federatedResults.length < searchTotal && (
                  <button
                    type="button"
                    disabled={searchLoading}
                    onClick={() => void handleLoadMoreSearch()}
                    className={`w-full rounded-xl border py-2.5 text-xs font-medium ${card}`}
                  >
                    {searchLoading ? "Loading…" : `Load more (${federatedResults.length} / ${searchTotal})`}
                  </button>
                )}
              </section>
            )}
          </>
        )}

        {tab === "library" && (
          <>
            <div className="grid grid-cols-2 gap-2">
              <button
                type="button"
                disabled={busy}
                onClick={handlePickDocuments}
                className="flex min-h-[44px] items-center justify-center gap-2 rounded-xl border border-emerald-400/35 bg-emerald-400/15 px-3 text-xs font-semibold text-emerald-300 disabled:opacity-50"
              >
                <Plus className="size-4" />
                Add Files
              </button>
              <button
                type="button"
                disabled={busy}
                onClick={handlePickFolder}
                className={`flex min-h-[44px] items-center justify-center gap-2 rounded-xl border px-3 text-xs font-semibold ${card} disabled:opacity-50`}
              >
                <FolderPlus className="size-4" />
                Add Folder
              </button>
            </div>

            {documentSources.length > 0 && (
              <section className="space-y-2">
                <h2 className={`text-xs font-semibold uppercase tracking-wider ${muted}`}>Connected Sources</h2>
                {documentSources.map((src) => (
                  <div key={src.sourceId} className={`rounded-xl border p-3 space-y-2 ${card}`}>
                    <div className="flex items-start justify-between gap-2">
                      <div className="min-w-0">
                        <div className="truncate text-xs font-semibold">{src.displayName}</div>
                        <div className={`text-[11px] ${muted}`}>
                          {src.fileCount} item(s) · {src.permissionStatus} · {src.scanStatus}
                          {src.scanStatus === "scanning" && scanProgress[src.sourceId] !== undefined
                            ? ` (${scanProgress[src.sourceId]} scanned)`
                            : ""}
                        </div>
                      </div>
                      <div className="flex items-center gap-1">
                        {src.scanStatus === "scanning" ? (
                          <button
                            type="button"
                            onClick={() => void handleCancelScan(src.sourceId)}
                            className="rounded-lg border border-amber-400/30 px-2 py-1 text-[11px] text-amber-300"
                          >
                            Cancel
                          </button>
                        ) : (
                          <button
                            type="button"
                            onClick={() => void handleRefreshSource(src.sourceId)}
                            aria-label={`Refresh ${src.displayName}`}
                            className="grid size-9 place-items-center rounded-lg border border-white/10"
                          >
                            <RefreshCw className="size-3.5" />
                          </button>
                        )}
                        <button
                          type="button"
                          onClick={() => void handleRemoveSource(src.sourceId)}
                          aria-label={`Remove ${src.displayName}`}
                          className="grid size-9 place-items-center rounded-lg border border-white/10 text-rose-400"
                        >
                          <Trash2 className="size-3.5" />
                        </button>
                      </div>
                    </div>
                    {src.permissionStatus === "revoked" && (
                      <button
                        type="button"
                        onClick={src.category === "folder" ? handlePickFolder : handlePickDocuments}
                        className="flex items-center gap-1.5 text-[11px] text-amber-300 underline"
                      >
                        <ShieldAlert className="size-3.5" />
                        Permission revoked — tap to reauthorize
                      </button>
                    )}
                  </div>
                ))}
              </section>
            )}

            <div className="flex gap-1.5 overflow-x-auto pb-1">
              {(["all", "pdf", "docx", "text", "image", "other"] as LibraryFilter[]).map((f) => (
                <button
                  key={f}
                  type="button"
                  onClick={() => setFilter(f)}
                  className={`min-h-[36px] shrink-0 rounded-full border px-3 text-xs capitalize ${
                    filter === f ? "border-emerald-400/40 bg-emerald-400/15 text-emerald-300" : `${card} ${muted}`
                  }`}
                >
                  {f}
                </button>
              ))}
            </div>

            {documentFiles.length === 0 ? (
              <section className={`rounded-xl border p-4 text-xs ${card} ${muted}`}>
                No documents discovered yet. Use "Add Files" or "Add Folder" to authorize local phone files.
              </section>
            ) : (
              <section className="space-y-2">
                {documentFiles.map((file) => (
                  <button
                    key={file.fileId}
                    type="button"
                    onClick={() => void handleOpenPreview(file)}
                    className={`w-full rounded-xl border p-3 text-left transition hover:border-emerald-400/40 ${card}`}
                  >
                    <div className="flex items-center justify-between gap-2">
                      <div className="flex min-w-0 items-center gap-2.5">
                        <FileText className="size-4 shrink-0 text-emerald-300" />
                        <div className="min-w-0">
                          <div className="truncate text-xs font-medium">{file.displayName}</div>
                          <div className={`text-[11px] ${muted}`}>
                            {formatBytes(file.sizeBytes)} · {file.extension || "file"} ·{" "}
                            {file.isCloudOnly ? "Cloud-only" : file.extractionSupported ? "Extractable" : "Metadata only"}
                          </div>
                        </div>
                      </div>
                      <span className="shrink-0 text-[11px] text-emerald-300">
                        {file.previewAvailable ? "Preview" : "Info"}
                      </span>
                    </div>
                  </button>
                ))}
              </section>
            )}

            <section className="space-y-2 pt-2">
              <div className="flex items-center justify-between">
                <h2 className={`text-xs font-semibold uppercase tracking-wider ${muted}`}>
                  Offline Laptop Files ({offlineFiles.length})
                </h2>
                {offlineFiles.length > 0 && (
                  <button
                    type="button"
                    disabled={syncingOffline}
                    onClick={() => void handleSyncAllOffline()}
                    className="rounded-md border border-emerald-400/35 px-2 py-1 text-[11px] text-emerald-300 disabled:opacity-50"
                  >
                    {syncingOffline ? "Syncing…" : "Sync All"}
                  </button>
                )}
              </div>
              {offlineFiles.length === 0 ? (
                <div className={`rounded-xl border p-3 text-xs ${card} ${muted}`}>
                  No laptop files saved offline yet. Use "Keep Available Offline" on any Laptop search result.
                </div>
              ) : (
                offlineFiles.map((entry) => (
                  <div key={entry.cacheId} className={`rounded-xl border p-3 space-y-2 ${card}`}>
                    <div className="flex items-start justify-between gap-2">
                      <div className="min-w-0">
                        <div className="truncate text-xs font-semibold">{entry.fileName}</div>
                        <div className={`text-[11px] ${muted}`}>
                          {formatBytes(entry.fileSize)} · {entry.laptopName} · {entry.cacheState}
                        </div>
                      </div>
                      <span className="shrink-0 rounded-full border border-emerald-400/30 bg-emerald-400/10 px-2 py-0.5 text-[10px] text-emerald-300">
                        {entry.authorizationState === "REVOKED" ? "Revoked" : "Offline Copy"}
                      </span>
                    </div>
                    <div className="flex flex-wrap gap-2 text-[11px]">
                      <button
                        type="button"
                        onClick={() => void handleRefreshOffline(entry.cacheId)}
                        className="rounded-md border border-white/15 px-2.5 py-1"
                      >
                        Refresh
                      </button>
                      <button
                        type="button"
                        onClick={() => void handleRemoveOffline(entry.cacheId)}
                        className="rounded-md border border-rose-500/30 px-2.5 py-1 text-rose-300"
                      >
                        Remove Offline Copy
                      </button>
                    </div>
                  </div>
                ))
              )}
            </section>
          </>
        )}

        {tab === "photos" && (
          <>
            <div className="grid grid-cols-2 gap-2">
              <button
                type="button"
                disabled={busy}
                onClick={handlePickPhotos}
                className="flex min-h-[44px] items-center justify-center gap-2 rounded-xl border border-emerald-400/35 bg-emerald-400/15 px-3 text-xs font-semibold text-emerald-300 disabled:opacity-50"
              >
                <ImageIcon className="size-4" />
                Select Photos
              </button>
              <button
                type="button"
                disabled={busy}
                onClick={handleConnectPhotoLibrary}
                className={`flex min-h-[44px] items-center justify-center gap-2 rounded-xl border px-3 text-xs font-semibold ${card} disabled:opacity-50`}
              >
                <FolderOpen className="size-4" />
                Connect Library
              </button>
            </div>

            <div className={`flex flex-wrap items-center justify-between gap-2 rounded-xl border px-3 py-2 text-xs ${card}`}>
              <span className={muted}>
                Photo access: <strong className="text-emerald-300">{photoPerm}</strong>
                {visualStats ? ` · AI-indexed: ${visualStats.indexedImages}/${visualStats.totalImages} · Pending: ${visualStats.pendingImages} · Failed: ${visualStats.failedImages}` : ""}
                {selectedPhotos.size > 0 ? ` · ${selectedPhotos.size} selected` : ""}
              </span>
              {Boolean(visualModelStatus?.installed) && (
                <div className="flex gap-1.5">
                  <button
                    type="button"
                    onClick={() => void LifeLensNative.startVisualIndexing({}).then(() => loadAllSourcesAndFiles())}
                    className="rounded-md border border-emerald-400/35 bg-emerald-400/15 px-2 py-1 text-[11px] font-medium text-emerald-300"
                  >
                    Index Photos
                  </button>
                  <button
                    type="button"
                    onClick={() => void LifeLensNative.startOcrIndexing({ scriptHint: ocrScriptHint }).then(() => loadAllSourcesAndFiles())}
                    className="rounded-md border border-white/15 px-2 py-1 text-[11px]"
                  >
                    Run OCR
                  </button>
                  {(visualStats?.failedImages ?? 0) > 0 && (
                    <button
                      type="button"
                      onClick={() => void LifeLensNative.retryFailedVisualIndexing({}).then(() => loadAllSourcesAndFiles())}
                      className="rounded-md border border-amber-400/35 px-2 py-1 text-[11px] text-amber-300"
                    >
                      Retry Failed
                    </button>
                  )}
                </div>
              )}
              {photoSources.length > 0 && (
                <button
                  type="button"
                  onClick={() => void handleRefreshSource(photoSources[0].sourceId)}
                  className="flex items-center gap-1 text-emerald-300"
                >
                  <RefreshCw className="size-3.5" />
                  Refresh
                </button>
              )}
            </div>

            {photoFiles.length === 0 ? (
              <section className={`rounded-xl border p-4 text-xs ${card} ${muted}`}>
                No photos authorized yet. Use "Select Photos" (Android Photo Picker) or "Connect Library".
              </section>
            ) : (
              <div className="grid grid-cols-3 gap-2">
                {photoFiles.map((photo) => {
                  const thumb = thumbnails[photo.fileId];
                  const isSelected = selectedPhotos.has(photo.fileId);
                  return (
                    <div
                      key={photo.fileId}
                      className={`relative aspect-square overflow-hidden rounded-xl border ${
                        isSelected ? "border-emerald-400 ring-2 ring-emerald-400/40" : "border-white/10"
                      } bg-white/[0.03]`}
                    >
                      <button
                        type="button"
                        onClick={() => void handleOpenPreview(photo)}
                        className="h-full w-full"
                      >
                        {thumb ? (
                          <img src={thumb} alt={photo.displayName} className="h-full w-full object-cover" loading="lazy" />
                        ) : (
                          <div className="grid h-full w-full place-items-center p-2 text-[10px] text-zinc-500">
                            {photo.displayName}
                          </div>
                        )}
                      </button>
                      <button
                        type="button"
                        onClick={() => togglePhotoSelect(photo.fileId)}
                        aria-label={`Select ${photo.displayName}`}
                        className={`absolute right-1.5 top-1.5 grid size-6 place-items-center rounded-full border text-[10px] font-bold ${
                          isSelected ? "border-emerald-300 bg-emerald-400 text-black" : "border-white/30 bg-black/60 text-white"
                        }`}
                      >
                        {isSelected ? "✓" : ""}
                      </button>
                    </div>
                  );
                })}
              </div>
            )}
          </>
        )}

        {tab === "devices" && (
          <div className="space-y-4">
            <section className={`rounded-xl border p-4 space-y-3 ${card}`}>
              <h2 className="text-sm font-semibold">Pair Laptop (Private HTTPS)</h2>
              <div className="space-y-2 text-xs">
                <input
                  value={pairUrl}
                  onChange={(e) => setPairUrl(e.target.value)}
                  placeholder="https://your-laptop.ts.net"
                  aria-label="Laptop HTTPS URL"
                  className="w-full rounded-lg border border-white/15 bg-transparent px-3 py-2 text-xs"
                />
                <div className="grid grid-cols-2 gap-2">
                  <input
                    value={pairChallengeId}
                    onChange={(e) => setPairChallengeId(e.target.value)}
                    placeholder="Challenge ID"
                    aria-label="Pairing Challenge ID"
                    className="rounded-lg border border-white/15 bg-transparent px-3 py-2 text-xs"
                  />
                  <input
                    value={pairCode}
                    onChange={(e) => setPairCode(e.target.value)}
                    placeholder="6-digit code"
                    aria-label="Pairing Code"
                    className="rounded-lg border border-white/15 bg-transparent px-3 py-2 text-xs"
                  />
                </div>
                <input
                  value={pairName}
                  onChange={(e) => setPairName(e.target.value)}
                  placeholder="Laptop display name"
                  aria-label="Laptop display name"
                  className="w-full rounded-lg border border-white/15 bg-transparent px-3 py-2 text-xs"
                />
                <div className="flex flex-wrap gap-2">
                  <button
                    type="button"
                    onClick={() => {
                      setErrorMsg(null);
                      void LifeLensNative.startLaptopPairing({
                        baseUrl: pairUrl,
                        challengeId: pairChallengeId,
                        code: pairCode,
                      })
                        .then((r) => setPendingChallengeId(r.challengeId))
                        .catch((err) => setErrorMsg(err instanceof Error ? err.message : "Pairing request failed."));
                    }}
                    className="rounded-lg border border-emerald-400/35 bg-emerald-400/15 px-3 py-2 text-xs font-medium text-emerald-300"
                  >
                    Request Pairing
                  </button>
                  {pendingChallengeId && (
                    <button
                      type="button"
                      onClick={() => {
                        void LifeLensNative.pollLaptopPairingStatus({
                          baseUrl: pairUrl,
                          challengeId: pendingChallengeId,
                          displayName: pairName,
                        })
                          .then((res) => {
                            if (res.approved) {
                              setPendingChallengeId(null);
                              setPairChallengeId("");
                              setPairCode("");
                              void loadAllSourcesAndFiles();
                            } else {
                              setErrorMsg("Still waiting for approval on your laptop.");
                            }
                          })
                          .catch((err) => setErrorMsg(err instanceof Error ? err.message : "Approval check failed."));
                      }}
                      className="rounded-lg border border-amber-400/35 px-3 py-2 text-xs font-medium text-amber-300"
                    >
                      Check Laptop Approval
                    </button>
                  )}
                </div>
              </div>
            </section>

            <section className={`rounded-xl border p-4 space-y-3 ${card}`}>
              <h2 className="text-sm font-semibold">Paired Laptops</h2>
              {pairedLaptops.length === 0 ? (
                <p className={`text-xs ${muted}`}>No laptops paired yet. Phone-local offline search remains active.</p>
              ) : (
                <div className="space-y-2">
                  {pairedLaptops.map((lap) => (
                    <div key={lap.laptopId} className="rounded-lg border border-white/10 p-3 text-xs space-y-2">
                      <div className="flex items-center justify-between">
                        <span className="font-semibold">{lap.displayName}</span>
                        <span className="font-mono text-[11px] text-emerald-300">{lap.connectionState}</span>
                      </div>
                      <div className={muted}>
                        {lap.baseUrl} · {offlineFiles.filter((f) => f.laptopId === lap.laptopId).length} offline file(s)
                      </div>
                      <div className="flex flex-wrap gap-2">
                        <button
                          type="button"
                          onClick={() =>
                            void LifeLensNative.getRemoteCapabilities({ laptopId: lap.laptopId })
                              .then((c) => {
                                setRemoteCaps(c);
                                void loadAllSourcesAndFiles();
                              })
                              .catch((err) => setErrorMsg(err instanceof Error ? err.message : "Connection check failed."))
                          }
                          className="rounded-md border border-emerald-400/35 px-2.5 py-1 text-[11px] text-emerald-300"
                        >
                          Connect &amp; Verify
                        </button>
                        <button
                          type="button"
                          onClick={() =>
                            void LifeLensNative.disconnectLaptop({ laptopId: lap.laptopId }).then(() => loadAllSourcesAndFiles())
                          }
                          className="rounded-md border border-white/15 px-2.5 py-1 text-[11px]"
                        >
                          Disconnect
                        </button>
                        <button
                          type="button"
                          onClick={() =>
                            void LifeLensNative.forgetLaptop({ laptopId: lap.laptopId }).then(() => loadAllSourcesAndFiles())
                          }
                          className="rounded-md border border-rose-500/30 px-2.5 py-1 text-[11px] text-rose-300"
                        >
                          Forget
                        </button>
                      </div>
                    </div>
                  ))}
                </div>
              )}
              {remoteCaps?.connected && remoteCaps.sharedSources && (
                <div className={`text-xs ${muted}`}>
                  Shared laptop folders: {remoteCaps.sharedSources.map((s) => s.display_name).join(", ") || "None"}
                </div>
              )}
            </section>

            <section className={`rounded-xl border p-4 space-y-2 ${card}`}>
              <h2 className="text-sm font-semibold">This Android Device</h2>
              <div className={`text-xs ${muted}`}>Offline-ready native storage &amp; AI active ({sources.length} authorized source(s))</div>
            </section>
          </div>
        )}

        {tab === "settings" && (
          <div className="space-y-4">
            <section className={`rounded-xl border p-4 space-y-3 ${card}`}>
              <div className="flex items-center justify-between">
                <h2 className="text-sm font-semibold">Indexing Dashboard</h2>
                <div className="flex gap-2">
                  <button
                    type="button"
                    onClick={() => void LifeLensNative.startIndexing({}).then(() => loadAllSourcesAndFiles())}
                    className="rounded-lg border border-emerald-400/35 bg-emerald-400/15 px-2.5 py-1 text-[11px] font-medium text-emerald-300"
                  >
                    Refresh Index
                  </button>
                  {(libraryStats?.failedFiles ?? 0) > 0 && (
                    <button
                      type="button"
                      onClick={() => void LifeLensNative.retryFailedFiles().then(() => loadAllSourcesAndFiles())}
                      className="rounded-lg border border-amber-400/35 bg-amber-400/15 px-2.5 py-1 text-[11px] font-medium text-amber-300"
                    >
                      Retry Failed
                    </button>
                  )}
                </div>
              </div>
              {libraryStats ? (
                <dl className="grid grid-cols-2 gap-x-4 gap-y-1.5 text-xs">
                  <dt className={muted}>Discovered / Indexed</dt>
                  <dd className="font-mono">{libraryStats.totalDiscoveredFiles} / {libraryStats.totalIndexedMetadata}</dd>
                  <dt className={muted}>Documents / Images</dt>
                  <dd className="font-mono">{libraryStats.totalDocuments} / {libraryStats.totalImages}</dd>
                  <dt className={muted}>Duplicate Groups</dt>
                  <dd className="font-mono">{libraryStats.duplicateContentGroups}</dd>
                  <dt className={muted}>Pending / Failed / Unavail.</dt>
                  <dd className="font-mono">{libraryStats.pendingFiles} / {libraryStats.failedFiles} / {libraryStats.unavailableFiles}</dd>
                  <dt className={muted}>DB / Cache Size</dt>
                  <dd className="font-mono">{formatBytes(libraryStats.databaseSizeBytes)} / {formatBytes(libraryStats.previewCacheSizeBytes)}</dd>
                </dl>
              ) : (
                <p className={`text-xs ${muted}`}>Loading local database statistics…</p>
              )}
              {indexingErrors.length > 0 && (
                <div className="rounded-lg border border-rose-500/25 bg-rose-500/10 p-2.5 text-[11px] text-rose-300">
                  Recent error: {indexingErrors[0].errorCode} — {indexingErrors[0].message}
                </div>
              )}
            </section>

            <section className={`rounded-xl border p-4 space-y-3 ${card}`}>
              <div className="flex items-center justify-between">
                <h2 className="text-sm font-semibold">Storage & Permissions</h2>
                <button
                  type="button"
                  onClick={() => void handleRefreshPermissions()}
                  className="flex items-center gap-1 text-xs text-emerald-300"
                >
                  <RefreshCw className="size-3.5" />
                  Verify
                </button>
              </div>
              <div className={`text-xs ${muted}`}>
                Photo Library Permission: <span className="font-mono text-zinc-200">{photoPerm}</span>
              </div>
              {sources.length === 0 ? (
                <p className={`text-xs ${muted}`}>No authorized sources configured.</p>
              ) : (
                <div className="space-y-2">
                  {sources.map((src) => (
                    <div key={src.sourceId} className="flex items-center justify-between rounded-lg border border-white/10 px-3 py-2 text-xs">
                      <div className="min-w-0">
                        <div className="truncate font-medium">{src.displayName}</div>
                        <div className={muted}>{src.category} · {src.permissionStatus}</div>
                      </div>
                      <button
                        type="button"
                        onClick={() => void handleRemoveSource(src.sourceId)}
                        className="text-rose-400"
                      >
                        Remove
                      </button>
                    </div>
                  ))}
                </div>
              )}
            </section>

            <section className={`rounded-xl border p-4 space-y-3 ${card}`}>
              <h2 className="text-sm font-semibold">On-Device AI Model</h2>
              {modelStatus ? (
                <div className="space-y-2 text-xs">
                  <div className={muted}>
                    Model: <span className="font-mono text-zinc-200">{modelStatus.modelName ?? "Not installed"}</span> ({modelStatus.status})
                  </div>
                  {modelStatus.installed && (
                    <div className={muted}>
                      {modelStatus.dimension}-dim · {modelStatus.quantizationFormat} · {formatBytes(modelStatus.storageBytes)}
                    </div>
                  )}
                  {vectorStats && (
                    <div className={muted}>
                      AI-indexed docs: <span className="font-mono">{vectorStats.indexedDocuments}</span> · Pending: <span className="font-mono">{vectorStats.pendingEmbeddings}</span> · Vectors: <span className="font-mono">{vectorStats.storedVectors}</span>
                    </div>
                  )}
                  <div className="flex flex-wrap gap-2 pt-1">
                    <button
                      type="button"
                      onClick={() => void LifeLensNative.importModel().then(() => loadAllSourcesAndFiles())}
                      className="rounded-lg border border-emerald-400/35 bg-emerald-400/15 px-3 py-1.5 text-xs font-medium text-emerald-300"
                    >
                      Import Model (.zip)
                    </button>
                    {modelStatus.installed && (
                      <>
                        <button
                          type="button"
                          onClick={() => void LifeLensNative.startEmbeddingIndexing({}).then(() => loadAllSourcesAndFiles())}
                          className="rounded-lg border border-white/15 px-3 py-1.5 text-xs font-medium"
                        >
                          Generate Embeddings
                        </button>
                        <button
                          type="button"
                          onClick={() => void LifeLensNative.removeModel({}).then(() => loadAllSourcesAndFiles())}
                          className="rounded-lg border border-rose-500/30 px-3 py-1.5 text-xs font-medium text-rose-300"
                        >
                          Remove Model
                        </button>
                      </>
                    )}
                  </div>
                </div>
              ) : (
                <p className={`text-xs ${muted}`}>Checking model status…</p>
              )}
            </section>

            <section className={`rounded-xl border p-4 space-y-3 ${card}`}>
              <h2 className="text-sm font-semibold">On-Device Visual AI Model</h2>
              {visualModelStatus ? (
                <div className="space-y-2 text-xs">
                  <div className={muted}>
                    Model: <span className="font-mono text-zinc-200">{visualModelStatus.modelName ?? "Not installed"}</span> ({visualModelStatus.status})
                  </div>
                  {visualModelStatus.installed && (
                    <div className={muted}>
                      {visualModelStatus.dimension}-dim · {visualModelStatus.quantizationFormat} · {visualModelStatus.runtime ?? "ONNX Runtime"} · {formatBytes(visualModelStatus.storageBytes)}
                    </div>
                  )}
                  {visualStats && (
                    <div className={muted}>
                      AI-indexed photos: <span className="font-mono">{visualStats.indexedImages}/{visualStats.totalImages}</span> · Pending: <span className="font-mono">{visualStats.pendingImages}</span> · Vectors: <span className="font-mono">{visualStats.storedVisualVectors}</span>
                    </div>
                  )}
                  <div className="flex flex-wrap gap-2 pt-1">
                    <button
                      type="button"
                      onClick={() => void LifeLensNative.importVisualModel().then(() => loadAllSourcesAndFiles())}
                      className="rounded-lg border border-emerald-400/35 bg-emerald-400/15 px-3 py-1.5 text-xs font-medium text-emerald-300"
                    >
                      Import Visual Model (.zip)
                    </button>
                    {visualModelStatus.installed && (
                      <>
                        <button
                          type="button"
                          onClick={() => void LifeLensNative.startVisualIndexing({}).then(() => loadAllSourcesAndFiles())}
                          className="rounded-lg border border-white/15 px-3 py-1.5 text-xs font-medium"
                        >
                          Index Photos
                        </button>
                        <button
                          type="button"
                          onClick={() => void LifeLensNative.removeVisualModel({}).then(() => loadAllSourcesAndFiles())}
                          className="rounded-lg border border-rose-500/30 px-3 py-1.5 text-xs font-medium text-rose-300"
                        >
                          Remove Visual Model
                        </button>
                      </>
                    )}
                  </div>
                </div>
              ) : (
                <p className={`text-xs ${muted}`}>Checking visual model status…</p>
              )}
            </section>

            <section className={`rounded-xl border p-4 space-y-3 ${card}`}>
              <h2 className="text-sm font-semibold">Offline OCR & Document Processing</h2>
              {extractionStats && (
                <div className={`text-xs ${muted}`}>
                  Docs extracted: <span className="font-mono">{extractionStats.extractedDocuments}</span> · Photo OCR:{" "}
                  <span className="font-mono">{extractionStats.ocrIndexedImages}</span> · Pending:{" "}
                  <span className="font-mono">{extractionStats.pendingFiles}</span> · Failed:{" "}
                  <span className="font-mono">{extractionStats.failedFiles}</span>
                </div>
              )}
              <div className="space-y-1 text-xs">
                {ocrModels.map((m) => (
                  <div key={m.engineId} className={muted}>
                    {m.engineName} ({m.version}) · {m.languages.join(", ")} · {m.bundledOffline ? "Offline Ready" : "Unavailable"}
                  </div>
                ))}
              </div>
              <div className="flex flex-wrap items-center gap-2 text-xs">
                <label className={muted}>
                  OCR Script:{" "}
                  <select
                    value={ocrScriptHint}
                    onChange={(e) => setOcrScriptHint(e.target.value as "auto" | "latin" | "devanagari")}
                    className="rounded-md border border-white/15 bg-transparent px-2 py-1 text-xs"
                  >
                    <option value="auto" className="bg-zinc-900">Auto (Latin + Devanagari)</option>
                    <option value="latin" className="bg-zinc-900">Latin (English / EU)</option>
                    <option value="devanagari" className="bg-zinc-900">Devanagari (Marathi / Hindi)</option>
                  </select>
                </label>
              </div>
              <div className="flex flex-wrap gap-2 pt-1">
                <button
                  type="button"
                  onClick={() => void LifeLensNative.startDocumentExtraction({ scriptHint: ocrScriptHint }).then(() => loadAllSourcesAndFiles())}
                  className="rounded-lg border border-emerald-400/35 bg-emerald-400/15 px-3 py-1.5 text-xs font-medium text-emerald-300"
                >
                  Extract Documents
                </button>
                <button
                  type="button"
                  onClick={() => void LifeLensNative.startOcrIndexing({ scriptHint: ocrScriptHint }).then(() => loadAllSourcesAndFiles())}
                  className="rounded-lg border border-white/15 px-3 py-1.5 text-xs font-medium"
                >
                  Run Full OCR
                </button>
              </div>
            </section>

            <section className={`rounded-xl border p-4 space-y-3 ${card}`}>
              <h2 className="text-sm font-semibold">Offline Cache &amp; Synchronization</h2>
              <div className={`text-xs ${muted}`}>
                {offlineCacheStatus
                  ? `${offlineCacheStatus.totalFiles} saved file(s) · ${formatBytes(offlineCacheStatus.totalBytes)} / ${formatBytes(offlineCacheStatus.quotaBytes)} (${formatBytes(offlineCacheStatus.availableStorageBytes)} free)`
                  : "Loading offline cache status..."}
              </div>
              {syncStatus && (
                <div className="space-y-2 text-xs">
                  <div className="flex items-center justify-between">
                    <span>Automatic background sync</span>
                    <button
                      type="button"
                      onClick={() => void handleUpdateSyncSettings({ autoSyncEnabled: !syncStatus.autoSyncEnabled })}
                      className={`rounded-full border px-3 py-1 text-[11px] ${
                        syncStatus.autoSyncEnabled ? "border-emerald-400/40 bg-emerald-400/15 text-emerald-300" : "border-white/15"
                      }`}
                    >
                      {syncStatus.autoSyncEnabled ? "Enabled" : "Manual only"}
                    </button>
                  </div>
                  <div className="flex items-center justify-between">
                    <span>Wi-Fi only sync</span>
                    <button
                      type="button"
                      onClick={() => void handleUpdateSyncSettings({ wifiOnly: !syncStatus.wifiOnly })}
                      className={`rounded-full border px-3 py-1 text-[11px] ${
                        syncStatus.wifiOnly ? "border-emerald-400/40 bg-emerald-400/15 text-emerald-300" : "border-white/15"
                      }`}
                    >
                      {syncStatus.wifiOnly ? "On" : "Off"}
                    </button>
                  </div>
                  <div className="flex items-center justify-between">
                    <span>Charging only sync</span>
                    <button
                      type="button"
                      onClick={() => void handleUpdateSyncSettings({ chargingOnly: !syncStatus.chargingOnly })}
                      className={`rounded-full border px-3 py-1 text-[11px] ${
                        syncStatus.chargingOnly ? "border-emerald-400/40 bg-emerald-400/15 text-emerald-300" : "border-white/15"
                      }`}
                    >
                      {syncStatus.chargingOnly ? "On" : "Off"}
                    </button>
                  </div>
                  <div className="flex items-center justify-between">
                    <span>Cache quota</span>
                    <select
                      aria-label="Offline cache storage quota"
                      value={Math.round((offlineCacheStatus?.quotaBytes ?? 262144000) / (1024 * 1024))}
                      onChange={(e) => void handleUpdateOfflineQuota(Number(e.target.value))}
                      className="rounded-md border border-white/15 bg-transparent px-2 py-1 text-xs"
                    >
                      <option value={100} className="bg-zinc-900">100 MB</option>
                      <option value={250} className="bg-zinc-900">250 MB</option>
                      <option value={500} className="bg-zinc-900">500 MB</option>
                      <option value={1024} className="bg-zinc-900">1 GB</option>
                    </select>
                  </div>
                </div>
              )}
              <button
                type="button"
                disabled={syncingOffline}
                onClick={() => void handleSyncAllOffline()}
                className="min-h-[40px] rounded-lg border border-emerald-400/35 bg-emerald-400/15 px-3 text-xs font-medium text-emerald-300 disabled:opacity-50"
              >
                {syncingOffline ? "Synchronizing…" : "Synchronize Offline Files Now"}
              </button>
            </section>

            <section className={`rounded-xl border p-4 space-y-3 ${card}`}>
              <h2 className="text-sm font-semibold">Preview Cache</h2>
              <div className={`text-xs ${muted}`}>
                {cacheStatus
                  ? `${cacheStatus.entryCount} cached item(s) · ${formatBytes(cacheStatus.totalBytes)} / ${formatBytes(cacheStatus.maxBytes)}`
                  : "Loading cache usage..."}
              </div>
              <button
                type="button"
                onClick={() => void handleClearCache()}
                className="min-h-[40px] rounded-lg border border-white/15 px-3 text-xs font-medium"
              >
                Clear Preview Cache
              </button>
            </section>

            <section className={`rounded-xl border p-4 space-y-3 ${card}`}>
              <h2 className="text-sm font-semibold">Native Platform Diagnostics</h2>
              {caps ? (
                <dl className="grid grid-cols-2 gap-2 text-xs">
                  <dt className={muted}>Platform</dt>
                  <dd className="font-mono">{caps.platform}</dd>
                  <dt className={muted}>Android Version</dt>
                  <dd className="font-mono">{caps.androidVersion} (SDK {caps.sdkInt ?? "-"})</dd>
                  <dt className={muted}>App Version</dt>
                  <dd className="font-mono">{caps.appVersion}</dd>
                  <dt className={muted}>Private Storage</dt>
                  <dd className="font-mono">{caps.localStorageAvailable ? "Ready" : "Unavailable"}</dd>
                  <dt className={muted}>Local AI Engine</dt>
                  <dd className="font-mono">{caps.nativeEngineAvailable ? "Ready" : "Not installed"}</dd>
                </dl>
              ) : (
                <p className={`text-xs ${muted}`}>Querying native Kotlin bridge…</p>
              )}
            </section>
          </div>
        )}
      </main>

      {previewFile && (
        <div
          role="dialog"
          aria-modal="true"
          aria-label={`Preview ${previewFile.displayName}`}
          className="fixed inset-0 z-50 flex flex-col bg-black/90 p-4 safe-area-top safe-area-bottom"
        >
          <div className="flex items-center justify-between border-b border-white/10 pb-3">
            <div className="min-w-0">
              <h2 className="truncate text-sm font-semibold text-white">{previewFile.displayName}</h2>
              <p className="text-[11px] text-zinc-400">
                {formatBytes(previewFile.sizeBytes)} · {previewFile.mimeType}
                {previewFile.width && previewFile.height ? ` · ${previewFile.width}×${previewFile.height}` : ""}
              </p>
            </div>
            <button
              type="button"
              onClick={() => {
                setPreviewFile(null);
                setPreviewPayload(null);
              }}
              aria-label="Close preview"
              className="grid size-10 place-items-center rounded-lg border border-white/15 text-white"
            >
              <X className="size-4" />
            </button>
          </div>
          <div className="mt-3 flex-1 overflow-y-auto">
            {previewLoading && (
              <div className="flex items-center gap-2 text-xs text-zinc-400">
                <Loader2 className="size-4 animate-spin" />
                Loading secure preview…
              </div>
            )}
            {!previewLoading && previewPayload?.kind === "image" && (
              <img src={previewPayload.dataUrl} alt={previewFile.displayName} className="mx-auto max-h-full rounded-lg object-contain" />
            )}
            {!previewLoading && previewPayload?.kind === "text" && (
              <pre className="whitespace-pre-wrap break-words rounded-xl border border-white/10 bg-white/[0.04] p-3 font-mono text-xs text-zinc-200">
                {previewPayload.text}
                {previewPayload.truncated ? "\n\n… (preview truncated)" : ""}
              </pre>
            )}
            {!previewLoading && previewPayload?.kind === "unavailable" && (
              <div className="rounded-xl border border-amber-400/25 bg-amber-400/10 p-4 text-xs text-amber-200">
                {previewPayload.message}
              </div>
            )}
          </div>
        </div>
      )}

      <nav
        aria-label="Mobile navigation"
        className={`fixed bottom-0 inset-x-0 z-30 border-t safe-area-bottom ${
          darkMode ? "border-white/10 bg-[#090B0A]/95" : "border-zinc-200 bg-white/95"
        } backdrop-blur-lg`}
      >
        <div className="grid grid-cols-5">
          {TABS.map((item) => {
            const Icon = item.icon;
            const active = tab === item.id;
            return (
              <button
                key={item.id}
                type="button"
                onClick={() => setTab(item.id)}
                className={`flex min-h-[56px] flex-col items-center justify-center gap-1 text-[11px] font-medium ${
                  active ? "text-emerald-400" : muted
                }`}
              >
                <Icon className="size-4" />
                <span>{item.label}</span>
              </button>
            );
          })}
        </div>
      </nav>
    </div>
  );
}

import { useCallback, useEffect, useMemo, useRef, useState } from "react";
import { Navigation, PageTransition, pages, type Page } from "./Workspace.tsx";
import { Overview, Count, type Activity, type Entry } from "./Overview.tsx";
import { Library, useBrowse, useSaved } from "./Library.tsx";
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

type MobileTab = Page;
type MobileSource = "phone" | "laptop" | "all";
type MobileMode = "exact" | "keyword" | "semantic" | "hybrid" | "visual";
type LibraryFilter = "all" | "pdf" | "docx" | "text" | "image" | "other";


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


export function MobileShell() {
  const [darkMode, setDarkMode] = useState(() => {
    try {
      return window.localStorage.getItem("lifelens-theme") === "dark";
    } catch {
      return false;
    }
  });
  const [tab,setTab]=useState<MobileTab>("dashboard");
  const browse=useBrowse();
  const bookmarks=useSaved();
  const [photoLimit,showPhotos]=useState(36);
  const [session,record]=useState<Activity[]>([]);
  const log=useCallback((page:Page,title:string,info:string,failed=false)=>{
    const time=Date.now();
    record(old=>[{time,page,title,info,failed},...old].slice(0,60));
  },[]);
  function go(next:Page){
    if(next!==tab){
      browse.reset();
      if(next==="collections")browse.setGroup("Saved for later");
      setTab(next);
    }
  }
  const [source, setSource] = useState<MobileSource>("phone");
  const [mode, setMode] = useState<MobileMode>("hybrid");
  const [query, setQuery] = useState("");
  const [caps, setCaps] = useState<NativePlatformCapabilities | null>(null);
  const [sources, setSources] = useState<NativeSourceRecord[]>([]);
  const [files, setFiles] = useState<NativeFileRecord[]>([]);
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
  const requestId=useRef(0);
  const previewId=useRef(0);
  const [similar,setSimilar]=useState(false);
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

  const loadId=useRef(0);
  const loadAllSourcesAndFiles = useCallback(async () => {
    const version=++loadId.current;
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
      if(version!==loadId.current)return;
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
        let offset=0;
        while(version===loadId.current){
          const res=await LifeLensNative.listSourceFiles({sourceId:src.sourceId,offset,limit:200});
          allFiles.push(...res.files);
          offset+=res.files.length;
          if(!res.files.length || offset>=res.total)break;
        }
      }
      if(version===loadId.current)setFiles(allFiles);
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

    let scanFrame=0;
    const updates:Record<string,number>={};
    const handlesPromise = Promise.all([
      LifeLensNative.addListener("scanProgress", (ev) => {
        const sid = String(ev.sourceId ?? "");
        const count = Number(ev.scannedCount ?? 0);
        if(!sid||updates[sid]===count)return;
        updates[sid]=count;
        if(!scanFrame)scanFrame=requestAnimationFrame(()=>{
          scanFrame=0;
          if(active)setScanProgress({...updates});
        });
      }),
      LifeLensNative.addListener("scanCompleted", () => {
        cancelAnimationFrame(scanFrame);
        scanFrame=0;
        for(const key of Object.keys(updates)) delete updates[key];
        setScanProgress({});
        log("indexing","Scan finished","Phone library");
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
      cancelAnimationFrame(scanFrame);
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
      } else if (tab !== "dashboard") {
        setTab("dashboard");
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
  const photoFiles = useMemo(
    () => files.filter((f) => f.sourceCategory === "photo_selection" || f.sourceCategory === "photo_library" || f.mimeType.startsWith("image/")),
    [files],
  );

  // Bound bridge work to a page of visible photos and batch rendered updates.
  const thumbCache=useRef(thumbnails);
  thumbCache.current=thumbnails;
  useEffect(()=>{
    if(!["photos","dashboard","library","collections"].includes(tab))return;
    let cancelled=false;
    const missing=photoFiles.slice(0,tab==="photos"?photoLimit:40)
      .filter(p=>!thumbCache.current[p.fileId]&&p.accessStatus==="accessible");
    void (async()=>{
      for(let i=0;i<missing.length&&!cancelled;i+=4){
        const batch:Record<string,string>={};
        for(const item of missing.slice(i,i+4)){
          if(cancelled)return;
          const res=await LifeLensNative.getThumbnail({fileId:item.fileId}).catch(()=>null);
          if(res?.kind==="image")batch[item.fileId]=res.dataUrl;
        }
        if(!cancelled)setThumbnails(old=>({...old,...batch}));
      }
    })();
    return ()=>{cancelled=true};
  },[tab,photoFiles,photoLimit]);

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

  // Keep all three scopes on the same native result contract.
  const needsModel=source==="phone" && (
    (mode==="visual"&&!visualModelStatus?.installed) ||
    (mode==="semantic"&&!modelStatus?.installed) ||
    (mode==="hybrid"&&!modelStatus?.installed&&!visualModelStatus?.installed));
  const runQuery=useCallback(async (id:number,offset=0)=>{
    if(id!==requestId.current)return;
    setSearchLoading(true);
    try {
      const req={query:query.trim(),scope:source,mode,threshold:searchThreshold,limit:24,offset,
        sort:searchSort,offlineOnly,includeCachedOnLaptopOffline:true,
        fileTypes:searchFilter==="all"?[]:[searchFilter]};
      const res=await (source==="phone"?LifeLensNative.searchPhone(req):LifeLensNative.searchAllFiles(req));
      if(id!==requestId.current||res.cancelled||res.stale)return;
      setFederatedResults(old=>offset?[...old,...res.results]:res.results);
      setSearchTotal(res.total);
      setPartialFailure(res.partialFailure);
      setProviderStatuses(res.providerStatuses);
      setSearchNotice(res.notice??null);
      if(!offset)log("search","Search complete",res.total+" results");
    } catch(err){
      if(id===requestId.current)setErrorMsg(err instanceof Error?err.message:"Search failed.");
    } finally {
      if(id===requestId.current)setSearchLoading(false);
    }
  },[query,source,mode,searchThreshold,searchSort,offlineOnly,searchFilter,log]);
  useEffect(()=>{
    if(similar)return;
    const id=++requestId.current;
    setFederatedResults([]);
    setSearchTotal(0);setSearchNotice(null);setPartialFailure(false);setSearchLoading(false);
    if(needsModel||!query.trim())return;
    setSearchLoading(true);
    const timer=window.setTimeout(()=>void runQuery(id),220);
    return ()=>{window.clearTimeout(timer);if(requestId.current===id)requestId.current++};
  },[runQuery,similar,needsModel,query]);
  const handleLoadMoreSearch=()=>runQuery(requestId.current,federatedResults.length);
  const cancelSearch=()=>{
    requestId.current++;
    setSearchLoading(false);
    setSearchNotice("Search cancelled.");
    void LifeLensNative.cancelFederatedSearch().catch(()=>undefined);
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
        const version=++previewId.current;
        setPreviewFile(pseudoFile);
        setPreviewPayload(null);
        setPreviewLoading(true);
        try {
          const payload = await LifeLensNative.getOfflinePreview({ cacheId: cacheRecord.cacheId });
          if(version===previewId.current)setPreviewPayload(payload);
        } catch (err) {
          if(version!==previewId.current)return;
          setPreviewPayload({ kind: "unavailable", code: "ERROR", message: err instanceof Error ? err.message : "Offline preview failed." });
        } finally {
          if(version===previewId.current)setPreviewLoading(false);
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
      const summary=await LifeLensNative.syncSelectedFiles();
      log("settings","Offline sync finished",summary.updated+" updated · "+summary.failed+" failed",summary.failed>0);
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
    const id=++requestId.current;
    setErrorMsg(null); setSearchNotice(null); setSimilar(true);
    setSource("phone"); setMode("visual"); setTab("search"); setQuery("");
    setFederatedResults([]);setSearchTotal(0);setPartialFailure(false);setSearchLoading(true);
    try {
      const res=await LifeLensNative.searchSimilarImages({fileId,threshold:0.65,limit:30});
      if(id!==requestId.current || res.cancelled)return;
      setFederatedResults(res.results.map((f:LocalSearchResultItem,i)=>({
        compositeId:f.fileId,opaqueFileId:f.fileId,sourceDeviceId:f.sourceId,
        sourceDeviceName:"Phone",providerIdentity:"phone_local",fileName:f.displayName,
        fileSize:f.sizeBytes,modifiedAt:f.modifiedAt,fileType:f.fileType,searchMode:f.searchMode,
        snippet:f.snippet,matchedKeywords:f.matchedKeywords,filenameMatch:f.filenameMatch,
        contentMatch:f.contentMatch,phraseMatch:f.phraseMatch,occurrenceCount:f.occurrenceCount,
        matchSources:["visual"],matchSummary:"Visual similarity",previewAvailable:f.previewAvailable,
        downloadAvailable:false,connectionAvailable:true,offlineCacheStatus:"on_phone",
        rawProviderScore:f.score,visualSimilarity:f.visualSimilarity,fusedScore:f.score,
        providerRank:i+1,duplicateCopies:[]
      })));
      setSearchTotal(res.results.length); setSearchNotice(res.notice??null);
      log("search","Similar images",res.results.length+" matches");
    }catch(err){
      if(id===requestId.current)setErrorMsg(err instanceof Error?err.message:"Similar image search failed.");
    }finally{if(id===requestId.current)setSearchLoading(false)}
  };

  const handleOpenPreview = async (file: NativeFileRecord, sourceDevice: "android" | "laptop" = "android") => {
    const version=++previewId.current;
    setPreviewFile(file);
    setPreviewPayload(null);
    setPreviewLoading(true);
    try {
      const payload =
        sourceDevice === "laptop"
          ? await LifeLensNative.getRemotePreview({ laptopId: file.sourceId, fileId: file.fileId })
          : await LifeLensNative.getPreview({ fileId: file.fileId });
      if(version===previewId.current)setPreviewPayload(payload);
    } catch (err) {
      if(version!==previewId.current)return;
      setPreviewPayload({
        kind: "unavailable",
        code: "ERROR",
        message: err instanceof Error ? err.message : "Preview failed.",
      });
    } finally {
      if(version===previewId.current)setPreviewLoading(false);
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

  async function install(visual:boolean) {
    const name=visual?"Visual model":"Text model";
    try{
      const result=await (visual?LifeLensNative.importVisualModel():LifeLensNative.importModel());
      if(result.cancelled)return;
      if(result.installed)log("models",name+" installed",result.status||"On this phone");
      else if(result.error)throw Error(result.error);
      await loadAllSourcesAndFiles();
    }catch(err){
      const reason=err instanceof Error?err.message:"Could not import model";
      setErrorMsg(reason);
      log("models",name+" import failed",reason,true);
    }
  }
  async function runOcr(){
    try{
      await LifeLensNative.startOcrIndexing({scriptHint:ocrScriptHint});
      log("indexing","OCR requested","Phone library");
      await loadAllSourcesAndFiles();
    }catch(err){
      const reason=err instanceof Error?err.message:"Could not start OCR";
      setErrorMsg(reason);
      log("indexing","OCR request failed",reason,true);
    }
  }
  const card = "native-card";
  const muted = "muted";
  const entries=useMemo<Entry[]>(()=>files.map(file=>({
    id:file.fileId,name:file.displayName,type:file.mimeType.startsWith("image/")?"image":file.extension,
    image:thumbnails[file.fileId],modified:file.modifiedAt,
    source:sources.find(s=>s.sourceId===file.sourceId)?.displayName||"Phone",
    open:()=>void handleOpenPreview(file),ocr:file.extractionStatus?.toLowerCase().includes("ocr")
  })),[files,sources,thumbnails]);
  const groups=useMemo(()=>sources.map(src=>({title:src.displayName,
    ids:new Set(files.filter(f=>f.sourceId===src.sourceId).map(f=>f.fileId))})),[sources,files]);
  const events:Activity[]=[
    ...pairedLaptops.flatMap(l=>l.lastConnectedAt?[{time:l.lastConnectedAt,title:"Last laptop connection",info:l.displayName,page:"devices" as const}]:[]),
    ...session,...indexingErrors.map(e=>({time:e.createdAt,title:e.errorCode,info:e.message,failed:true,page:"indexing" as const})),
    ...sources.flatMap(s=>s.lastSuccessfulScanAt?[{time:s.lastSuccessfulScanAt,title:"Last successful scan",info:s.displayName,page:"indexing" as const}]:[])
  ].sort((a,b)=>b.time-a.time);
  const percent=(n?:number,total?:number)=>n!==undefined&&total?Math.min(100,Math.round(n*100/total)):null;
  const model=(installed?:boolean)=>installed===undefined?"Unknown":installed?"Ready":"Missing";
  return (
    <div className={"life native"+(darkMode?" theme-dark":"")}>
      <div className="workspace">
      <Navigation page={tab} go={go}/>
      <PageTransition page={tab}>
      <main className="screen space-y-4">
        {tab!=="dashboard"&&tab!=="collections"&&tab!=="library"&&<div className="between">
          <h1 className="page-title">{pages[tab][0]}</h1>
          <button className="circle" aria-label="Toggle theme" onClick={()=>setDarkMode(prev=>!prev)}>{darkMode?<Sun/>:<Moon/>}</button>
        </div>}
        {tab==="dashboard"&&<Overview files={entries} events={events} go={go} online={!!caps?.localStorageAvailable}
          openType={i=>{go(i===4?"photos":"library");browse.reset(i)}} libraryReady={!!libraryStats} phone
          total={libraryStats?.totalIndexedMetadata??null} pending={libraryStats?.pendingFiles??null}
          status={Object.keys(scanProgress).length?"Scanning files":caps?.localStorageAvailable?"Local storage ready":"Checking storage"}
          models={[model(modelStatus?.installed),model(visualModelStatus?.installed),model(ocrModels.length?ocrModels.some(m=>m.installed):undefined)]}
          coverage={[percent(searchStats?.indexedDocuments,searchStats?.totalFiles),percent(visualStats?.indexedImages,visualStats?.totalImages),percent(extractionStats?.ocrIndexedImages,visualStats?.totalImages)]}/>}
        {(tab==="collections"||tab==="library")&&<Library files={entries} mode={tab} bookmarks={bookmarks} state={browse} groups={groups}
          similar={visualModelStatus?.installed?item=>void handleFindSimilarImages(item.id):undefined}/>}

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
                  onChange={e=>{setSimilar(false);setQuery(e.target.value)}}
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
                    onClick={()=>{setSimilar(false);setSource(item.id)}}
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
                const supported = source!=="phone" ||
                  item.id === "exact" ||
                  item.id === "keyword" ||
                  (item.id === "semantic" && aiReady) ||
                  (item.id === "visual" && visualReady) ||
                  (item.id === "hybrid" && (aiReady || visualReady));
                return (
                  <button
                    key={item.id}
                    type="button"
                    onClick={()=>{setSimilar(false);setMode(item.id)}}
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
            {similar?<button className="secondary-button" onClick={()=>setSimilar(false)}>Clear similar images</button>:<>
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
              {(["all","pdf","docx","text","image","other"] as const).map((f) => (
                <button
                  key={f}
                  type="button"
                  onClick={()=>setSearchFilter(f)}
                  className={`min-h-[34px] shrink-0 rounded-full border px-3 text-xs capitalize ${
                    searchFilter === f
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
            </>}
            {needsModel ? (
              <section className={`rounded-xl border p-4 text-xs ${card} ${muted}`}>
                Install a compatible model in AI Models to use {mode} search on your phone.
              </section>
            ) : !query.trim() && !similar ? (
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
                  onClick={cancelSearch}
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
                    <Count value={searchTotal}/> {source === "all" ? "unified" : source} {mode} result{searchTotal === 1 ? "" : "s"}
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
                {federatedResults.map((item,i) => {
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
                      style={{animationDelay:Math.min(i,7)*.045+"s"}}
                      className="native-result w-full rounded-xl border p-3 text-left space-y-2"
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
                    onClick={()=>void runOcr()}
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
            {selectedPhotos.size>0&&<div className="row">
              <button className="secondary-button" onClick={()=>{bookmarks.saveAll(selectedPhotos);setSelectedPhotos(new Set())}}>Save selection</button>
              {selectedPhotos.size===1&&visualModelStatus?.installed&&<button className="pill" onClick={()=>void handleFindSimilarImages([...selectedPhotos][0])}>Find similar</button>}
            </div>}
            {photoFiles.length === 0 ? (
              <section className={`rounded-xl border p-4 text-xs ${card} ${muted}`}>
                No photos authorized yet. Use "Select Photos" (Android Photo Picker) or "Connect Library".
              </section>
            ) : (
              <div className="grid grid-cols-3 gap-2">
                {photoFiles.slice(0,photoLimit).map((photo) => {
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
                        className={`photo-select absolute right-1.5 top-1.5 grid size-6 place-items-center rounded-full border text-[10px] font-bold ${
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
            {photoFiles.length>photoLimit&&<button className="secondary-button" onClick={()=>showPhotos(n=>n+36)}>Show more photos</button>}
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

        {tab === "indexing" && (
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
          </div>
        )}
        {tab==="models"&&(
          <div className="space-y-4">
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
                      onClick={()=>void install(false)}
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
                      onClick={()=>void install(true)}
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
                  onClick={()=>void runOcr()}
                  className="rounded-lg border border-white/15 px-3 py-1.5 text-xs font-medium"
                >
                  Run Full OCR
                </button>
              </div>
            </section>
          </div>
        )}
        {tab==="settings"&&(
          <div className="space-y-4">
            <div className="row"><button className="pill" onClick={()=>go("models")}>AI Models</button><button className="pill" onClick={()=>go("indexing")}>Indexing</button></div>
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
      </PageTransition>
      </div>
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

    </div>
  );
}

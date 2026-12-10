import { useCallback, useEffect, useMemo, useRef, useState } from "react";
import { ArrowUpRight, Check, Clock, File, FileImage, FileText, FolderOpen, Grid2X2, Layers3, List, Loader2, Moon, Plus, Search, Settings, ShieldCheck, Sparkles, Sun, Trash2, UploadCloud, X } from "lucide-react";
import { PreviewPanel } from "../components/PreviewPanel.tsx";
import { DesktopMobileAccessCard } from "../components/DesktopMobileAccessCard.tsx";
import { useDialogFocus } from "../hooks/useDialogFocus.ts";
import { useBackendStatus } from "../hooks/useBackendStatus.ts";
import { useSearch } from "../hooks/useSearch.ts";
import { MAX_QUERY_LENGTH, getBackendCapabilities, getClusters, getPreviewUrl, indexPath, listFiles, removeFileFromIndex, searchVisualImage, searchVisualText, uploadFile, type BackendCapabilities, type FileCluster, type IndexedFile, type SearchMode, type SearchResult } from "../services/api.ts";
import "./dashboard.css";

type Category = "all" | "document" | "image" | "other";
type SortOrder = "default" | "name" | "reverse-name";
const names = new Intl.Collator(undefined, { numeric: true, sensitivity: "base" });
const categories: { id: Category; label: string; icon: typeof FileText; color: string }[] = [
  { id: "all", label: "All files", icon: FolderOpen, color: "purple" },
  { id: "document", label: "Documents", icon: FileText, color: "orange" },
  { id: "image", label: "Images", icon: FileImage, color: "blue" },
  { id: "other", label: "Other files", icon: File, color: "green" },
];

function categoryOf(type: string): Category {
  if (type === "image") return "image";
  if (["text", "pdf", "docx", "document"].includes(type)) return "document";
  return "other";
}

function asResult(file: IndexedFile): SearchResult {
  const extension = file.file_name.split(".").pop()?.toLowerCase();
  const type = file.file_type === "image" ? "image" : extension === "pdf" || extension === "docx" ? extension : file.file_type;
  return { id: file.path, fileName: file.file_name, fileType: type, filePath: file.path, previewUrl: type === "image" ? getPreviewUrl(file.path) : null, score: null, snippet: "", metadata: file.metadata, matchExplanation: { matchedKeywords: [], filenameMatch: false, contentMatch: false, keywordScore: null, semanticSimilarity: null, finalScore: null, occurrenceCount: 0, searchMode: "", summary: "Indexed local file" } };
}

export function Home() {
  const [darkMode, setDarkMode] = useState(() => {
    try { return window.localStorage.getItem("lifelens-theme") === "dark"; }
    catch { return false; }
  });
  useEffect(() => {
    try { window.localStorage.setItem("lifelens-theme", darkMode ? "dark" : "light"); }
    catch { /* The toggle still works for this session when storage is unavailable. */ }
  }, [darkMode]);
  const [section, setSection] = useState<"search" | "collections" | "recent" | "settings">("search");
  const [clusters, setClusters] = useState<FileCluster[]>([]);
  const [clusterLoading, setClusterLoading] = useState(false);
  const [clusterError, setClusterError] = useState("");
  const [selectedCluster, setSelectedCluster] = useState<FileCluster | null>(null);
  const [category, setCategory] = useState<Category>("all");
  const [visualResults, setVisualResults] = useState<SearchResult[] | null>(null);
  const [visualLoading, setVisualLoading] = useState(false);
  const visualActive = visualLoading || visualResults !== null;
  const search = useSearch(400, category === "all" ? [] : [category], section === "search" && !visualActive);
  const backend = useBackendStatus();
  const [capabilities, setCapabilities] = useState<BackendCapabilities | null>(null);
  const libraryEnabled = capabilities?.library === true;
  const uploadEnabled = capabilities?.upload === true;
  const removalEnabled = capabilities?.remove === true;
  const visualTextEnabled = capabilities?.visualText === true;
  const visualImageEnabled = capabilities?.visualImage === true;

  useEffect(() => {
    if (!backend.online) return;
    const controller = new AbortController();
    let retry: number | undefined;
    async function loadCapabilities() {
      try {
        const available = await getBackendCapabilities(controller.signal);
        if (!controller.signal.aborted) setCapabilities(available);
      } catch {
        if (!controller.signal.aborted) retry = window.setTimeout(loadCapabilities, 6000);
      }
    }
    void loadCapabilities();
    return () => {
      controller.abort();
      window.clearTimeout(retry);
      setCapabilities(null);
    };
  }, [backend.online]);
  const [files, setFiles] = useState<IndexedFile[]>([]);
  const [libraryLoading, setLibraryLoading] = useState(false);
  const [view, setView] = useState<"grid" | "list">("list");
  const [sort, setSort] = useState<SortOrder>("default");
  const [selected, setSelected] = useState<SearchResult | null>(null);
  const [manage, setManage] = useState(false);
  const closeManage = useCallback(() => setManage(false), []);
  const closePreview = useCallback(() => setSelected(null), []);
  const manageDialog = useDialogFocus<HTMLElement>(manage, closeManage);
  const [path, setPath] = useState("");
  const [busy, setBusy] = useState(false);
  const [notice, setNotice] = useState("");
  const [fileError, setFileError] = useState("");
  const [libraryError, setLibraryError] = useState("");
  const [visualLabel, setVisualLabel] = useState("");
  const searchInputRef = useRef<HTMLInputElement>(null);
  const visualRequest = useRef<AbortController | null>(null);
  const fileRefresh = useRef<AbortController | null>(null);

  const refresh = useCallback(async () => {
    fileRefresh.current?.abort();
    if (!backend.online || !libraryEnabled) {
      setLibraryLoading(false);
      setFiles([]);
      return;
    }
    const controller = new AbortController();
    fileRefresh.current = controller;
    setLibraryError("");
    setLibraryLoading(true);
    try {
      const first = await listFiles(500, 0, controller.signal);
      const all = [...first.files];
      while (all.length < first.count) {
        const next = await listFiles(500, all.length, controller.signal);
        if (!next.files.length) break;
        all.push(...next.files);
      }
      if (!controller.signal.aborted) setFiles(all);
    } catch (error) {
      if (!controller.signal.aborted) {
        setLibraryError(error instanceof Error ? error.message : "Could not load files.");
      }
    } finally {
      if (!controller.signal.aborted) setLibraryLoading(false);
    }
  }, [backend.online, libraryEnabled]);
  useEffect(() => { void refresh(); }, [refresh, backend.indexedFiles]);
  useEffect(() => () => {
    fileRefresh.current?.abort();
    visualRequest.current?.abort();
  }, []);
  useEffect(() => {
    if (section !== "collections" || !backend.online) return;
    let active = true;
    setClusterLoading(true); setClusterError("");
    getClusters().then(response => { if (active) setClusters(response.clusters); }).catch(error => { if (active) setClusterError(error instanceof Error ? error.message : "Unable to load collections."); }).finally(() => { if (active) setClusterLoading(false); });
    return () => { active = false; };
  }, [section, backend.online, backend.indexedFiles]);
  const sortedFiles = useMemo(() => [...files].sort((a, b) => (b.modified_at || "").localeCompare(a.modified_at || "")), [files]);
  const searching = Boolean(search.currentQuery.trim());
  const shown = useMemo(() => {
    const source = visualResults ?? (searching ? search.results : sortedFiles.map(asResult));
    const matches = source.filter(item => category === "all" || categoryOf(item.fileType) === category);
    if (sort === "default") return matches;
    const direction = sort === "name" ? 1 : -1;
    return matches.sort((a, b) => direction * names.compare(a.fileName, b.fileName));
  }, [category, search.results, searching, sort, sortedFiles, visualResults]);
  const showingSearch = searching || visualActive;
  const resultsLoading = visualLoading || (visualResults === null && (search.loading || search.isTyping));
  const statusText = backend.checking ? "Connecting" : !backend.online ? "Offline" :
    backend.indexingState === "running" || backend.indexingState === "paused" || !backend.indexAvailable ? backend.message : "Connected";
  const displayError = fileError || (!showingSearch && libraryError) || (!visualActive && search.error);
  const emptyTitle = !backend.online ? "Connect your local backend" :
    showingSearch ? "No matching files found" :
    capabilities && !libraryEnabled ? "File browsing is unavailable" :
    backend.indexedFiles ? "No files in this category" : "Your library is ready";
  const emptyMessage = !backend.online ? "Start the backend to see and search your files." :
    showingSearch ? "Try a different query." :
    capabilities && !libraryEnabled ? "You can still search indexed files and open Collections." :
    backend.indexedFiles ? "Choose another file type or add files." : "Add files or index a folder to start searching.";
  function count(id: Category): number | null {
    if (!backend.online) return null;
    if (id === "all") return backend.indexedFiles;
    return libraryEnabled ? files.filter(file => categoryOf(file.file_type) === id).length : null;
  }

  async function perform(action: () => Promise<void>) {
    setBusy(true); setNotice(""); setFileError("");
    try { await action(); }
    catch (error) { setFileError(error instanceof Error ? error.message : "Something went wrong."); }
    finally {
      setBusy(false);
      clearVisual();
      await Promise.all([refresh(), search.refreshSearch()]);
    }
  }
  async function handleUpload(event: React.ChangeEvent<HTMLInputElement>) {
    const selectedFiles = Array.from(event.target.files || []); event.target.value = "";
    if (!selectedFiles.length) return;
    await perform(async () => {
      let indexed = 0;
      const failures = [];
      for (const file of selectedFiles) {
        try { await uploadFile(file); indexed += 1; }
        catch (error) {
          failures.push(`${file.name}: ${error instanceof Error ? error.message : "Upload failed."}`);
        }
      }
      if (failures.length) {
        throw new Error(`${indexed} of ${selectedFiles.length} files indexed. ${failures.join(" ")}`);
      }
      setNotice(`${indexed} file${indexed === 1 ? "" : "s"} indexed.`);
    });
  }
  function clearVisual() {
    visualRequest.current?.abort();
    setVisualResults(null);
    setVisualLoading(false);
  }

  async function runVisual(action: (signal: AbortSignal) => Promise<SearchResult[]>, label: string) {
    visualRequest.current?.abort();
    const controller = new AbortController();
    visualRequest.current = controller;
    setVisualLoading(true);
    setVisualResults(null);
    setFileError("");
    setCategory("image");
    setView("grid");
    setSort("default");
    setVisualLabel(label);
    try {
      const results = await action(controller.signal);
      if (!controller.signal.aborted) setVisualResults(results);
    } catch (error) {
      if (!controller.signal.aborted) {
        setVisualResults([]);
        setFileError(error instanceof Error ? error.message : "Visual search failed.");
      }
    } finally {
      if (!controller.signal.aborted) setVisualLoading(false);
    }
  }

  return <main className={`dashboard${darkMode ? " theme-dark" : ""}`}>
    <aside className="dash-sidebar">
      <a className="dash-brand" href="#home"><span className="brand-mark"><Sparkles size={21}/></span><span>LifeLens <small>AI</small></span></a>
      <p className="sidebar-label">WORKSPACE</p>
      <nav className="dash-nav section-nav" aria-label="Main navigation">
        {([{ id: "search", label: "Search", icon: Search }, { id: "collections", label: "Collections", icon: Layers3 }, { id: "recent", label: "Recent", icon: Clock }, { id: "settings", label: "Settings", icon: Settings }] as const).map(({ id, label, icon: Icon }) => <button key={id} className={section === id ? "active" : ""} aria-current={section === id ? "page" : undefined} onClick={() => { setSection(id); setSelectedCluster(null); }}><Icon size={19}/><span>{label}</span></button>)}
      </nav>
      <p className="sidebar-label category-label">FILE TYPES</p>
      <nav className="dash-nav" aria-label="File categories">
        {categories.map(({ id, label, icon: Icon }) => <button key={id} className={section === "search" && category === id ? "active" : ""} aria-pressed={section === "search" && category === id} onClick={() => { setCategory(id); if (id !== "image") clearVisual(); setSection("search"); }}><Icon size={19}/><span>{label}</span><span className="nav-count">{count(id)}</span></button>)}
      </nav>
      <div className="sidebar-bottom"><div className="privacy-icon"><ShieldCheck size={20}/></div><strong>Your space, your files</strong><p>Search your personal library, right from your computer.</p><span><span className={backend.online ? "status-dot online" : "status-dot"}/>{backend.checking ? "Connecting" : backend.online ? "Local backend connected" : "Backend offline"}</span></div>
    </aside>
    <div className="dash-main" id="home">
      <header className="dash-header"><div className="mobile-brand"><span className="brand-mark"><Sparkles size={18}/></span> LifeLens AI</div><div className="breadcrumb">Workspace <span>/</span> <strong>My files</strong></div><div className="header-right"><span className="header-status" role="status"><span className={backend.indexAvailable ? "status-dot online" : "status-dot"}/>{statusText}</span><button className="theme-toggle" type="button" aria-label={darkMode ? "Switch to light mode" : "Switch to dark mode"} title={darkMode ? "Switch to light mode" : "Switch to dark mode"} onClick={() => setDarkMode(value => !value)}>{darkMode ? <Sun size={19}/> : <Moon size={19}/>}</button><button className="primary-button" onClick={() => setManage(true)}><Plus size={18}/> Add files</button></div></header>
      <nav className="mobile-sections" aria-label="Main navigation">{(["search", "collections", "recent", "settings"] as const).map(item => <button key={item} className={section === item ? "active" : ""} aria-current={section === item ? "page" : undefined} onClick={() => { setSection(item); setSelectedCluster(null); }}>{item}</button>)}</nav>
      <div className="dash-content">
        {section === "search" ? <>
        <div className="welcome-row"><div><p className="eyebrow">YOUR PERSONAL LIBRARY</p><h1>Everything, in its place<span>.</span></h1><p>Find the files you need, whenever you need them.</p></div><div className="welcome-art" aria-hidden="true"><div className="art-back"/><div className="art-file"><FileText size={34}/><i/><i/><i/></div><div className="art-folder"><FolderOpen size={33}/></div><span className="art-sparkle">✳</span></div></div>
        <form className="dash-search" onSubmit={event => { event.preventDefault(); clearVisual(); void search.submitSearch(); }}><Search size={21}/><input ref={searchInputRef} aria-label="Search your files" maxLength={MAX_QUERY_LENGTH} placeholder="Search your files, notes, images..." value={search.currentQuery} onChange={event => { clearVisual(); setFileError(""); search.setCurrentQuery(event.target.value); }}/>{search.currentQuery && <button type="button" className="clear-search" aria-label="Clear search" onClick={() => { clearVisual(); setFileError(""); search.resetSearch(); }}><X size={17}/></button>}<button className="search-submit" type="submit" disabled={!searching}>Search</button></form>
        <div className="visual-actions"><button className="secondary-button" disabled={!backend.online || !visualTextEnabled || visualLoading} title={capabilities && !visualTextEnabled ? "Image content search is unavailable on this backend." : undefined} onClick={() => { if (!search.currentQuery.trim()) { setFileError("Enter a description above to search image content."); searchInputRef.current?.focus(); return; } void runVisual(signal => searchVisualText(search.currentQuery.trim(), signal), `Visual results for “${search.currentQuery.trim()}”`); }}><FileImage size={16}/> Search image content</button><label className="secondary-button visual-upload" title={capabilities && !visualImageEnabled ? "Image matching is unavailable on this backend." : undefined}><UploadCloud size={16}/> Search by image<input aria-label="Search by image" type="file" accept="image/jpeg,image/png,image/webp,image/bmp,image/tiff,image/gif" disabled={!backend.online || !visualImageEnabled || visualLoading} onChange={event => { const file = event.target.files?.[0]; event.target.value = ""; if (file) void runVisual(signal => searchVisualImage(file, signal), "Similar images"); }}/></label>{visualResults !== null && <button className="clear-search" onClick={clearVisual}>Clear visual search</button>}</div>
        <div className="search-options"><span><Sparkles size={14}/> Search naturally, like “project notes”</span><div><label htmlFor="search-mode">Search mode</label><select id="search-mode" disabled={visualActive} value={search.mode} onChange={event => search.setMode(event.target.value as SearchMode)}><option value="hybrid">Hybrid</option><option value="exact">Exact</option><option value="keyword">Keyword</option><option value="semantic">Semantic</option></select>{search.mode !== "exact" && <label className="threshold" title="Minimum score for the selected text search mode. Higher values require a closer match.">Score threshold <input aria-label="Score threshold" type="range" disabled={visualActive} min="0" max="1" step="0.05" value={search.threshold} onChange={event => search.setThreshold(Number(event.target.value))}/>{search.threshold.toFixed(2)}</label>}</div></div>
        <div className="section-heading"><div><p className="eyebrow">EXPLORE YOUR LIBRARY</p><h2>Browse by type</h2></div><span>{backend.indexedFiles} indexed files</span></div>
        <div className="category-grid">{categories.map(({ id, label, icon: Icon, color }) => <button key={id} className={`category-card ${category === id ? "selected" : ""}`} aria-pressed={category === id} onClick={() => { setCategory(id); if (id !== "image") clearVisual(); }}><span className={`category-icon ${color}`}><Icon size={23}/></span><span><strong>{label}</strong><small>{count(id) !== null && <>{count(id)} {count(id) === 1 ? "file" : "files"}</>}</small></span><ArrowUpRight className="category-arrow" size={17}/></button>)}</div>
        <div className="section-heading files-heading"><div><p className="eyebrow">{searching || visualResults !== null ? "YOUR SEARCH" : "YOUR LIBRARY"}</p><h2>{visualResults !== null ? visualLabel : searching ? "Search results" : "Recent files"}</h2><p>{visualResults !== null ? "Ranked by visual similarity" : searching ? `Results for “${search.currentQuery}”` : libraryEnabled ? "Your indexed files, ready to find." : "Search the index or browse Collections."}</p></div><div className="file-controls">
          <select aria-label="Sort files" value={sort} onChange={event => setSort(event.target.value as SortOrder)}>
            <option value="default">{showingSearch || visualLoading ? "Relevance" : "Recently modified"}</option>
            <option value="name">Name A–Z</option>
            <option value="reverse-name">Name Z–A</option>
          </select>
          <div className="view-controls"><button aria-label="List view" aria-pressed={view === "list"} className={view === "list" ? "active" : ""} onClick={() => setView("list")}><List size={18}/></button><button aria-label="Grid view" aria-pressed={view === "grid"} className={view === "grid" ? "active" : ""} onClick={() => setView("grid")}><Grid2X2 size={18}/></button></div></div></div>
        {displayError && <div className="dash-alert" role="alert">{displayError}</div>}
        {notice && <div className="dash-notice" role="status"><Check size={16}/>{notice}</div>}
        <div className={`file-list ${view}`}>
          {view === "list" && shown.length > 0 && <div className="file-list-header"><span>NAME</span><span>TYPE</span><span>LOCATION</span><span/></div>}
          {resultsLoading || (!showingSearch && libraryLoading) ? <div className="empty-files" role="status"><Loader2 className="spin" size={24}/><strong>{resultsLoading ? "Searching your files" : "Loading your files"}</strong></div> : shown.length ? shown.map(item => { const Icon = categoryOf(item.fileType) === "image" ? FileImage : FileText; return <button key={item.id} className="file-row" onClick={() => setSelected(item)}>{view === "grid" && item.previewUrl && <img className="visual-thumbnail" src={item.previewUrl} alt="" loading="lazy"/>}<span className="file-name"><span className={`file-icon ${categoryOf(item.fileType) === "image" ? "blue" : "orange"}`}><Icon size={20}/></span><span><strong>{item.fileName}</strong><small>{visualResults !== null && item.score !== null ? `Visual similarity ${item.score.toFixed(2)}` : item.snippet || "Indexed local file"}</small></span></span><span className="file-type">{item.fileType.toUpperCase()}</span><span className="file-location">{item.filePath}</span><ArrowUpRight size={17} className="file-arrow"/></button>; }) : <div className="empty-files"><span className="empty-icon"><FolderOpen size={28}/></span><strong>{emptyTitle}</strong><p>{emptyMessage}</p>{backend.online && libraryEnabled && !searching && visualResults === null && <button className="secondary-button" onClick={() => setManage(true)}><Plus size={16}/>{backend.indexedFiles ? "Add files" : "Add your first files"}</button>}</div>}
        </div>
        </> : section === "collections" ? <section className="dashboard-page"><p className="eyebrow">YOUR LIBRARY</p><h1>Collections</h1><p>Related indexed files grouped by similarity.</p>{!backend.online ? <div className="section-empty">Start the backend to load your collections.</div> : clusterLoading ? <div className="section-empty"><Loader2 className="spin" size={20}/> Loading collections…</div> : clusterError ? <div className="dash-alert" role="alert">{clusterError}</div> : selectedCluster ? <><button className="secondary-button" onClick={() => setSelectedCluster(null)}>Back to collections</button><h2>{selectedCluster.title}</h2><div className="collection-files">{selectedCluster.files.map(file => <button key={file.path} onClick={() => setSelected(asResult({ ...file, indexed: true, size_bytes: null, modified_at: null }))}><FileText size={18}/><span>{file.file_name}</span><ArrowUpRight size={16}/></button>)}</div></> : clusters.length ? <div className="collection-grid">{clusters.map((cluster, index) => <button className="collection-card" key={`${cluster.title}-${index}`} onClick={() => setSelectedCluster(cluster)}><span className="category-icon purple"><Layers3 size={23}/></span><strong>{cluster.title}</strong><small>{cluster.size} related files</small><span>Open collection</span></button>)}</div> : <div className="section-empty">No collections yet. Index related files and they will appear here when similar groups are found.</div>}</section> : section === "recent" ? <section className="dashboard-page"><p className="eyebrow">YOUR LIBRARY</p><h1>Recent files</h1><p>Indexed files ordered by last modified date.</p>{!backend.online ? <div className="section-empty">Start the backend to see recent files.</div> : capabilities && !libraryEnabled ? <div className="section-empty">Recent files are unavailable on this backend. Use Search or Collections to find indexed files.</div> : libraryError ? <div className="dash-alert" role="alert">{libraryError}</div> : libraryLoading ? <div className="section-empty" role="status">Loading files…</div> : sortedFiles.length ? <div className="collection-files">{sortedFiles.map(file => <button key={file.path} onClick={() => setSelected(asResult(file))}><FileText size={18}/><span>{file.file_name}<small>{file.modified_at ? new Date(file.modified_at).toLocaleString() : "Date unavailable"}</small></span><ArrowUpRight size={16}/></button>)}</div> : <div className="section-empty">No indexed files yet. Add files to see them here.</div>}</section> : <section className="dashboard-page"><p className="eyebrow">PREFERENCES</p><h1>Settings</h1><p>Adjust how LifeLens searches your library in this session.</p><div className="settings-card"><label htmlFor="settings-mode"><strong>Search mode</strong><span>Choose how results are matched.</span></label><select id="settings-mode" value={search.mode} onChange={event => search.setMode(event.target.value as SearchMode)}><option value="hybrid">Hybrid</option><option value="exact">Exact</option><option value="keyword">Keyword</option><option value="semantic">Semantic</option></select></div><div className="settings-card"><label htmlFor="settings-threshold"><strong>Score threshold</strong><span>Higher values return stricter matches. Exact search ignores this setting.</span></label><div className="settings-range"><input id="settings-threshold" type="range" min="0" max="1" step="0.05" disabled={search.mode === "exact"} value={search.threshold} onChange={event => search.setThreshold(Number(event.target.value))}/><span>{search.threshold.toFixed(2)}</span></div></div><div className="settings-card"><div><strong>Backend connection</strong><span>{backend.message}</span></div><span className="header-status"><span className={backend.online ? "status-dot online" : "status-dot"}/>{backend.online ? "Connected" : "Offline"}</span></div></section>}
        {section === "settings" && <div className="settings-card theme-settings"><div><strong>Appearance</strong><span>Choose a comfortable theme for this device.</span></div><button type="button" className="appearance-switch" role="switch" aria-checked={darkMode} onClick={() => setDarkMode(value => !value)}><span>{darkMode ? "Dark mode" : "Light mode"}</span><span className="switch-track" aria-hidden="true"><span /></span></button></div>}
        {section === "settings" && <DesktopMobileAccessCard online={backend.online} />}
        <footer className="dash-footer"><span><ShieldCheck size={15}/> Your files stay on your device</span><span>LifeLens AI · Personal search</span></footer>
      </div>
    </div>
    {manage && <div className="manage-overlay" onMouseDown={event => { if (event.target === event.currentTarget) closeManage(); }}><section ref={manageDialog} tabIndex={-1} className="manage-dialog" role="dialog" aria-modal="true" aria-labelledby="manage-title"><div className="manage-heading"><div><p className="eyebrow">BUILD YOUR LIBRARY</p><h2 id="manage-title">Add files to LifeLens</h2></div><button className="icon-button" onClick={closeManage} data-dialog-initial-focus aria-label="Close"><X size={20}/></button></div><p>{uploadEnabled ? "Upload files or index an existing folder on this computer." : "Enter a local file or folder path to index it on this computer."}</p>{uploadEnabled && <><label className={`upload-area ${!backend.online || busy ? "disabled" : ""}`}><UploadCloud size={26}/><strong>Choose files to upload</strong><span>Documents, images, PDFs and notes</span><input type="file" multiple disabled={!backend.online || busy} onChange={handleUpload}/></label><div className="or-divider">OR INDEX A LOCAL PATH</div></>}<form className="path-form" onSubmit={event => { event.preventDefault(); if (!path.trim()) return; void perform(async () => { const response = await indexPath(path.trim()); setNotice(response.status === "completed" ? `Indexed ${response.summary.indexed_files} files and encountered ${response.summary.failed_files} failures.` : "Index request accepted."); setPath(""); }); }}><input value={path} onChange={event => setPath(event.target.value)} placeholder="C:\\path\\to\\folder" aria-label="Local file or folder path"/><button className="primary-button" disabled={!backend.online || busy || !path.trim()}>{busy ? <Loader2 className="spin" size={17}/> : <Plus size={17}/>} Index path</button></form>{backend.indexingState === "running" && <p className="dialog-notice" role="status">{backend.message}</p>}{fileError && <p className="dialog-error" role="alert">{fileError}</p>}{notice && <p className="dialog-notice" role="status">{notice}</p>}{libraryEnabled && <div className="manage-files"><div><strong>Indexed files</strong><span>{files.length} files</span></div><div className="manage-file-list">{sortedFiles.map(file => <div className="manage-file" key={file.path}><FileText size={17}/><span title={file.path}>{file.file_name}</span>{removalEnabled && <button disabled={busy} aria-label={`Remove ${file.file_name} from index`} onClick={() => void perform(async () => { await removeFileFromIndex(file.path); setNotice(`${file.file_name} removed from the index.`); })}><Trash2 size={16}/></button>}</div>)}</div></div>}{removalEnabled && <p className="manage-note">Removing a file from the index keeps the original on your device.</p>}</section></div>}
    <PreviewPanel result={selected} onClose={closePreview}/>
  </main>;
}

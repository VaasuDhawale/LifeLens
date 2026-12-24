import { useCallback, useEffect, useMemo, useRef, useState } from "react";
import {
  ArrowUpRight,
  Cpu,
  FileText,
  Grid2X2,
  Image,
  Laptop,
  List,
  Loader2,
  Moon,
  Plus,
  Search,
  Sun,
  Trash2,
  UploadCloud,
  X,
} from "lucide-react";
import { windowsApp, WindowsPanel, WindowsStatusBar } from "../components/WindowsPanel.tsx";
import { Navigation, PageTransition, pages, type Page } from "../components/Workspace.tsx";
import { Count, Overview, type Activity, type Entry } from "../components/Overview.tsx";
import { Cards, Library, useBrowse, useSaved } from "../components/Library.tsx";
import "./library.css";
import { PreviewPanel } from "../components/PreviewPanel.tsx";
import { DesktopMobileAccessCard } from "../components/DesktopMobileAccessCard.tsx";
import { useDialogFocus } from "../hooks/useDialogFocus.ts";
import { useBackendStatus } from "../hooks/useBackendStatus.ts";
import { useSearch } from "../hooks/useSearch.ts";
import {
  MAX_QUERY_LENGTH,
  getBackendCapabilities,
  getClusters,
  getPreviewUrl,
  indexPath,
  listFiles,
  removeFileFromIndex,
  searchVisualImage,
  searchVisualText,
  uploadFile,
  type BackendCapabilities,
  type FileCluster,
  type IndexedFile,
  type SearchMode,
  type SearchResult,
} from "../services/api.ts";
import "./dashboard.css";

type Category = "all" | "document" | "image" | "other";
type SortOrder = "default" | "name" | "reverse-name";
const names = new Intl.Collator(undefined, { numeric: true, sensitivity: "base" });

function asResult(file: IndexedFile): SearchResult {
  const extension = file.file_name.split(".").pop()?.toLowerCase();
  const type =
    file.file_type === "image"
      ? "image"
      : extension === "pdf" || extension === "docx"
        ? extension
        : file.file_type;
  return {
    id: file.path,
    fileName: file.file_name,
    fileType: type,
    filePath: file.path,
    previewUrl: type === "image" ? getPreviewUrl(file.path) : null,
    score: null,
    snippet: "",
    metadata: file.metadata,
    matchExplanation: {
      matchedKeywords: [],
      filenameMatch: false,
      contentMatch: false,
      keywordScore: null,
      semanticSimilarity: null,
      finalScore: null,
      occurrenceCount: 0,
      searchMode: "",
      summary: "Indexed local file",
    },
  };
}

export function Home() {
  const [darkMode, setDarkMode] = useState(() => {
    try {
      return window.localStorage.getItem("lifelens-theme") === "dark";
    } catch {
      return false;
    }
  });
  useEffect(() => {
    try {
      window.localStorage.setItem("lifelens-theme", darkMode ? "dark" : "light");
    } catch {
      /* The toggle still works for this session when storage is unavailable. */
    }
  }, [darkMode]);

  const [section, setSection] = useState<Page>("dashboard");
  const browse = useBrowse();
  const bookmarks = useSaved();
  const [events, setEvents] = useState<Activity[]>([]);
  const log = useCallback((page: Page, title: string, info: string, failed = false) => {
    const time = Date.now();
    setEvents((prior) => [{ page, title, info, time, failed }, ...prior].slice(0, 80));
  }, []);
  const [source, setSource] = useState("");
  const [visualError, setVisualError] = useState("");
  const [visualMode, setVisualMode] = useState<"visual" | "similar" | null>(null);
  function go(next: Page) {
    if (next !== section && ["library", "photos", "collections"].includes(next)) {
      browse.reset();
      if (next === "collections") browse.setGroup("Saved for later");
    }
    setSection(next);
  }
  const [clusters, setClusters] = useState<FileCluster[]>([]);
  const [clusterLoading, setClusterLoading] = useState(false);
  const [clusterError, setClusterError] = useState("");
  const [category, setCategory] = useState<Category>("all");
  const [visualResults, setVisualResults] = useState<SearchResult[] | null>(null);
  const [visualLoading, setVisualLoading] = useState(false);
  const visualActive = visualLoading || visualResults !== null;
  const search = useSearch(400, category === "all" ? [] : [category], !visualMode && !visualActive);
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
  const [listed, setListed] = useState(false);
  const [files, setFiles] = useState<IndexedFile[]>([]);
  const [libraryLoading, setLibraryLoading] = useState(false);
  const [view, setView] = useState<"grid" | "list">("grid");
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
      setListed(false);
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
      if (!controller.signal.aborted) {
        setFiles(all);
        setListed(true);
      }
    } catch (error) {
      if (!controller.signal.aborted) {
        setLibraryError(error instanceof Error ? error.message : "Could not load files.");
      }
    } finally {
      if (!controller.signal.aborted) setLibraryLoading(false);
    }
  }, [backend.online, libraryEnabled]);
  useEffect(() => {
    void refresh();
  }, [refresh, backend.indexedFiles]);
  useEffect(
    () => () => {
      fileRefresh.current?.abort();
      visualRequest.current?.abort();
    },
    [],
  );
  useEffect(() => {
    if (!["library", "photos", "collections"].includes(section) || !backend.online) return;
    const request = new AbortController();
    let active = true;
    setClusterLoading(true);
    setClusterError("");
    getClusters(request.signal)
      .then((response) => {
        if (active) setClusters(response.clusters);
      })
      .catch((error) => {
        if (active) setClusterError(error instanceof Error ? error.message : "Unable to load collections.");
      })
      .finally(() => {
        if (active) setClusterLoading(false);
      });
    return () => {
      active = false;
      request.abort();
    };
  }, [section, backend.online, backend.indexedFiles]);

  const ready = listed && backend.online && libraryEnabled && !libraryError && !libraryLoading;
  const sortedFiles = useMemo(
    () => [...files].sort((a, b) => (b.modified_at || "").localeCompare(a.modified_at || "")),
    [files],
  );
  function folder(path: string) {
    const parent = path.split(/[\\/]/).slice(-2, -1)[0];
    return /^file-[a-z0-9_-]{8}$/i.test(parent) ? "Uploads" : parent || "Computer";
  }
  function entry(result: SearchResult): Entry {
    return {
      id: result.filePath,
      name: result.fileName,
      type: result.fileType,
      image: result.previewUrl,
      source: folder(result.filePath),
      open: () => setSelected(result),
      ocr: result.metadata.ocr_indexed === true || result.metadata.content_source === "ocr",
      detail: Array.isArray(result.metadata.locations) && result.metadata.locations.length>1 ? "Found in "+result.metadata.locations.length+" locations" : result.snippet || result.matchExplanation.summary,
    };
  }
  const entries = useMemo(
    () =>
      sortedFiles.map((file) => ({
        ...entry(asResult(file)),
        modified: Date.parse(file.modified_at || ""),
        detail: undefined,
      })),
    [sortedFiles],
  );
  const groups = useMemo(
    () => clusters.map((group) => ({ title: group.title, ids: new Set(group.files.map((f) => f.path)) })),
    [clusters],
  );
  const sources = useMemo(() => Array.from(new Set(entries.map((e) => e.source))).sort(), [entries]);
  const shown = useMemo(() => {
    const matches = (visualMode ? (visualResults ?? []) : search.results)
      .map(entry)
      .filter((f) => !source || f.source === source);
    if (sort === "default") return matches;
    return matches.sort((a, b) => (sort === "name" ? 1 : -1) * names.compare(a.name, b.name));
  }, [visualResults, visualMode, search.results, source, sort]);
  const waiting = visualMode ? visualLoading : search.isTyping || search.loading;
  const error = visualMode ? visualError : search.error;
  const submitted = visualMode
    ? visualResults !== null
    : !!search.currentQuery.trim() && search.status !== "idle";
  const statusText = backend.checking ? "Connecting" : backend.message;
  const counts = useMemo(() => {
    const known = files.length > 0 && files.every((f) => typeof f.metadata.ocr_indexed === "boolean");
    let text = 0,
      visual = 0,
      ocr = 0;
    for (const { metadata: m } of files) {
      if (m.text_indexed === true || ["text_extraction", "ocr"].includes(String(m.content_source))) text++;
      if (m.visual_indexed === true || m.content_source === "clip_image") visual++;
      if (m.ocr_indexed === true || m.content_source === "ocr") ocr++;
    }
    const percent = (n: number) => (ready && files.length ? Math.round((n * 100) / files.length) : null);
    return {
      coverage: [known || !visual ? percent(text) : null, percent(visual), known ? percent(ocr) : null],
      models: [text, visual, ocr].map((n) => (ready && n ? "Indexed" : "Unknown")),
    };
  }, [ready, files]);
  useEffect(() => {
    if (!backend.checking)
      log(
        "devices",
        backend.online ? "Local service connected" : "Local service offline",
        "This computer",
        !backend.online,
      );
  }, [backend.checking, backend.online, log]);
  const lastSearch = useRef<SearchResult[] | null>(null);
  useEffect(() => {
    if (
      !visualMode &&
      !waiting &&
      (search.status === "success" || search.status === "empty") &&
      lastSearch.current !== search.results
    ) {
      lastSearch.current = search.results;
      log("search", "Search complete", search.results.length + " results");
    }
  }, [visualMode, waiting, search.status, search.results, log]);
  async function perform(action: () => Promise<void>) {
    setBusy(true);
    setNotice("");
    setFileError("");
    try {
      await action();
      log("indexing", "Library updated", "Local indexing service");
    } catch (error) {
      log("indexing", "Index operation failed", "Check indexing details", true);
      setFileError(error instanceof Error ? error.message : "Something went wrong.");
    } finally {
      setBusy(false);
      if (visualMode) clearVisual();
      await Promise.all([refresh(), search.refreshSearch()]);
    }
  }
  async function handleUpload(event: React.ChangeEvent<HTMLInputElement>) {
    const selectedFiles = Array.from(event.target.files || []);
    event.target.value = "";
    if (!selectedFiles.length) return;
    await perform(async () => {
      let indexed = 0;
      const failures = [];
      for (const file of selectedFiles) {
        try {
          await uploadFile(file);
          indexed += 1;
        } catch (error) {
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
    setVisualError("");
    setVisualLabel("");
  }
  function chooseMode(mode: string) {
    clearVisual();
    setSource("");
    if (mode === "visual" || mode === "similar") {
      setVisualMode(mode);
      setCategory("all");
    } else {
      setVisualMode(null);
      search.setMode(mode as SearchMode);
    }
  }
  async function runVisual(action: (signal: AbortSignal) => Promise<SearchResult[]>, label: string) {
    clearVisual();
    const controller = new AbortController();
    visualRequest.current = controller;
    setVisualLoading(true);
    setVisualLabel(label);
    setSort("default");
    try {
      const results = await action(controller.signal);
      if (!controller.signal.aborted) {
        setVisualResults(results);
        log("search", "Visual search complete", results.length + " results");
      }
    } catch (e) {
      if (!controller.signal.aborted)
        setVisualError(e instanceof Error ? e.message : "Visual search failed.");
    } finally {
      if (!controller.signal.aborted) setVisualLoading(false);
    }
  }
  const similar =
    visualImageEnabled && backend.online
      ? (item: Entry) => {
          if (!item.image) return;
          const image = item.image;
          chooseMode("similar");
          go("search");
          void runVisual(async (signal) => {
            const response = await fetch(image, { signal });
            if (!response.ok) throw Error("Cannot open this image.");
            const blob = await response.blob();
            return searchVisualImage(new File([blob], item.name, { type: blob.type }), signal);
          }, "Similar to " + item.name);
        }
      : undefined;
  function submit() {
    if (visualMode === "visual") {
      void runVisual((signal) => searchVisualText(search.currentQuery.trim(), signal), "Image content");
    } else if (!visualMode) void search.submitSearch();
  }

  return (
    <main className={"life dashboard" + (darkMode ? " theme-dark" : "")}>
      <div className="workspace">
        <Navigation page={section} go={go} />
        <PageTransition page={section}>
          {windowsApp && <WindowsStatusBar />}
          {section === "dashboard" ? (
            <Overview
              go={go}
              files={entries}
              libraryReady={ready}
              openType={(i) => {
                go(i === 4 ? "photos" : "library");
                browse.reset(i);
              }}
              total={backend.indexAvailable ? backend.indexedFiles : null}
              pending={backend.indexAvailable ? backend.pendingFiles : null}
              status={statusText}
              online={backend.online}
              coverage={counts.coverage}
              models={counts.models}
              events={events}
            />
          ) : section === "search" ? (
            <section>
              <header className="section-head">
                <div>
                  <h1>Search</h1>
                  <p className="subline">Find a phrase, describe an idea or match an image.</p>
                </div>
                <button className="pill" onClick={() => go("devices")}>
                  <Laptop />
                  {backend.online ? "This computer" : statusText}
                </button>
              </header>
              <div className="tile search-box">
                <form
                  className="row"
                  onSubmit={(e) => {
                    e.preventDefault();
                    submit();
                  }}
                >
                  <Search />
                  {visualMode === "similar" ? (
                    <span className="cut">{visualLabel || "Choose a reference image"}</span>
                  ) : (
                    <input
                      ref={searchInputRef}
                      type="search"
                      aria-label="Search your files"
                      maxLength={MAX_QUERY_LENGTH}
                      value={search.currentQuery}
                      placeholder={visualMode ? "Describe a photo…" : "Search files, text or concepts…"}
                      onChange={(e) => {
                        clearVisual();
                        search.setCurrentQuery(e.target.value);
                      }}
                    />
                  )}
                  {(search.currentQuery || visualActive) && (
                    <button
                      className="icon-button"
                      type="button"
                      aria-label="Clear search"
                      onClick={() => {
                        clearVisual();
                        search.resetSearch();
                      }}
                    >
                      <X size={16} />
                    </button>
                  )}
                  {visualMode !== "similar" && (
                    <button
                      type="submit"
                      className="primary-button"
                      disabled={
                        !search.currentQuery.trim() || !backend.online || (!!visualMode && !visualTextEnabled)
                      }
                    >
                      Search
                    </button>
                  )}
                </form>
                <div className="filters">
                  <select
                    id="search-mode"
                    aria-label="Search mode"
                    value={visualMode || search.mode}
                    onChange={(e) => chooseMode(e.target.value)}
                  >
                    <option value="exact">Exact</option>
                    <option value="keyword">Keyword</option>
                    <option value="semantic">Semantic</option>
                    <option value="hybrid">Hybrid</option>
                    <option value="visual" disabled={!visualTextEnabled}>
                      Visual
                    </option>
                    <option value="similar" disabled={!visualImageEnabled}>
                      Similar image
                    </option>
                  </select>
                  {!visualMode && search.mode !== "exact" && (
                    <label className="row">
                      Relevance{" "}
                      <input
                        aria-label="Score threshold"
                        type="range"
                        min="0"
                        max="1"
                        step=".05"
                        value={search.threshold}
                        onChange={(e) => search.setThreshold(Number(e.target.value))}
                      />
                      {search.threshold.toFixed(2)}
                    </label>
                  )}
                  {!visualMode && (
                    <select
                      aria-label="Search file type"
                      value={category}
                      onChange={(e) => setCategory(e.target.value as Category)}
                    >
                      <option value="all">All types</option>
                      <option value="image">Images</option>
                      <option value="document">Documents</option>
                      <option value="other">Other</option>
                    </select>
                  )}
                  <label className="secondary-button photo-upload">
                    <Image size={17} /> Search by image
                    <input
                      type="file"
                      aria-label="Search by image"
                      disabled={!backend.online || !visualImageEnabled}
                      accept="image/jpeg,image/png,image/webp,image/bmp,image/tiff,image/gif"
                      onChange={(e) => {
                        const file = e.target.files?.[0];
                        e.target.value = "";
                        if (file) {
                          chooseMode("similar");
                          void runVisual(
                            (signal) => searchVisualImage(file, signal),
                            "Similar to " + file.name,
                          );
                        }
                      }}
                    />
                  </label>
                </div>
              </div>
              <div className="section-head results-head">
                <h2 role="status" key={visualMode || search.mode}>
                  {waiting ? (
                    "Searching…"
                  ) : submitted && !error ? (
                    <>
                      <Count value={shown.length} /> {shown.length === 1 ? "result" : "results"}
                    </>
                  ) : (
                    "Results"
                  )}
                </h2>
                <div className="filters">
                  <select
                    aria-label="Result source"
                    value={source}
                    onChange={(e) => setSource(e.target.value)}
                  >
                    <option value="">All folders</option>
                    {sources.map((s) => (
                      <option key={s}>{s}</option>
                    ))}
                  </select>
                  <select
                    aria-label="Sort files"
                    value={sort}
                    onChange={(e) => setSort(e.target.value as SortOrder)}
                  >
                    <option value="default">Relevance</option>
                    <option value="name">Name A–Z</option>
                    <option value="reverse-name">Name Z–A</option>
                  </select>
                  <button
                    className="circle"
                    aria-label={view === "grid" ? "List view" : "Grid view"}
                    onClick={() => setView(view === "grid" ? "list" : "grid")}
                  >
                    {view === "grid" ? <List /> : <Grid2X2 />}
                  </button>
                </div>
              </div>
              {error ? (
                <p className="warning" role="alert">
                  {error}
                </p>
              ) : !backend.online ? (
                <p className="blank">
                  {backend.checking ? "Connecting…" : "Start the local service to search this computer."}
                </p>
              ) : waiting ? (
                <div className="blank">
                  <Loader2 className="spin mx-auto" />
                </div>
              ) : !submitted || !shown.length ? (
                <p className="blank">
                  {submitted
                    ? "No matches. Try another query or filter."
                    : visualMode === "similar"
                      ? "Select an image above to find similar photos."
                      : "Your matches will appear here."}
                </p>
              ) : (
                <Cards
                  key={source + sort + category}
                  items={shown}
                  list={view === "list"}
                  similar={similar}
                  bookmarks={bookmarks}
                />
              )}
            </section>
          ) : section === "library" || section === "collections" || section === "photos" ? (
            <Library
              mode={section}
              files={entries}
              groups={groups}
              state={browse}
              bookmarks={bookmarks}
              similar={similar}
              message={
                !backend.online
                  ? statusText
                  : libraryError ||
                    clusterError ||
                    (libraryLoading || clusterLoading
                      ? "Loading library…"
                      : !libraryEnabled
                        ? "Library unavailable on this service."
                        : "")
              }
            />
          ) : (
            <section className="controls-page">
              <header className="section-head">
                <h1>{pages[section][0]}</h1>
                <span>{statusText}</span>
              </header>
              {windowsApp && <WindowsPanel page={section} />}
              {!windowsApp && section === "devices" && <DesktopMobileAccessCard online={backend.online} />}
              {!windowsApp && section === "indexing" && (
                <>
                  <div className="settings-card">
                    <div>
                      <h2>Local index</h2>
                      <p className="subline">
                        {statusText} ·{" "}
                        {backend.indexAvailable ? backend.pendingFiles + " pending" : "Status unavailable"}
                      </p>
                    </div>
                    <button className="primary-button" onClick={() => setManage(true)}>
                      <Plus size={18} /> Add files
                    </button>
                  </div>
                  <div className="settings-card">
                    <div>
                      <h2>Indexed library</h2>
                      <p className="subline">
                        {ready ? files.length + " files" : libraryError || "Waiting for library"}
                      </p>
                    </div>
                    <button
                      className="secondary-button"
                      disabled={!libraryEnabled || libraryLoading}
                      onClick={() => void refresh()}
                    >
                      Refresh files
                    </button>
                  </div>
                  {events
                    .filter((e) => e.page === "indexing")
                    .map((e, i) => (
                      <p key={i} className="settings-card">
                        {e.title} · {new Date(e.time).toLocaleString()}
                      </p>
                    ))}
                </>
              )}
              {!windowsApp && section === "models" && (
                <>
                  <div className="tile dark-panel model-header">
                    <Cpu />
                    <h2>Local AI models</h2>
                    <small>
                      Desktop models run in the local service. Index records show prior use. Live model
                      installation and offline readiness are unavailable through this API.
                    </small>
                  </div>
                  {["Text embeddings", "Visual embeddings", "OCR"].map((name, i) => (
                    <div className="settings-card" key={name}>
                      <div>
                        <h2>{name}</h2>
                        <p className="subline">
                          {counts.models[i]} ·{" "}
                          {counts.coverage[i] === null
                            ? "Coverage unavailable"
                            : counts.coverage[i] + "% of files in this index"}
                        </p>
                      </div>
                      <button
                        className="secondary-button"
                        disabled={i === 1 && !visualTextEnabled}
                        onClick={() => {
                          if (i === 2) go("indexing");
                          else {
                            chooseMode(i === 1 ? "visual" : "semantic");
                            go("search");
                          }
                        }}
                      >
                        {["Try semantic search", "Try visual search", "Index files"][i]}{" "}
                        <ArrowUpRight size={16} />
                      </button>
                    </div>
                  ))}
                  <p className="muted">
                    A file can be in several indexes. OCR counts images with recognized text. Older services
                    may omit coverage.
                  </p>
                </>
              )}
              {section === "settings" && (
                <>
                  <div className="settings-card">
                    <div>
                      <h2>Appearance</h2>
                      <p className="subline">Motion follows your device’s accessibility setting.</p>
                    </div>
                    <button
                      className="secondary-button"
                      role="switch"
                      aria-checked={darkMode}
                      onClick={() => setDarkMode((v) => !v)}
                    >
                      {darkMode ? <Moon size={18} /> : <Sun size={18} />} Dark mode
                    </button>
                  </div>
                  <div className="settings-card">
                    <h2>Mobile access</h2>
                    <button className="primary-button" onClick={() => go("devices")}>
                      Manage devices
                    </button>
                  </div>
                </>
              )}
            </section>
          )}
        </PageTransition>
      </div>
      {manage && (
        <div
          className="manage-overlay"
          onMouseDown={(event) => {
            if (event.target === event.currentTarget) closeManage();
          }}
        >
          <section
            ref={manageDialog}
            tabIndex={-1}
            className="manage-dialog"
            role="dialog"
            aria-modal="true"
            aria-labelledby="manage-title"
          >
            <div className="manage-heading">
              <div>
                <p className="eyebrow">BUILD YOUR LIBRARY</p>
                <h2 id="manage-title">Add files to LifeLens</h2>
              </div>
              <button
                className="icon-button"
                onClick={closeManage}
                data-dialog-initial-focus
                aria-label="Close"
              >
                <X size={20} />
              </button>
            </div>
            <p>
              {uploadEnabled
                ? "Upload files or index an existing folder on this computer."
                : "Enter a local file or folder path to index it on this computer."}
            </p>
            {uploadEnabled && (
              <>
                <label className={`upload-area ${!backend.online || busy ? "disabled" : ""}`}>
                  <UploadCloud size={26} />
                  <strong>Choose files to upload</strong>
                  <span>Documents, images, PDFs and notes</span>
                  <input type="file" multiple disabled={!backend.online || busy} onChange={handleUpload} />
                </label>
                <div className="or-divider">OR INDEX A LOCAL PATH</div>
              </>
            )}
            <form
              className="path-form"
              onSubmit={(event) => {
                event.preventDefault();
                if (!path.trim()) return;
                void perform(async () => {
                  const response = await indexPath(path.trim());
                  setNotice(
                    response.status === "completed"
                      ? `Indexed ${response.summary.indexed_files} files and encountered ${response.summary.failed_files} failures.`
                      : "Index request accepted.",
                  );
                  setPath("");
                });
              }}
            >
              <input
                value={path}
                onChange={(event) => setPath(event.target.value)}
                placeholder="C:\\path\\to\\folder"
                aria-label="Local file or folder path"
              />
              <button className="primary-button" disabled={!backend.online || busy || !path.trim()}>
                {busy ? <Loader2 className="spin" size={17} /> : <Plus size={17} />} Index path
              </button>
            </form>
            {backend.indexingState === "running" && (
              <p className="dialog-notice" role="status">
                {backend.message}
              </p>
            )}
            {fileError && (
              <p className="dialog-error" role="alert">
                {fileError}
              </p>
            )}
            {notice && (
              <p className="dialog-notice" role="status">
                {notice}
              </p>
            )}
            {libraryEnabled && (
              <div className="manage-files">
                <div>
                  <strong>Indexed files</strong>
                  <span>{files.length} files</span>
                </div>
                <div className="manage-file-list">
                  {sortedFiles.map((file) => (
                    <div className="manage-file" key={file.path}>
                      <FileText size={17} />
                      <span title={file.path}>{file.file_name}</span>
                      {removalEnabled && (
                        <button
                          disabled={busy}
                          aria-label={`Remove ${file.file_name} from index`}
                          onClick={() =>
                            void perform(async () => {
                              await removeFileFromIndex(file.path);
                              setNotice(`${file.file_name} removed from the index.`);
                            })
                          }
                        >
                          <Trash2 size={16} />
                        </button>
                      )}
                    </div>
                  ))}
                </div>
              </div>
            )}
            {removalEnabled && (
              <p className="manage-note">Removing a file from the index keeps the original on your device.</p>
            )}
          </section>
        </div>
      )}
      <PreviewPanel result={selected} onClose={closePreview} />
    </main>
  );
}

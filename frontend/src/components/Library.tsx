import { desktopAction, windowsApp } from "./WindowsPanel.tsx";
import { useMemo, useState } from "react";
import { ArrowUpRight, Bookmark, Folder, Grid2X2, List, ScanSearch, Search } from "lucide-react";
import { kind, Thumbnail, types, type Entry } from "./Overview.tsx";

export function useSaved() {
  const [saved, update] = useState<Set<string>>(() => {
    try {
      return new Set(JSON.parse((windowsApp ? sessionStorage : localStorage).getItem("lifelens-saved") || "[]"));
    } catch {
      return new Set();
    }
  });
  const [temporary, setTemporary] = useState(false);
  function persist(next: Set<string>) {
    update(next);
    try {
      if (windowsApp) {
        sessionStorage.setItem("lifelens-saved",JSON.stringify([...next]));
        for (const id of new Set([...saved,...next])) {
          if (saved.has(id)!==next.has(id)) void desktopAction(next.has(id)?"save":"unsave",id).catch(()=>setTemporary(true));
        }
      } else localStorage.setItem("lifelens-saved", JSON.stringify([...next]));
      setTemporary(false);
    } catch {
      setTemporary(true);
    }
  }
  function toggle(id: string) {
    const next = new Set(saved);
    if (next.has(id)) next.delete(id);
    else next.add(id);
    persist(next);
  }
  return { saved, toggle, temporary, saveAll: (ids: Set<string>) => persist(new Set([...saved, ...ids])) };
}
type Actions = { bookmarks: ReturnType<typeof useSaved>; similar?: (entry: Entry) => void };
export function Cards({
  items,
  bookmarks,
  similar,
  list = false,
}: { items: Entry[]; list?: boolean } & Actions) {
  const [limit, increase] = useState(40);
  return (
    <>
      {bookmarks.temporary && (
        <p className="warning">Saved selections are available for this session only.</p>
      )}
      <div className={list ? "file-grid rows" : "file-grid"}>
        {items.slice(0, limit).map((item, i) => {
          const type = types[kind(item.name, item.type)].label;
          const saved = bookmarks.saved.has(item.id);
          return (
            <article
              key={item.id}
              className="tile file-tile"
              style={{ animationDelay: "calc(var(--launch, 0s) + " + Math.min(i, 8) * 0.048 + "s)" }}
            >
              <button
                className="file-open"
                title={item.name}
                onClick={item.open}
                aria-label={"Preview " + item.name}
              >
                <Thumbnail item={item} position={i} />
                <span className="format">{type}</span>
                <strong>{item.name}</strong>
              </button>
              {item.detail && <small className="result-detail">{item.detail}</small>}
              <div className="file-bottom">
                <small title={item.source} className="cut">
                  {item.source}
                  {item.ocr ? " · OCR" : ""}
                  {item.modified ? <time>{new Date(item.modified).toLocaleDateString()}</time> : null}
                </small>
                {similar && type === "Images" ? (
                  <button
                    title="Find similar images"
                    aria-label={"Find similar to " + item.name}
                    onClick={() => similar(item)}
                  >
                    <ScanSearch />
                  </button>
                ) : (
                  <button title="Open preview" aria-label={"Open " + item.name} onClick={item.open}>
                    <ArrowUpRight />
                  </button>
                )}
                <button
                  title={saved ? "Remove bookmark" : "Save for later"}
                  aria-label={"Save " + item.name}
                  aria-pressed={saved}
                  onClick={() => bookmarks.toggle(item.id)}
                >
                  <Bookmark fill={saved ? "currentColor" : "none"} />
                </button>
              </div>
            </article>
          );
        })}
      </div>
      {items.length > limit && (
        <button className="secondary-button load" onClick={() => increase((n) => n + 40)}>
          Show more files
        </button>
      )}
    </>
  );
}

export function useBrowse() {
  const [query, setQuery] = useState("");
  const [group, setGroup] = useState("");
  const [filter, setFilter] = useState(-1);
  const [source, setSource] = useState("");
  const [list, setList] = useState(false);
  const reset = (value = -1) => {
    setFilter(value);
    setSource("");
    setQuery("");
    setGroup("");
  };
  return { query, setQuery, group, setGroup, filter, setFilter, source, setSource, list, setList, reset };
}

export type Group = { title: string; ids: Set<string> };
export function Library({
  files,
  groups = [],
  mode,
  state,
  bookmarks,
  similar,
  message,
}: Actions & {
  files: Entry[];
  groups?: Group[];
  mode: "library" | "photos" | "collections";
  state: ReturnType<typeof useBrowse>;
  message?: string;
}) {
  const { query, setQuery, group, setGroup, filter, setFilter, source, setSource, list, setList } = state;
  const photos = mode === "photos";
  const sources = useMemo(() => Array.from(new Set(files.map((f) => f.source))).sort(), [files]);
  const saved = files.filter((f) => bookmarks.saved.has(f.id));
  const collections = [{ title: "Saved for later", ids: bookmarks.saved }, ...groups];
  const chosen = collections.find((c) => c.title === group);
  const visible = files.filter(
    (f) =>
      (!chosen || chosen.ids.has(f.id)) &&
      (photos ? kind(f.name, f.type) === 4 : filter < 0 || kind(f.name, f.type) === filter) &&
      (!source || source === f.source) &&
      f.name.toLowerCase().includes(query.trim().toLowerCase()),
  );
  return (
    <section>
      <header className="section-head">
        <div>
          <h1>{photos ? "Photos" : mode === "collections" && !group ? "Collections" : group || "Library"}</h1>
          <p className="subline">
            {visible.length} {visible.length === 1 ? "file" : "files"} ·{" "}
            {group === "Saved for later" ? "Bookmarked on this device" : "Browse your indexed files"}
          </p>
        </div>
        <div className="filters">
          <label className="query">
            <Search size={15} />
            <input
              placeholder="Filter by name"
              aria-label="Filter by name"
              value={query}
              onChange={(e) => setQuery(e.target.value)}
            />
          </label>
          {!photos && (
            <select value={filter} aria-label="File type" onChange={(e) => setFilter(Number(e.target.value))}>
              <option value={-1}>All types</option>
              {types.map((t, i) => (
                <option key={t.label} value={i}>
                  {t.label}
                </option>
              ))}
            </select>
          )}
          <select aria-label="File source" value={source} onChange={(e) => setSource(e.target.value)}>
            <option value="">All sources</option>
            {sources.map((s) => (
              <option key={s}>{s}</option>
            ))}
          </select>
          <button
            className="circle"
            aria-label={list ? "Grid view" : "List view"}
            onClick={() => setList(!list)}
          >
            {list ? <Grid2X2 /> : <List />}
          </button>
        </div>
      </header>
      {message && (
        <p className="subline" role="status">
          {message}
        </p>
      )}
      <div className="browse">
        <div>
          {visible.length ? (
            <Cards items={visible} list={list} bookmarks={bookmarks} similar={similar} />
          ) : (
            <p className="blank">
              {group === "Saved for later" && !saved.length
                ? "Bookmark a file in your library to see it here."
                : "No files match this view."}
            </p>
          )}
        </div>
        <aside className="tile groups">
          <div className="between">
            <h2>Collections</h2>
            {group && (
              <button className="pill" onClick={() => setGroup("")}>
                All
              </button>
            )}
          </div>
          {collections.map(({ title, ids }, i) => {
            const count = i ? ids.size : saved.length;
            return (
              <button
                key={i + title}
                aria-pressed={group === title}
                onClick={() => setGroup(group === title ? "" : title)}
              >
                <span>{i ? <Folder /> : <Bookmark />}</span>
                <div>
                  <div className="between">
                    <strong className="cut" title={title}>
                      {title}
                    </strong>
                    <small>{count}</small>
                  </div>
                  <div className="meter">
                    <i style={{ width: Math.min(100, (count * 100) / Math.max(1, files.length)) + "%" }} />
                  </div>
                </div>
              </button>
            );
          })}
          <footer>
            <strong>{saved.length}</strong> saved on this device
          </footer>
        </aside>
      </div>
    </section>
  );
}

import { useContext, useEffect, useMemo, useRef, useState } from "react";
import { animate, useReducedMotion } from "framer-motion";
import {
  ArrowRight,
  ArrowUpRight,
  Bell,
  CalendarDays,
  Check,
  ChevronLeft,
  ChevronRight,
  CircleAlert,
  CircleCheckBig,
  Clock3,
  Cpu,
  File,
  Files,
  FileSpreadsheet,
  FileText,
  Image,
  Laptop,
  Layers,
  PlusCircle,
  Presentation,
  Search,
  Smartphone,
  Sparkles,
  WifiOff,
} from "lucide-react";
import { IntroPhase, type Page } from "./Workspace.tsx";

export const types = [
  { label: "PDF", icon: FileText, tint: "#ffd5c1" },
  { label: "Documents", icon: Files, tint: "#aaead8" },
  { label: "Slides", icon: Presentation, tint: "#ffe3bc" },
  { label: "Sheets", icon: FileSpreadsheet, tint: "#cceaba" },
  { label: "Images", icon: Image, tint: "#c5e2f0" },
  { label: "Other", icon: File, tint: "#eddbcf" },
];

export function kind(name: string, type: string) {
  if (type === "image" || /\.(jpg|jpeg|png|webp|gif|tiff?|bmp|heic|avif)$/i.test(name)) return 4;
  if (/\.pdf$/i.test(name) || type === "pdf") return 0;
  if (/\.(pptx?|odp|key)$/i.test(name)) return 2;
  if (/\.(xlsx?|csv|ods|tsv)$/i.test(name)) return 3;
  if (/\.(docx?|txt|md|rtf|odt)$/i.test(name) || ["text", "document", "docx"].includes(type)) return 1;
  return 5;
}

export type Entry = {
  id: string;
  name: string;
  type: string;
  source: string;
  image?: string | null;
  modified?: number;
  ocr?: boolean;
  detail?: string;
  open: () => void;
};
export type Activity = { time: number; title: string; info: string; failed?: boolean; page: Page };
type OverviewProps = {
  go: (page: Page) => void;
  files: Entry[];
  openType: (index: number) => void;
  total: number | null;
  pending: number | null;
  status: string;
  online: boolean;
  phone?: boolean;
  coverage: (number | null)[];
  models: string[];
  events: Activity[];
  libraryReady: boolean;
};

export function Count({ value }: { value: number | null }) {
  const ref = useRef<HTMLSpanElement>(null);
  const phase = useContext(IntroPhase);
  const reduced = useReducedMotion() || phase === "skipped";
  const previous = useRef(0);
  useEffect(() => {
    const node = ref.current;
    if (!node || value === null || reduced || phase === "priming") return;
    const intro = node.closest(".opening .scene")?.getAnimations?.()[0];
    const delay = intro ? Math.max(0, 1.85 - Number(intro.currentTime) / 1000) : 0.08;
    const animation = animate(previous.current, value, {
      ease: [0.32, 0.1, 0.3, 1],
      delay,
      duration: 0.8,
      onUpdate(n) {
        previous.current = n;
        node.textContent = Math.round(n).toLocaleString();
      },
    });
    return () => animation.stop();
  }, [phase, reduced, value]);
  return (
    <span className="count" ref={ref} aria-label={value?.toLocaleString()}>
      {value === null ? "—" : reduced ? value.toLocaleString() : 0}
    </span>
  );
}

export function Thumbnail({ item, position }: { item: Entry; position: number }) {
  const [failed, setFailed] = useState(false);
  const group = types[kind(item.name, item.type)];
  const Icon = group.icon;
  return (
    <div
      className="thumb"
      style={{
        backgroundColor: item.image
          ? "#e1edeb"
          : [group.tint, "#a7ebd3", "#ffd4ba", "#cbe9bc", "#c7e4f5"][position % 5],
      }}
    >
      {item.image && !failed ? (
        <img loading="lazy" decoding="async" src={item.image} alt="" onError={() => setFailed(true)} />
      ) : (
        <span>
          <Icon />
        </span>
      )}
    </div>
  );
}

function sameDay(a: Date, b: Date) {
  return a.toDateString() === b.toDateString();
}
function Calendar({ events, go }: { events: Activity[]; go: OverviewProps["go"] }) {
  const [date, select] = useState(() => new Date());
  const [expanded, expand] = useState(false);
  const first = new Date(date.getFullYear(), date.getMonth(), 1);
  const start = new Date(expanded ? first : date);
  start.setDate(start.getDate() - ((start.getDay() + 6) % 7));
  const change = (step: number) => select(new Date(first.getFullYear(), first.getMonth() + step, 1));
  const list = events.filter((e) => sameDay(new Date(e.time), date));
  return (
    <section className="agenda">
      <div className="calendar">
        <div className="between">
          <button
            className="month"
            aria-expanded={expanded}
            title="Toggle full month"
            onClick={() => expand(!expanded)}
          >
            {date.toLocaleString(undefined, { month: "long" })}, {date.getFullYear()}
          </button>
          <div className="row">
            <button className="circle" aria-label="Previous month" onClick={() => change(-1)}>
              <ChevronLeft />
            </button>
            <button className="circle" aria-label="Next month" onClick={() => change(1)}>
              <ChevronRight />
            </button>
          </div>
        </div>
        <div className="days">
          {Array.from({ length: expanded ? 42 : 7 }, (_, i) => {
            const day = new Date(start);
            day.setDate(day.getDate() + i);
            const n = events.filter((e) => sameDay(new Date(e.time), day)).length;
            return (
              <button
                key={day.getTime()}
                aria-label={day.toDateString() + ", " + n + " events"}
                aria-pressed={sameDay(day, date)}
                onClick={() => {
                  select(day);
                  expand(false);
                }}
                className={day.getMonth() !== date.getMonth() ? "outside" : ""}
              >
                {i < 7 && <span>{day.toLocaleDateString(undefined, { weekday: "short" })}</span>}
                {day.getDate()}
                <i>{"•".repeat(Math.min(3, n))}</i>
              </button>
            );
          })}
        </div>
        {expanded && (
          <button
            className="pill"
            onClick={() => {
              select(new Date());
              expand(false);
            }}
          >
            Today
          </button>
        )}
      </div>
      <div className="activity-head between">
        <h2>Activity</h2>
        <Bell size={16} />
      </div>
      <div className="date-label">
        {sameDay(date, new Date())
          ? "Today"
          : date.toLocaleDateString(undefined, { month: "short", day: "numeric" })}{" "}
        · {list.length} {list.length === 1 ? "event" : "events"}
      </div>
      <div className="notices">
        {list.length === 0 ? (
          <p className="muted">
            <CalendarDays size={17} /> No activity recorded for this day.
          </p>
        ) : (
          list.map((e, i) => {
            const Icon = e.failed
              ? CircleAlert
              : e.page === "search"
                ? Search
                : e.page === "devices"
                  ? Laptop
                  : e.page === "models"
                    ? Cpu
                    : CircleCheckBig;
            return (
              <button
                key={e.time + ":" + i}
                className="notice"
                style={{
                  animationDelay: "calc(var(--row-launch, 0s) + .14s + " + Math.min(i, 4) * 0.1 + "s)",
                }}
                onClick={() => go(e.page)}
              >
                <span className={e.failed ? "error" : ""}>
                  <Icon />
                </span>
                <div>
                  <strong className="cut">{e.title}</strong>
                  <small className="cut">{e.info}</small>
                </div>
                <time dateTime={new Date(e.time).toISOString()}>
                  {new Date(e.time).toLocaleTimeString([], { hour: "2-digit", minute: "2-digit" })}
                </time>
              </button>
            );
          })
        )}
      </div>
    </section>
  );
}

export function Overview({
  go,
  files,
  openType,
  total,
  pending,
  status,
  online,
  phone,
  coverage,
  models,
  events,
  libraryReady,
}: OverviewProps) {
  const [period, setPeriod] = useState(7);
  const counts = useMemo(
    () =>
      files.reduce(
        (a, f) => {
          a[kind(f.name, f.type)]++;
          return a;
        },
        types.map(() => 0),
      ),
    [files],
  );
  const recent = useMemo(
    () =>
      files
        .filter((f) => f.modified)
        .sort((a, b) => b.modified! - a.modified!)
        .slice(0, 12),
    [files],
  );
  const fraction = total && pending !== null ? total / (total + pending) : 0;
  const indexEvents = events.filter((e) => e.page === "indexing" && e.time >= Date.now() - period * 86400000);
  const Device = phone ? Smartphone : Laptop;
  const rail = useRef<HTMLDivElement>(null);
  const [end, setEnd] = useState(false);
  return (
    <div className="overview">
      <div className="overview-main">
        <section className="tile dark-panel hero">
          <div>
            <h1>
              Find anything. <em>Remember</em> everything.
            </h1>
            <div className="row hero-bottom">
              <small>
                LifeLens AI searches documents, photos
                <br />
                and notes on your {phone ? "phone" : "computer"}.
              </small>
              <button className="pill apricot" onClick={() => go("search")}>
                <Search /> Search files
              </button>
            </div>
          </div>
          <button className="device" onClick={() => go("devices")} aria-label="View devices">
            <span>
              <Device />
              {online ? <Check /> : <WifiOff />}
            </span>
            {!online
              ? "Offline"
              : phone
                ? models.includes("Ready")
                  ? "AI ready"
                  : "Phone"
                : models.includes("Indexed")
                  ? "AI indexed"
                  : "Connected"}
          </button>
        </section>
        <div className="upper">
          <section className="tile categories">
            <div className="between">
              <h2>Indexed library</h2>
              <button aria-label="Browse library" onClick={() => go("library")}>
                <ArrowUpRight />
              </button>
            </div>
            <div className="type-grid" aria-label="File categories">
              {types.map(({ icon: Icon, label, tint }, i) => (
                <button key={label} title={label} onClick={() => openType(i)}>
                  <span style={{ background: tint }}>
                    <Icon />
                  </span>
                  <strong>{label}</strong>
                  <small>{libraryReady ? counts[i].toLocaleString() : "—"}</small>
                </button>
              ))}
            </div>
          </section>
          <section className="tile index-data">
            <div className="between">
              <span>Indexed files</span>
              <button aria-label="Indexing details" onClick={() => go("indexing")}>
                <ArrowRight />
              </button>
            </div>
            <div className="big">
              <Count value={total} />
            </div>
            <div className="segments">
              {["Docs", "Images", "Other"].map((label, i) => {
                const n = [counts[0] + counts[1] + counts[2] + counts[3], counts[4], counts[5]][i];
                return (
                  <div key={label}>
                    <small>{label}</small>
                    <div className="meter">
                      <i
                        style={{ width: (libraryReady && files.length ? (100 * n) / files.length : 0) + "%" }}
                      />
                    </div>
                    <small>{libraryReady ? n : "—"}</small>
                  </div>
                );
              })}
            </div>
          </section>
          <section className="tile coverage">
            <span>Index coverage</span>
            <div className="bars">
              {["Text", "Visual", "OCR"].map((label, i) => {
                const value = coverage[i];
                return (
                  <div key={label} title={label + " · " + (value === null ? "Unavailable" : value + "%")}>
                    <div className="track">
                      <div style={{ height: (value ?? 0) + "%" }}>
                        <b>{value === null ? "—" : value + "%"}</b>
                      </div>
                    </div>
                    <small>{label}</small>
                  </div>
                );
              })}
            </div>
          </section>
        </div>
        <div className="lower">
          <section className="tile statistics">
            <div className="between">
              <h2>Statistics</h2>
              <div className="tabs">
                {[7, 30].map((n) => (
                  <button key={n} aria-pressed={period === n} onClick={() => setPeriod(n)}>
                    {n === 7 ? "Weekly" : "Monthly"}
                  </button>
                ))}
              </div>
            </div>
            <div className="row stat-total">
              <div className="big">
                <Count value={total} />
              </div>
              <small>files indexed</small>
            </div>
            <div className="meter">
              <i style={{ width: 100 * fraction + "%" }} />
            </div>
            <small key={period} className="history">
              {indexEvents.length
                ? indexEvents.length + (indexEvents.length === 1 ? " indexing event" : " indexing events")
                : "No indexing events recorded"}{" "}
              · {period} days{phone ? "" : " · this session"}
            </small>
            <div className="stat-cells">
              <button onClick={() => go("library")}>
                <Files />
                <Count value={total} />
                <small>Indexed files</small>
              </button>
              <button onClick={() => go("indexing")}>
                <Clock3 />
                <Count value={pending} />
                <small>Pending files</small>
              </button>
            </div>
          </section>
          <button className="tile dark-panel status-panel" onClick={() => go("indexing")}>
            <div>
              <span className="status-symbol">{online ? <Layers /> : <WifiOff />}</span>
              <div>
                <strong>{phone ? "Local index" : "Indexing service"}</strong>
                <small>{status}</small>
              </div>
              <ArrowUpRight />
            </div>
          </button>
          <section className="tile model-card">
            <div className="model-list">
              <span>
                <Sparkles />
              </span>
              <strong>{phone ? "On device" : "Local AI"}</strong>
              {["Text", "Visual", "OCR"].map((name, i) => (
                <small key={name}>
                  <i className={models[i] === "Ready" || models[i] === "Indexed" ? "ok" : ""} />
                  {name} · {models[i]}
                </small>
              ))}
            </div>
            <div>
              <h2>
                AI model
                <br />
                management
              </h2>
              <small>{phone ? "Check offline readiness." : "Review local capabilities."}</small>
              <button className="pill mint" onClick={() => go("models")}>
                <Cpu /> Manage models
              </button>
            </div>
          </section>
        </div>
      </div>
      <div className="side">
        <Calendar events={events} go={go} />
        <section className="recent">
          <div className="between">
            <h2>Recent files</h2>
            <button
              aria-label={recent.length > 2 ? (end ? "Back to first file" : "Next files") : "Open all files"}
              onClick={() => {
                if (recent.length <= 2) go("library");
                else if (end) rail.current?.scrollTo({ left: 0, behavior: "smooth" });
                else rail.current?.scrollBy({ left: rail.current.clientWidth * 0.8, behavior: "smooth" });
              }}
            >
              {end ? <ChevronLeft /> : <ArrowRight />}
            </button>
          </div>
          <div
            className="carousel"
            ref={rail}
            onScroll={(e) => {
              const a = e.currentTarget;
              setEnd(a.scrollLeft + a.clientWidth >= a.scrollWidth - 3);
            }}
          >
            {recent.length ? (
              recent.map((f, i) => (
                <button
                  className="recent-file"
                  key={f.id}
                  style={{
                    animationDelay: "calc(var(--row-launch, 0s) + .12s + " + Math.min(i, 4) * 0.08 + "s)",
                  }}
                  onClick={f.open}
                >
                  <Thumbnail item={f} position={i} />
                  <strong>{f.name}</strong>
                  <small className="cut">
                    {f.source} · {types[kind(f.name, f.type)].label}
                  </small>
                </button>
              ))
            ) : (
              <button className="empty-recent" onClick={() => go("indexing")}>
                <PlusCircle /> No recent files
              </button>
            )}
          </div>
        </section>
      </div>
    </div>
  );
}

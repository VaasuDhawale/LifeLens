import { createContext, useEffect, useRef, useState, type ReactNode } from "react";
import { AnimatePresence, motion, useReducedMotion } from "framer-motion";
import {
  Aperture,
  Bookmark,
  Cpu,
  FolderOpen,
  Image,
  LayoutGrid,
  MonitorSmartphone,
  MoreHorizontal,
  ScanLine,
  Search,
  Settings,
  X,
} from "lucide-react";

export const pages = {
  dashboard: ["Dashboard", LayoutGrid],
  search: ["Search", Search],
  library: ["Library", FolderOpen],
  photos: ["Photos", Image],
  collections: ["Collections", Bookmark],
  devices: ["Devices", MonitorSmartphone],
  indexing: ["Indexing", ScanLine],
  models: ["AI Models", Cpu],
  settings: ["Settings", Settings],
} as const;
export type Page = keyof typeof pages;

export function Navigation({ page, go }: { page: Page; go: (p: Page) => void }) {
  const [more, setMore] = useState(false);
  const reduced = useReducedMotion();
  const items = Object.keys(pages) as Page[];
  useEffect(() => {
    if (!more) return;
    function close(event: KeyboardEvent) {
      if (event.key === "Escape") setMore(false);
    }
    window.addEventListener("keydown", close);
    return () => window.removeEventListener("keydown", close);
  }, [more]);
  const button = (p: Page) => {
    const [label, Icon] = pages[p];
    return (
      <button
        key={p}
        aria-current={page === p ? "page" : undefined}
        aria-label={label}
        onClick={() => {
          setMore(false);
          go(p);
        }}
      >
        {p === page && (
          <motion.i
            className="indicator"
            layoutId="current-page"
            transition={reduced ? { duration: 0 } : { type: "spring", stiffness: 420, damping: 33 }}
          />
        )}
        <Icon />
        <span>{label}</span>
      </button>
    );
  };
  return (
    <>
      {more && <button className="nav-shade" aria-label="Close menu" onClick={() => setMore(false)} />}
      <nav className="rail" aria-label="Main navigation">
        <button
          className="mark"
          aria-label="LifeLens home"
          onClick={() => {
            setMore(false);
            go("dashboard");
          }}
        >
          <Aperture />
        </button>
        {items.slice(0, 4).map(button)}
        <div className={more ? "overflow-links shown" : "overflow-links"}>{items.slice(4).map(button)}</div>
        <button
          className="more-nav"
          aria-label="More pages"
          aria-expanded={more}
          onClick={() => setMore(!more)}
        >
          {items.slice(4).includes(page) && !more && <i className="indicator" />}
          {more ? <X /> : <MoreHorizontal />}
          <span>More</span>
        </button>
      </nav>
    </>
  );
}

export function PageTransition({ page, children }: { page: Page; children: ReactNode }) {
  const reduced = useReducedMotion();
  useEffect(() => {
    window.scrollTo({ top: 0, behavior: "instant" });
  }, [page]);
  return (
    <div className="page-stack">
      <AnimatePresence initial={false} mode="popLayout">
        <motion.div
          key={page}
          className="current-page"
          initial={reduced ? false : { opacity: 0, y: 12 }}
          animate={{
            opacity: 1,
            y: 0,
            transition: { duration: reduced ? 0 : 0.38, ease: [0.2, 0.76, 0.23, 1] },
          }}
          exit={{
            opacity: 0,
            y: reduced ? 0 : -12,
            pointerEvents: "none",
            transition: { duration: reduced ? 0 : 0.19 },
          }}
        >
          {children}
        </motion.div>
      </AnimatePresence>
    </div>
  );
}

export const IntroPhase = createContext<"priming" | "skipped" | "ready">("ready");
export function Launch({ children }: { children: ReactNode }) {
  const reduced = useReducedMotion();
  const [opening, start] = useState(
    () => typeof window !== "undefined" && !window.matchMedia?.("(prefers-reduced-motion: reduce)").matches,
  );
  const [skipped, skip] = useState(false);
  const [painted, setPainted] = useState(false);
  const surface = useRef<HTMLDivElement>(null);
  const stop = () => {
    skip(true);
    start(false);
  };
  useEffect(() => {
    if (!opening) return;
    let frame = 0;
    let timer: ReturnType<typeof setTimeout>;
    // Wait for paced paints, not a fixed number of callbacks. The first
    // composite of a cold WebView may take several hundred milliseconds.
    let stable = 0;
    let last = performance.now();
    const started = last;
    function prime(now: number) {
      stable = now - last < 42 ? stable + 1 : 0;
      last = now;
      if ((stable < 5 || now - started < 95) && now - started < 1100) {
        frame = requestAnimationFrame(prime);
        return;
      }
      // Synchronize CSS animations with the counter clock after warm-up.
      for (const animation of surface.current?.getAnimations?.({ subtree: true }) ?? []) {
        if (animation instanceof CSSAnimation) animation.currentTime = 0;
      }
      setPainted(true);
      timer = setTimeout(() => start(false), 2900);
    }
    frame = requestAnimationFrame(prime);
    function cancel(e: KeyboardEvent) {
      if (e.key === "Escape") stop();
    }
    window.addEventListener("keydown", cancel);
    return () => {
      cancelAnimationFrame(frame);
      clearTimeout(timer);
      window.removeEventListener("keydown", cancel);
    };
  }, [opening]);
  const preparing = opening && !reduced && !painted;
  return (
    <div
      ref={surface}
      className={preparing ? "opening priming" : opening && !reduced ? "opening" : skipped ? "skip" : ""}
    >
      {opening && !reduced && <div className="intro" aria-hidden="true" />}
      <IntroPhase.Provider value={preparing ? "priming" : skipped ? "skipped" : "ready"}>
        <div
          className="scene"
          onPointerDownCapture={() => {
            if (opening) stop();
          }}
          onFocusCapture={() => {
            if (opening) stop();
          }}
        >
          {children}
        </div>
      </IntroPhase.Provider>
      {opening && !reduced && (
        <>
          <div className="flying" aria-hidden="true">
            <Aperture />
            <span>LifeLens AI</span>
          </div>
          <button className="skip-intro" onClick={stop}>
            Skip intro
          </button>
        </>
      )}
    </div>
  );
}

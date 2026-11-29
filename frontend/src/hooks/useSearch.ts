import { useCallback, useEffect, useMemo, useRef, useState } from "react";

import { searchFiles, type SearchMode, type SearchResult } from "../services/api.ts";

type SearchStatus = "idle" | "loading" | "success" | "empty" | "error";

type SearchState = {
  currentQuery: string;
  debouncedQuery: string;
  threshold: number;
  mode: SearchMode;
  loading: boolean;
  isTyping: boolean;
  results: SearchResult[];
  error: string | null;
  status: SearchStatus;
  setCurrentQuery: (query: string) => void;
  setThreshold: (threshold: number) => void;
  setMode: (mode: SearchMode) => void;
  submitSearch: (query?: string) => Promise<void>;
  resetSearch: () => void;
  refreshSearch: () => Promise<void>;
};

const DEFAULT_THRESHOLD = 0.45;
const DEFAULT_MODE: SearchMode = "hybrid";

export function useSearch(debounceMs = 320, fileTypes: string[] = [], enabled = true): SearchState {
  const [currentQuery, setCurrentQuery] = useState("");
  const debouncedQuery = useDebouncedValue(currentQuery, debounceMs);
  const [threshold, setThresholdState] = useState(DEFAULT_THRESHOLD);
  const debouncedThreshold = useDebouncedValue(threshold, 180);
  const [mode, setModeState] = useState<SearchMode>(DEFAULT_MODE);
  const [results, setResults] = useState<SearchResult[]>([]);
  const [error, setError] = useState<string | null>(null);
  const [loading, setLoading] = useState(false);
  const [hasSearched, setHasSearched] = useState(false);
  const abortRef = useRef<AbortController | null>(null);
  const completedSearchKeyRef = useRef("");
  const currentQueryRef = useRef("");
  const inFlightSearchKeyRef = useRef("");
  const thresholdRef = useRef(DEFAULT_THRESHOLD);
  const modeRef = useRef<SearchMode>(DEFAULT_MODE);
  const filtersKey = fileTypes.join(",");
  const filtersRef = useRef(filtersKey);
  filtersRef.current = filtersKey;
  const enabledRef = useRef(enabled);
  enabledRef.current = enabled;

  const updateCurrentQuery = useCallback((query: string) => {
    currentQueryRef.current = query;
    setCurrentQuery(query);
  }, []);

  const updateThreshold = useCallback((nextThreshold: number) => {
    const normalizedThreshold = clampThreshold(nextThreshold);
    thresholdRef.current = normalizedThreshold;
    setThresholdState(normalizedThreshold);
  }, []);

  const updateMode = useCallback((nextMode: SearchMode) => {
    modeRef.current = nextMode;
    setModeState(nextMode);
  }, []);

  const runSearch = useCallback(async (
    rawQuery: string,
    force = false,
    thresholdValue = thresholdRef.current,
    modeValue = modeRef.current,
  ) => {
    const query = rawQuery.trim();
    const normalizedThreshold = clampThreshold(thresholdValue);
    const effectiveThreshold = modeValue === "exact" ? DEFAULT_THRESHOLD : normalizedThreshold;
    const filters = filtersRef.current;
    const cacheKey = `${buildSearchKey(query, effectiveThreshold, modeValue)}::${filters}`;
    const isCurrent = () =>
      enabledRef.current && currentQueryRef.current.trim() === query &&
      (modeValue === "exact" || sameThreshold(thresholdRef.current, effectiveThreshold)) &&
      modeRef.current === modeValue && filtersRef.current === filters;

    if (!isCurrent()) return;

    if (!query) {
      abortRef.current?.abort();
      inFlightSearchKeyRef.current = "";
      completedSearchKeyRef.current = "";
      setLoading(false);
      setError(null);
      setResults([]);
      setHasSearched(false);
      return;
    }

    if (cacheKey === inFlightSearchKeyRef.current ||
        (!force && cacheKey === completedSearchKeyRef.current)) {
      return;
    }

    abortRef.current?.abort();
    inFlightSearchKeyRef.current = cacheKey;
    const controller = new AbortController();
    abortRef.current = controller;
    completedSearchKeyRef.current = "";
    setLoading(true);
    setError(null);
    setResults([]);
    setHasSearched(true);

    try {
      const response = await searchFiles(
        query,
        controller.signal,
        effectiveThreshold,
        modeValue,
        24,
        filters ? filters.split(",") : [],
      );

      if (!controller.signal.aborted && isCurrent()) {
        completedSearchKeyRef.current = cacheKey;
        setResults(response.results);
      }
    } catch (searchError) {
      if (controller.signal.aborted || !isCurrent()) {
        return;
      }

      completedSearchKeyRef.current = cacheKey;
      setResults([]);
      setError(
        searchError instanceof Error
          ? searchError.message
          : "Unable to reach the search backend.",
      );
    } finally {
      if (!controller.signal.aborted) {
        inFlightSearchKeyRef.current = "";
        setLoading(false);
      }
    }
  }, []);

  useEffect(() => {
    if (!enabled) {
      abortRef.current?.abort();
      inFlightSearchKeyRef.current = "";
      setLoading(false);
      return;
    }
    void runSearch(debouncedQuery, false, debouncedThreshold, mode);
  }, [debouncedQuery, debouncedThreshold, enabled, mode, filtersKey, runSearch]);

  useEffect(() => () => {
    abortRef.current?.abort();
    inFlightSearchKeyRef.current = "";
  }, []);

  const submitSearch = useCallback(
    async (query = currentQueryRef.current) => {
      updateCurrentQuery(query);
      await runSearch(query, true, thresholdRef.current, modeRef.current);
    },
    [runSearch, updateCurrentQuery],
  );

  const resetSearch = useCallback(() => {
    abortRef.current?.abort();
    inFlightSearchKeyRef.current = "";
    completedSearchKeyRef.current = "";
    updateCurrentQuery("");
    setResults([]);
    setError(null);
    setLoading(false);
    setHasSearched(false);
  }, [updateCurrentQuery]);

  const refreshSearch = useCallback(async () => {
    abortRef.current?.abort();
    inFlightSearchKeyRef.current = "";
    completedSearchKeyRef.current = "";
    await runSearch(currentQueryRef.current, true);
  }, [runSearch]);

  const status = useMemo<SearchStatus>(() => {
    if (loading) {
      return "loading";
    }
    if (error) {
      return "error";
    }
    if (hasSearched && results.length === 0) {
      return "empty";
    }
    if (results.length > 0) {
      return "success";
    }
    return "idle";
  }, [error, hasSearched, loading, results.length]);

  const isTyping = useMemo(() => {
    const current = currentQuery.trim();
    return (
      current.length > 0 &&
      (current !== debouncedQuery.trim() ||
        (mode !== "exact" && !sameThreshold(threshold, debouncedThreshold)))
    );
  }, [currentQuery, debouncedQuery, threshold, debouncedThreshold, mode]);

  return {
    currentQuery,
    debouncedQuery,
    threshold,
    mode,
    loading,
    isTyping,
    results,
    error,
    status,
    setCurrentQuery: updateCurrentQuery,
    setThreshold: updateThreshold,
    setMode: updateMode,
    submitSearch,
    resetSearch,
    refreshSearch,
  };
}

function buildSearchKey(query: string, threshold: number, mode: SearchMode) {
  return JSON.stringify([query, threshold, mode]);
}

function clampThreshold(threshold: number) {
  if (Number.isNaN(threshold)) {
    return DEFAULT_THRESHOLD;
  }
  return Math.min(Math.max(threshold, 0), 1);
}

function sameThreshold(left: number, right: number) {
  return Math.abs(left - right) < 0.0001;
}

function useDebouncedValue<TValue>(value: TValue, delayMs: number) {
  const [debouncedValue, setDebouncedValue] = useState(value);

  useEffect(() => {
    const timer = window.setTimeout(() => setDebouncedValue(value), delayMs);
    return () => window.clearTimeout(timer);
  }, [delayMs, value]);

  return debouncedValue;
}

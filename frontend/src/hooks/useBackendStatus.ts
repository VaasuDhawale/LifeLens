import { useEffect, useMemo, useState } from "react";

import { getHealth, getIndexingStatus, type IndexingStatusResponse } from "../services/api.ts";
import { isAndroidNative } from "../services/platform.ts";

type BackendStatus = {
  online: boolean;
  checking: boolean;
  message: string;
  indexedFiles: number;
  pendingFiles: number;
  indexingState: IndexingStatusResponse["state"] | "unknown";
  hasIndexedFiles: boolean;
  indexAvailable: boolean;
};

export function useBackendStatus(pollMs = 6000): BackendStatus {
  const [online, setOnline] = useState(false);
  const [checking, setChecking] = useState(true);
  const [indexingStatus, setIndexingStatus] = useState<IndexingStatusResponse | null>(null);
  const [indexError, setIndexError] = useState(false);

  useEffect(() => {
    if (isAndroidNative()) {
      setOnline(false);
      setChecking(false);
      setIndexingStatus(null);
      setIndexError(false);
      return;
    }
    const controller = new AbortController();
    let timer: number | undefined;

    async function refreshStatus() {
      const [health, index] = await Promise.allSettled([
        getHealth(controller.signal),
        getIndexingStatus(controller.signal),
      ]);
      if (controller.signal.aborted) return;

      const available = health.status === "fulfilled" && health.value.status === "ok";
      setOnline(available);
      setIndexingStatus(available && index.status === "fulfilled" ? index.value : null);
      setIndexError(available && index.status === "rejected");
      setChecking(false);
      timer = window.setTimeout(refreshStatus, pollMs);
    }

    void refreshStatus();
    return () => {
      controller.abort();
      window.clearTimeout(timer);
    };
  }, [pollMs]);

  return useMemo(() => {
    const indexedFiles = indexingStatus?.indexed_files ?? 0;
    const pendingFiles = indexingStatus?.pending_files ?? 0;
    const indexingState = indexingStatus?.state ?? "unknown";

    return {
      online,
      checking,
      indexedFiles,
      pendingFiles,
      indexingState,
      hasIndexedFiles: indexedFiles > 0,
      indexAvailable: online && indexingStatus !== null && indexingState !== "error",
      message: indexError ? "Index unavailable" : getStatusMessage({ online, checking, indexedFiles, pendingFiles, indexingState }),
    };
  }, [checking, indexingStatus, online, indexError]);
}

function getStatusMessage({
  online,
  checking,
  indexedFiles,
  pendingFiles,
  indexingState,
}: {
  online: boolean;
  checking: boolean;
  indexedFiles: number;
  pendingFiles: number;
  indexingState: BackendStatus["indexingState"];
}) {
  if (checking) {
    return "Checking backend";
  }
  if (!online) {
    return "Backend offline";
  }
  if (indexingState === "error") return "Indexing failed";
  if (indexingState === "paused") return "Indexing paused";
  if (indexingState === "running") {
    return pendingFiles ? `Indexing · ${pendingFiles} pending` : "Indexing files";
  }
  if (indexedFiles === 0) {
    return "No files indexed";
  }
  return `${indexedFiles} indexed`;
}

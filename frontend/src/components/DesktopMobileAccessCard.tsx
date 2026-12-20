import { useCallback, useEffect, useState } from "react";
import { RefreshCw, ShieldCheck, Smartphone, Trash2 } from "lucide-react";

type RemoteStatus = { enabled: boolean; read_only: boolean; shared_roots_count: number; paired_devices_count: number };
type PendingReq = { challenge_id: string; device_name: string; scopes: string[]; created_at: string };
type PairedDev = { device_id: string; device_name: string; scopes: string[]; revoked: boolean; last_seen_at?: string | null };
type SharedSrc = { source_id: string; display_name: string; root_path: string };

export function DesktopMobileAccessCard({ online }: { online: boolean }) {
  const [status, setStatus] = useState<RemoteStatus | null>(null);
  const [pending, setPending] = useState<PendingReq[]>([]);
  const [devices, setDevices] = useState<PairedDev[]>([]);
  const [sharedSources, setSharedSources] = useState<SharedSrc[]>([]);
  const [challenge, setChallenge] = useState<{ challenge_id: string; code: string; expires_in_seconds: number } | null>(null);
  const [folderPath, setFolderPath] = useState("");
  const [msg, setMsg] = useState("");

  const refresh = useCallback(async () => {
    if (!online) return;
    try {
      const [s, p, d, sh] = await Promise.all([
        fetch("/api/v1/remote/status").then((r) => (r.ok ? r.json() : null)),
        fetch("/api/v1/remote/pair/pending").then((r) => (r.ok ? r.json() : { pending: [] })),
        fetch("/api/v1/remote/devices").then((r) => (r.ok ? r.json() : { devices: [] })),
        fetch("/api/v1/remote/shared-sources").then((r) => (r.ok ? r.json() : { sources: [] })),
      ]);
      if (s) setStatus(s);
      setPending(p.pending ?? []);
      setDevices(d.devices ?? []);
      setSharedSources(sh.sources ?? []);
    } catch {
      // Ignore transient errors when backend restarts
    }
  }, [online]);

  useEffect(() => {
    void refresh();
  }, [refresh]);

  const handleCreateChallenge = async () => {
    setMsg("");
    const res = await fetch("/api/v1/remote/pair/challenge", {
      method: "POST",
      headers: { "Content-Type": "application/json" },
      body: JSON.stringify({ device_name: "Android Phone" }),
    });
    if (!res.ok) {
      const err = await res.json().catch(() => ({}));
      setMsg(err.detail || "Enable remote access (enable_remote_access=true) to pair devices.");
      return;
    }
    setChallenge(await res.json());
  };

  const handleApprove = async (challengeId: string) => {
    await fetch(`/api/v1/remote/pair/${encodeURIComponent(challengeId)}/approve`, { method: "POST" });
    await refresh();
  };

  const handleReject = async (challengeId: string) => {
    await fetch(`/api/v1/remote/pair/${encodeURIComponent(challengeId)}/reject`, { method: "POST" });
    await refresh();
  };

  const handleRevoke = async (deviceId: string) => {
    await fetch(`/api/v1/remote/devices/${encodeURIComponent(deviceId)}`, { method: "DELETE" });
    await refresh();
  };

  const handleAddFolder = async () => {
    if (!folderPath.trim()) return;
    setMsg("");
    const res = await fetch("/api/v1/remote/shared-sources", {
      method: "POST",
      headers: { "Content-Type": "application/json" },
      body: JSON.stringify({ root_path: folderPath.trim() }),
    });
    if (!res.ok) {
      const err = await res.json().catch(() => ({}));
      setMsg(err.detail || "Unable to share folder.");
      return;
    }
    setFolderPath("");
    await refresh();
  };

  const handleRemoveFolder = async (sourceId: string) => {
    await fetch(`/api/v1/remote/shared-sources/${encodeURIComponent(sourceId)}`, { method: "DELETE" });
    await refresh();
  };

  return (
    <div className="settings-card" style={{ flexDirection: "column", alignItems: "stretch", gap: "0.75rem" }}>
      <div style={{ display: "flex", justifyContent: "space-between", alignItems: "center" }}>
        <div>
          <strong>Mobile Access &amp; Paired Devices</strong>
          <span>
            {status
              ? status.enabled
                ? `Enabled (Read-Only) · ${status.shared_roots_count} shared folder(s) · ${status.paired_devices_count} active device(s)`
                : "Disabled by default (set LIFELENS_ENABLE_REMOTE_ACCESS=true with private HTTPS)"
              : "Connect backend to manage mobile pairing."}
          </span>
        </div>
        <button type="button" className="secondary-button" disabled={!online} onClick={() => void refresh()}>
          <RefreshCw size={14} /> Refresh
        </button>
      </div>

      {online && (
        <>
          <div style={{ display: "flex", gap: "0.5rem", flexWrap: "wrap" }}>
            <button type="button" className="secondary-button" disabled={!status?.enabled} onClick={() => void handleCreateChallenge()}>
              <Smartphone size={14} /> Pair New Device
            </button>
            {challenge && (
              <span style={{ fontSize: "0.82rem", fontFamily: "monospace" }}>
                Challenge: <strong>{challenge.challenge_id}</strong> · Code: <strong>{challenge.code}</strong> ({challenge.expires_in_seconds}s)
              </span>
            )}
          </div>

          {pending.length > 0 && (
            <div style={{ fontSize: "0.82rem" }}>
              <strong>Pending Approval</strong>
              {pending.map((p) => (
                <div key={p.challenge_id} style={{ display: "flex", justifyContent: "space-between", marginTop: 4 }}>
                  <span>{p.device_name} ({p.challenge_id.slice(0, 8)}…)</span>
                  <span style={{ display: "flex", gap: 6 }}>
                    <button type="button" className="secondary-button" onClick={() => void handleApprove(p.challenge_id)}>Approve</button>
                    <button type="button" className="secondary-button" onClick={() => void handleReject(p.challenge_id)}>Reject</button>
                  </span>
                </div>
              ))}
            </div>
          )}

          <div style={{ display: "flex", gap: "0.5rem" }}>
            <input
              value={folderPath}
              onChange={(e) => setFolderPath(e.target.value)}
              placeholder="C:\\path\\to\\shared\\folder"
              aria-label="Share folder path with mobile"
              style={{ flex: 1 }}
            />
            <button type="button" className="secondary-button" disabled={!folderPath.trim()} onClick={() => void handleAddFolder()}>
              <ShieldCheck size={14} /> Share Folder
            </button>
          </div>

          {sharedSources.map((s) => (
            <div key={s.source_id} style={{ display: "flex", justifyContent: "space-between", fontSize: "0.82rem" }}>
              <span>{s.display_name} ({s.root_path})</span>
              <button type="button" className="secondary-button" aria-label={"Stop sharing "+s.display_name} onClick={() => void handleRemoveFolder(s.source_id)}>
                <Trash2 size={13} />
              </button>
            </div>
          ))}

          {devices.map((d) => (
            <div key={d.device_id} style={{ display: "flex", justifyContent: "space-between", fontSize: "0.82rem" }}>
              <span>{d.device_name} · {d.revoked ? "Revoked" : "Authorized"}</span>
              {!d.revoked && (
                <button type="button" className="secondary-button" onClick={() => void handleRevoke(d.device_id)}>Revoke</button>
              )}
            </div>
          ))}

          {msg && <span style={{ fontSize: "0.82rem", color: "#d97706" }}>{msg}</span>}
        </>
      )}
    </div>
  );
}

import {
  deleteDownloadRecord,
  getDownloadRecord,
  getDownloadsByOwner,
  putDownloadRecord,
  upsertCachedTrack,
} from "./db.js";

const activeControllers = new Map();

export class DownloadManagerWeb {
  constructor(onUpdate) {
    this.onUpdate = onUpdate;
    this.stateByTrackId = new Map();
  }

  async loadForOwner(ownerId) {
    const rows = await getDownloadsByOwner(ownerId);
    this.stateByTrackId = new Map();
    for (const r of rows) {
      // Partial downloads from a prior interrupted session must never appear completed.
      if (r.status === "DOWNLOADING" || r.status === "QUEUED") {
        const failed = { ...r, status: "FAILED", errorMessage: "Download interrupted. Tap Retry." };
        await putDownloadRecord(failed);
        this.stateByTrackId.set(r.trackId, failed);
      } else {
        this.stateByTrackId.set(r.trackId, r);
      }
    }
    this.onUpdate();
  }

  clearMemory() {
    for (const ctrl of activeControllers.values()) {
      ctrl.abort();
    }
    activeControllers.clear();
    this.stateByTrackId = new Map();
    this.onUpdate();
  }

  getState(trackId) {
    return this.stateByTrackId.get(trackId) || null;
  }

  getAllItems() {
    return [...this.stateByTrackId.values()];
  }

  async enqueue(ownerId, track) {
    if (!track || track.source === "LOCAL" || !track.downloadAllowed || !track.downloadUrl) {
      return false;
    }
    const existing = this.stateByTrackId.get(track.id);
    if (existing && (existing.status === "COMPLETED" || existing.status === "DOWNLOADING" || existing.status === "QUEUED")) {
      return false;
    }

    await upsertCachedTrack(track);
    const key = `${ownerId}::${track.id}`;
    const initial = {
      key,
      ownerId,
      trackId: track.id,
      status: "QUEUED",
      progressPercent: 0,
      bytesDownloaded: 0,
      totalBytes: -1,
      errorMessage: null,
      blob: null,
      track: { ...track, blob: undefined },
    };
    this.stateByTrackId.set(track.id, initial);
    await putDownloadRecord(initial);
    this.onUpdate();

    this._runFetch(ownerId, track);
    return true;
  }

  async retry(ownerId, track) {
    if (!track || !track.downloadAllowed || !track.downloadUrl) return;
    await this.enqueue(ownerId, track);
  }

  async removeOrCancel(ownerId, trackId) {
    const key = `${ownerId}::${trackId}`;
    const ctrl = activeControllers.get(key);
    if (ctrl) {
      ctrl.abort();
      activeControllers.delete(key);
    }
    this.stateByTrackId.delete(trackId);
    await deleteDownloadRecord(ownerId, trackId);
    this.onUpdate();
  }

  async _runFetch(ownerId, track) {
    const key = `${ownerId}::${track.id}`;
    const ctrl = new AbortController();
    activeControllers.set(key, ctrl);

    const setState = async (patch, persist = false) => {
      const prev = this.stateByTrackId.get(track.id) || { key, ownerId, trackId: track.id, track };
      const next = { ...prev, ...patch };
      this.stateByTrackId.set(track.id, next);
      if (persist) {
        await putDownloadRecord(next);
      }
      this.onUpdate();
    };

    try {
      await setState({ status: "DOWNLOADING", progressPercent: 0, errorMessage: null }, true);
      const resp = await fetch(track.downloadUrl, { signal: ctrl.signal });
      if (!resp.ok) {
        throw new Error(`Provider returned HTTP ${resp.status}`);
      }

      const contentLength = Number(resp.headers.get("content-length") || -1);
      const contentType = resp.headers.get("content-type") || "audio/mpeg";
      let blob;

      if (resp.body && resp.body.getReader) {
        const reader = resp.body.getReader();
        const chunks = [];
        let received = 0;
        let lastUiUpdate = 0;

        while (true) {
          const { done, value } = await reader.read();
          if (done) break;
          chunks.push(value);
          received += value.byteLength;
          const now = Date.now();
          if (now - lastUiUpdate > 150) {
            lastUiUpdate = now;
            const pct = contentLength > 0 ? Math.min(99, Math.round((received / contentLength) * 100)) : 50;
            this.stateByTrackId.set(track.id, {
              ...this.stateByTrackId.get(track.id),
              status: "DOWNLOADING",
              bytesDownloaded: received,
              totalBytes: contentLength,
              progressPercent: pct,
            });
            this.onUpdate();
          }
        }
        blob = new Blob(chunks, { type: contentType });
      } else {
        blob = await resp.blob();
      }

      if (!blob || blob.size === 0) {
        throw new Error("Downloaded file was empty.");
      }

      await setState(
        {
          status: "COMPLETED",
          progressPercent: 100,
          bytesDownloaded: blob.size,
          totalBytes: blob.size,
          errorMessage: null,
          blob,
        },
        true
      );
    } catch (err) {
      if (err?.name === "AbortError") return;
      const message =
        err?.name === "QuotaExceededError"
          ? "Browser storage full. Remove other downloads or imported files."
          : !navigator.onLine
          ? "Offline. Reconnect and tap Retry."
          : err?.message || "Download failed. Check connection or CORS access.";
      await setState({ status: "FAILED", errorMessage: message, blob: null }, true);
    } finally {
      activeControllers.delete(key);
    }
  }
}

export async function resolveOfflineBlob(ownerId, track) {
  if (track.source === "LOCAL" && track.blob) return track.blob;
  const dl = await getDownloadRecord(ownerId, track.id);
  if (dl && dl.status === "COMPLETED" && dl.blob) return dl.blob;
  return null;
}

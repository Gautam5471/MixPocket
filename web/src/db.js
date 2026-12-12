const DB_NAME = "mixpocket_web_db";
const DB_VERSION = 1;
export const GUEST_OWNER_ID = "guest";

let dbPromise = null;

export function openDb() {
  if (dbPromise) return dbPromise;
  dbPromise = new Promise((resolve, reject) => {
    const req = indexedDB.open(DB_NAME, DB_VERSION);
    req.onupgradeneeded = (event) => {
      const db = event.target.result;
      if (!db.objectStoreNames.contains("playlists")) {
        const pl = db.createObjectStore("playlists", { keyPath: "id" });
        pl.createIndex("ownerId", "ownerId", { unique: false });
        pl.createIndex("ownerSync", ["ownerId", "syncId"], { unique: true });
      }
      if (!db.objectStoreNames.contains("listening_events")) {
        const ev = db.createObjectStore("listening_events", { keyPath: "id" });
        ev.createIndex("ownerId", "ownerId", { unique: false });
        ev.createIndex("ownerSync", ["ownerId", "syncId"], { unique: true });
      }
      if (!db.objectStoreNames.contains("cached_tracks")) {
        db.createObjectStore("cached_tracks", { keyPath: "id" });
      }
      if (!db.objectStoreNames.contains("imported_tracks")) {
        const imp = db.createObjectStore("imported_tracks", { keyPath: "id" });
        imp.createIndex("ownerId", "ownerId", { unique: false });
      }
      if (!db.objectStoreNames.contains("downloads")) {
        const dl = db.createObjectStore("downloads", { keyPath: "key" });
        dl.createIndex("ownerId", "ownerId", { unique: false });
      }
      if (!db.objectStoreNames.contains("preferences")) {
        db.createObjectStore("preferences", { keyPath: "key" });
      }
    };
    req.onsuccess = () => resolve(req.result);
    req.onerror = () => reject(req.error || new Error("Unable to open IndexedDB"));
  });
  return dbPromise;
}

function txDone(tx) {
  return new Promise((resolve, reject) => {
    tx.oncomplete = () => resolve();
    tx.onerror = () => reject(tx.error || new Error("IndexedDB transaction failed"));
    tx.onabort = () => reject(tx.error || new Error("IndexedDB transaction aborted"));
  });
}

function reqPromise(req) {
  return new Promise((resolve, reject) => {
    req.onsuccess = () => resolve(req.result);
    req.onerror = () => reject(req.error || new Error("IndexedDB request failed"));
  });
}

export async function getPref(key, fallback = null) {
  const db = await openDb();
  const tx = db.transaction("preferences", "readonly");
  const row = await reqPromise(tx.objectStore("preferences").get(key));
  return row ? row.value : fallback;
}

export async function setPref(key, value) {
  const db = await openDb();
  const tx = db.transaction("preferences", "readwrite");
  tx.objectStore("preferences").put({ key, value });
  await txDone(tx);
}

export async function upsertCachedTrack(track) {
  if (!track || track.source === "DEMO") return;
  const db = await openDb();
  const tx = db.transaction("cached_tracks", "readwrite");
  const copy = { ...track };
  delete copy.blob;
  tx.objectStore("cached_tracks").put(copy);
  await txDone(tx);
}

export async function getAllCachedTracksMap() {
  const db = await openDb();
  const tx = db.transaction("cached_tracks", "readonly");
  const rows = await reqPromise(tx.objectStore("cached_tracks").getAll());
  return new Map(rows.map((r) => [r.id, r]));
}

export async function getPlaylistsByOwner(ownerId) {
  const db = await openDb();
  const tx = db.transaction("playlists", "readonly");
  const rows = await reqPromise(tx.objectStore("playlists").index("ownerId").getAll(ownerId));
  return rows.sort((a, b) => (b.createdAt || 0) - (a.createdAt || 0));
}

export async function getPlaylistById(id) {
  const db = await openDb();
  const tx = db.transaction("playlists", "readonly");
  return reqPromise(tx.objectStore("playlists").get(id));
}

export async function putPlaylist(playlist) {
  const db = await openDb();
  const tx = db.transaction("playlists", "readwrite");
  tx.objectStore("playlists").put(playlist);
  await txDone(tx);
  return playlist;
}

export async function upsertSyncedPlaylist(ownerId, syncId, name, createdAt, trackIds) {
  const db = await openDb();
  const tx = db.transaction("playlists", "readwrite");
  const store = tx.objectStore("playlists");
  const existing = await reqPromise(store.index("ownerSync").get([ownerId, syncId]));
  const row = existing
    ? { ...existing, name, trackIds: [...trackIds] }
    : {
        id: `${ownerId}::${syncId}`,
        ownerId,
        syncId,
        name,
        createdAt,
        trackIds: [...trackIds],
      };
  store.put(row);
  await txDone(tx);
  return row;
}

export async function deletePlaylistById(id) {
  const db = await openDb();
  const tx = db.transaction("playlists", "readwrite");
  tx.objectStore("playlists").delete(id);
  await txDone(tx);
}

export async function getEventsByOwner(ownerId) {
  const db = await openDb();
  const tx = db.transaction("listening_events", "readonly");
  const rows = await reqPromise(tx.objectStore("listening_events").index("ownerId").getAll(ownerId));
  return rows.sort((a, b) => (b.playedAt || 0) - (a.playedAt || 0));
}

export async function insertListeningEvent(event) {
  const db = await openDb();
  const tx = db.transaction("listening_events", "readwrite");
  const store = tx.objectStore("listening_events");
  const existing = await reqPromise(store.index("ownerSync").get([event.ownerId, event.syncId]));
  if (!existing) {
    store.put(event);
  }
  await txDone(tx);
}

export async function getImportedTracksByOwner(ownerId) {
  const db = await openDb();
  const tx = db.transaction("imported_tracks", "readonly");
  const rows = await reqPromise(tx.objectStore("imported_tracks").index("ownerId").getAll(ownerId));
  return rows.sort((a, b) => (b.addedAt || 0) - (a.addedAt || 0));
}

export async function getAllImportedTracksMap() {
  const db = await openDb();
  const tx = db.transaction("imported_tracks", "readonly");
  const rows = await reqPromise(tx.objectStore("imported_tracks").getAll());
  return new Map(rows.map((r) => [r.id, r]));
}

export async function putImportedTrack(record) {
  const db = await openDb();
  const tx = db.transaction("imported_tracks", "readwrite");
  tx.objectStore("imported_tracks").put(record);
  await txDone(tx);
}

export async function deleteImportedTrackById(id) {
  const db = await openDb();
  const tx = db.transaction("imported_tracks", "readwrite");
  tx.objectStore("imported_tracks").delete(id);
  await txDone(tx);
}

export async function getDownloadsByOwner(ownerId) {
  const db = await openDb();
  const tx = db.transaction("downloads", "readonly");
  return reqPromise(tx.objectStore("downloads").index("ownerId").getAll(ownerId));
}

export async function getDownloadRecord(ownerId, trackId) {
  const db = await openDb();
  const tx = db.transaction("downloads", "readonly");
  return reqPromise(tx.objectStore("downloads").get(`${ownerId}::${trackId}`));
}

export async function putDownloadRecord(record) {
  const db = await openDb();
  const tx = db.transaction("downloads", "readwrite");
  tx.objectStore("downloads").put(record);
  await txDone(tx);
}

export async function deleteDownloadRecord(ownerId, trackId) {
  const db = await openDb();
  const tx = db.transaction("downloads", "readwrite");
  tx.objectStore("downloads").delete(`${ownerId}::${trackId}`);
  await txDone(tx);
}

export async function hasGuestData() {
  const [pls, evs] = await Promise.all([
    getPlaylistsByOwner(GUEST_OWNER_ID),
    getEventsByOwner(GUEST_OWNER_ID),
  ]);
  return pls.length > 0 || evs.length > 0;
}

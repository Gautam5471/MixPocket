import {
  GUEST_OWNER_ID,
  getAllCachedTracksMap,
  getAllImportedTracksMap,
  getEventsByOwner,
  getPlaylistById,
  getPlaylistsByOwner,
  hasGuestData,
  insertListeningEvent,
  setPref,
  upsertCachedTrack,
  upsertSyncedPlaylist,
} from "./db.js";
import { getDemoTrackById } from "./catalog.js";

const FIREBASE_SDK_VERSION = "11.1.0";

export class FirebaseAccountService {
  constructor({ config, onAuthStateChange, onSyncedDataChange }) {
    this.config = config || {};
    this.onAuthStateChange = onAuthStateChange;
    this.onSyncedDataChange = onSyncedDataChange;

    this.app = null;
    this.auth = null;
    this.db = null;
    this.sdk = null;
    this.currentUser = null;
    this.profileReady = false;
    this.profileError = "";
    this.unsubscribers = [];
    this.playlistTrackUnsubs = new Map();
    this.playlistMetaMap = new Map();
    this.playlistTracksMap = new Map();
    this.initialized = false;
  }

  isConfigured() {
    const fb = this.config?.firebase || {};
    return Boolean(fb.apiKey && fb.appId && fb.projectId);
  }

  getActiveOwnerId() {
    return this.currentUser?.uid || GUEST_OWNER_ID;
  }

  getState() {
    return {
      configured: this.isConfigured(),
      initialized: this.initialized,
      user: this.currentUser
        ? {
            uid: this.currentUser.uid,
            email: this.currentUser.email || "",
            displayName: this.currentUser.displayName || "MixPocket Listener",
          }
        : null,
      profileReady: this.profileReady,
      profileError: this.profileError,
    };
  }

  async init() {
    if (!this.isConfigured()) {
      this.initialized = false;
      this.onAuthStateChange?.(this.getState());
      return;
    }

    try {
      const [appMod, authMod, fsMod] = await Promise.all([
        import(`https://www.gstatic.com/firebasejs/${FIREBASE_SDK_VERSION}/firebase-app.js`),
        import(`https://www.gstatic.com/firebasejs/${FIREBASE_SDK_VERSION}/firebase-auth.js`),
        import(`https://www.gstatic.com/firebasejs/${FIREBASE_SDK_VERSION}/firebase-firestore.js`),
      ]);
      this.sdk = { ...appMod, ...authMod, ...fsMod };

      const existing = appMod.getApps();
      this.app = existing.length ? existing[0] : appMod.initializeApp(this.config.firebase);
      this.auth = authMod.getAuth(this.app);
      this.db = fsMod.getFirestore(this.app);
      this.initialized = true;

      authMod.onAuthStateChanged(this.auth, async (user) => {
        this.detachListeners();
        this.currentUser = user || null;
        this.profileReady = false;
        this.profileError = "";

        if (user) {
          await this.ensureUserProfile(user);
          if (this.profileReady) {
            this.attachListeners(user.uid);
          }
        }
        this.onAuthStateChange?.(this.getState());
      });
    } catch (err) {
      this.initialized = false;
      this.profileError = "Could not load Firebase Web SDK (offline or blocked). Guest mode active.";
      this.onAuthStateChange?.(this.getState());
    }
  }

  async signUp(displayName, email, password) {
    if (!this.initialized) throw new Error("Firebase Web App is not configured.");
    const trimmedName = (displayName || "").trim();
    if (!trimmedName || trimmedName.length > 50) {
      throw new Error("Display name must be 1 to 50 characters.");
    }
    const cred = await this.sdk.createUserWithEmailAndPassword(this.auth, email.trim(), password);
    await this.sdk.updateProfile(cred.user, { displayName: trimmedName });
    this.currentUser = cred.user;
    await this.ensureUserProfile(cred.user, trimmedName);
    if (this.profileReady) {
      this.attachListeners(cred.user.uid);
    }
    this.onAuthStateChange?.(this.getState());
    return this.getState();
  }

  async logIn(email, password) {
    if (!this.initialized) throw new Error("Firebase Web App is not configured.");
    const cred = await this.sdk.signInWithEmailAndPassword(this.auth, email.trim(), password);
    return cred.user;
  }

  async sendPasswordReset(email) {
    if (!this.initialized) throw new Error("Firebase Web App is not configured.");
    await this.sdk.sendPasswordResetEmail(this.auth, email.trim());
  }

  async signOut() {
    this.detachListeners();
    if (this.initialized && this.auth) {
      await this.sdk.signOut(this.auth);
    }
    this.currentUser = null;
    this.profileReady = false;
    this.profileError = "";
    this.onAuthStateChange?.(this.getState());
  }

  async retryProfileSetup() {
    if (!this.currentUser) return;
    await this.ensureUserProfile(this.currentUser);
    if (this.profileReady) {
      this.attachListeners(this.currentUser.uid);
    }
    this.onAuthStateChange?.(this.getState());
  }

  async ensureUserProfile(user, explicitName = "") {
    if (!this.db || !user) return;
    try {
      const userRef = this.sdk.doc(this.db, "users", user.uid);
      const snap = await this.sdk.getDoc(userRef);
      if (!snap.exists()) {
        const displayName = (explicitName || user.displayName || user.email?.split("@")[0] || "Listener")
          .trim()
          .slice(0, 50);
        await this.sdk.setDoc(userRef, {
          displayName: displayName || "Listener",
          createdAt: Math.floor(Date.now()),
        });
      }
      this.profileReady = true;
      this.profileError = "";
    } catch (err) {
      this.profileReady = false;
      this.profileError = err?.message || "Profile setup pending. Retry when online.";
    }
  }

  detachListeners() {
    for (const unsub of this.unsubscribers) {
      try {
        unsub();
      } catch {
        // ignore
      }
    }
    this.unsubscribers = [];
    for (const unsub of this.playlistTrackUnsubs.values()) {
      try {
        unsub();
      } catch {
        // ignore
      }
    }
    this.playlistTrackUnsubs.clear();
    this.playlistMetaMap.clear();
    this.playlistTracksMap.clear();
  }

  attachListeners(uid) {
    this.detachListeners();
    if (!this.db || !uid) return;

    const playlistsCol = this.sdk.collection(this.db, "users", uid, "playlists");
    const unsubPlaylists = this.sdk.onSnapshot(
      playlistsCol,
      (snapshot) => {
        const seenSyncIds = new Set();
        snapshot.forEach((docSnap) => {
          const data = docSnap.data();
          const syncId = data.syncId || docSnap.id;
          seenSyncIds.add(syncId);
          this.playlistMetaMap.set(syncId, {
            syncId,
            name: String(data.name || "Untitled Playlist"),
            createdAt: Number(data.createdAt || Date.now()),
          });
          if (!this.playlistTrackUnsubs.has(syncId)) {
            const tracksCol = this.sdk.collection(this.db, "users", uid, "playlists", syncId, "tracks");
            const unsubTracks = this.sdk.onSnapshot(tracksCol, async (tracksSnap) => {
              const items = [];
              for (const tDoc of tracksSnap.docs) {
                const td = tDoc.data();
                items.push(td);
                if (td.trackId && !getDemoTrackById(td.trackId) && !String(td.trackId).startsWith("local:")) {
                  await upsertCachedTrack({
                    id: td.trackId,
                    title: td.title || "Untitled",
                    artist: td.artist || "Unknown artist",
                    genre: td.genre || "Jamendo",
                    durationMs: Number(td.durationMs || 0),
                    streamUrl: td.streamUrl || "",
                    artworkUrl: td.artworkUrl || "",
                    source: td.source || "JAMENDO",
                    downloadUrl: td.downloadUrl || "",
                    downloadAllowed: Boolean(td.downloadAllowed),
                    licenseName: td.licenseName || "",
                    licenseUrl: td.licenseUrl || "",
                    sourceUrl: td.sourceUrl || "",
                  });
                }
              }
              items.sort((a, b) => Number(a.position || 0) - Number(b.position || 0));
              this.playlistTracksMap.set(
                syncId,
                items.map((x) => x.trackId).filter(Boolean)
              );
              const meta = this.playlistMetaMap.get(syncId);
              if (meta) {
                await upsertSyncedPlaylist(
                  uid,
                  syncId,
                  meta.name,
                  meta.createdAt,
                  this.playlistTracksMap.get(syncId) || []
                );
                this.onSyncedDataChange?.("playlists");
              }
            });
            this.playlistTrackUnsubs.set(syncId, unsubTracks);
          } else {
            const meta = this.playlistMetaMap.get(syncId);
            const trackIds = this.playlistTracksMap.get(syncId) || [];
            upsertSyncedPlaylist(uid, syncId, meta.name, meta.createdAt, trackIds).then(() => {
              this.onSyncedDataChange?.("playlists");
            });
          }
        });

        for (const [syncId, unsub] of this.playlistTrackUnsubs.entries()) {
          if (!seenSyncIds.has(syncId)) {
            unsub();
            this.playlistTrackUnsubs.delete(syncId);
            this.playlistMetaMap.delete(syncId);
            this.playlistTracksMap.delete(syncId);
          }
        }
      },
      () => {}
    );
    this.unsubscribers.push(unsubPlaylists);

    const eventsCol = this.sdk.collection(this.db, "users", uid, "listening_events");
    const unsubEvents = this.sdk.onSnapshot(
      eventsCol,
      async (snapshot) => {
        for (const docSnap of snapshot.docs) {
          const ev = docSnap.data();
          if (ev.syncId && ev.trackId) {
            await insertListeningEvent({
              syncId: String(ev.syncId),
              ownerId: uid,
              trackId: String(ev.trackId),
              genre: String(ev.genre || "Unknown"),
              playedAt: Number(ev.playedAt || Date.now()),
            });
          }
        }
        this.onSyncedDataChange?.("events");
      },
      () => {}
    );
    this.unsubscribers.push(unsubEvents);

    const prefDoc = this.sdk.doc(this.db, "users", uid, "preferences", "default");
    const unsubPref = this.sdk.onSnapshot(
      prefDoc,
      async (docSnap) => {
        if (docSnap.exists()) {
          const data = docSnap.data();
          if (typeof data.youtubeAutoplaySimilar === "boolean") {
            await setPref("youtubeAutoplaySimilar", data.youtubeAutoplaySimilar);
            this.onSyncedDataChange?.("preferences");
          }
        }
      },
      () => {}
    );
    this.unsubscribers.push(unsubPref);
  }

  async pushPlaylist(playlist, tracksMap) {
    if (!this.db || !this.currentUser || !this.profileReady) return;
    const uid = this.currentUser.uid;
    const syncId = playlist.syncId || playlist.id;
    const pRef = this.sdk.doc(this.db, "users", uid, "playlists", syncId);
    await this.sdk.setDoc(pRef, {
      syncId,
      name: String(playlist.name).slice(0, 60),
      createdAt: Math.floor(Number(playlist.createdAt || Date.now())),
    });

    const tracksCol = this.sdk.collection(this.db, "users", uid, "playlists", syncId, "tracks");
    const existingSnap = await this.sdk.getDocs(tracksCol);
    const desiredIds = new Set(playlist.trackIds || []);
    for (const existingDoc of existingSnap.docs) {
      if (!desiredIds.has(existingDoc.id)) {
        await this.sdk.deleteDoc(existingDoc.ref);
      }
    }

    const trackIds = playlist.trackIds || [];
    for (let i = 0; i < trackIds.length; i++) {
      const trackId = trackIds[i];
      const track = tracksMap.get(trackId) || getDemoTrackById(trackId);
      const tRef = this.sdk.doc(this.db, "users", uid, "playlists", syncId, "tracks", trackId);
      await this.sdk.setDoc(tRef, {
        trackId,
        position: Math.floor(i),
        title: String(track?.title || "Untitled"),
        artist: String(track?.artist || "Unknown artist"),
        genre: String(track?.genre || "Unknown"),
        durationMs: Math.floor(Number(track?.durationMs || 0)),
        streamUrl: String(track?.streamUrl || ""),
        artworkUrl: String(track?.artworkUrl || ""),
        source: String(track?.source || "DEMO"),
        downloadUrl: String(track?.downloadUrl || ""),
        downloadAllowed: Boolean(track?.downloadAllowed),
        licenseName: String(track?.licenseName || ""),
        licenseUrl: String(track?.licenseUrl || ""),
        sourceUrl: String(track?.sourceUrl || ""),
      });
    }
  }

  async deletePlaylist(syncId) {
    if (!this.db || !this.currentUser || !this.profileReady || !syncId) return;
    const uid = this.currentUser.uid;
    const tracksCol = this.sdk.collection(this.db, "users", uid, "playlists", syncId, "tracks");
    const snap = await this.sdk.getDocs(tracksCol);
    for (const docSnap of snap.docs) {
      await this.sdk.deleteDoc(docSnap.ref);
    }
    await this.sdk.deleteDoc(this.sdk.doc(this.db, "users", uid, "playlists", syncId));
  }

  async pushListeningEvent(event) {
    if (!this.db || !this.currentUser || !this.profileReady) return;
    const uid = this.currentUser.uid;
    const eRef = this.sdk.doc(this.db, "users", uid, "listening_events", event.syncId);
    await this.sdk.setDoc(eRef, {
      syncId: String(event.syncId),
      trackId: String(event.trackId),
      genre: String(event.genre || "Unknown"),
      playedAt: Math.floor(Number(event.playedAt || Date.now())),
    });
  }

  async pushPreference(youtubeAutoplaySimilar) {
    if (!this.db || !this.currentUser || !this.profileReady) return;
    const uid = this.currentUser.uid;
    const prefRef = this.sdk.doc(this.db, "users", uid, "preferences", "default");
    await this.sdk.setDoc(prefRef, {
      youtubeAutoplaySimilar: Boolean(youtubeAutoplaySimilar),
      updatedAt: Math.floor(Date.now()),
    });
  }

  async checkGuestImportAvailable() {
    if (!this.currentUser) return false;
    return hasGuestData();
  }

  async importGuestDataToCurrentAccount() {
    if (!this.currentUser) throw new Error("Sign in first to import guest data.");
    const uid = this.currentUser.uid;
    const guestPlaylists = await getPlaylistsByOwner(GUEST_OWNER_ID);
    const guestEvents = await getEventsByOwner(GUEST_OWNER_ID);
    const cachedMap = await getAllCachedTracksMap();
    const importedMap = await getAllImportedTracksMap();
    const tracksMap = new Map([...cachedMap, ...importedMap]);

    let importedCount = 0;
    for (const pl of guestPlaylists) {
      const targetSyncId = `guest-import-${pl.syncId || pl.id}`;
      const existing = await getPlaylistById(`${uid}:${targetSyncId}`);
      const mergedTracks = existing
        ? Array.from(new Set([...(existing.trackIds || []), ...(pl.trackIds || [])]))
        : [...(pl.trackIds || [])];
      const saved = await upsertSyncedPlaylist(
        uid,
        targetSyncId,
        pl.name,
        pl.createdAt || Date.now(),
        mergedTracks
      );
      await this.pushPlaylist(saved, tracksMap);
      importedCount++;
    }

    for (const ev of guestEvents) {
      const importedEvent = {
        syncId: `guest-import-${ev.syncId}`,
        ownerId: uid,
        trackId: ev.trackId,
        genre: ev.genre,
        playedAt: ev.playedAt,
      };
      await insertListeningEvent(importedEvent);
      await this.pushListeningEvent(importedEvent);
    }

    return { playlistsImported: importedCount, eventsImported: guestEvents.length };
  }
}

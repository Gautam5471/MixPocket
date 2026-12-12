import { loadWebConfig } from "./configLoader.js";
import {
  DEMO_TRACKS,
  getDemoTrackById,
  getFallbackCoverForId,
  searchDemoTracks,
} from "./catalog.js";
import {
  GUEST_OWNER_ID,
  deleteImportedTrackById,
  deletePlaylistById,
  getAllCachedTracksMap,
  getAllImportedTracksMap,
  getEventsByOwner,
  getImportedTracksByOwner,
  getPlaylistsByOwner,
  getPref,
  insertListeningEvent,
  putPlaylist,
  setPref,
  upsertCachedTrack,
} from "./db.js";
import { recommendTracks } from "./recommendations.js";
import { searchJamendoTracks } from "./jamendo.js";
import {
  buildRecommendationQueries,
  filterDifferentSongs,
  rankUpNextSuggestions,
  searchYouTubeMusic,
} from "./youtube.js";
import { importLocalAudioFile } from "./importer.js";
import { DownloadManagerWeb } from "./downloads.js";
import { AudioPlayerController } from "./player.js";
import { YouTubeEmbedController } from "./youtubePlayer.js";
import { FirebaseAccountService } from "./firebase.js";

const NAV_ITEMS = [
  { id: "home", label: "Home", icon: "⌂" },
  { id: "search", label: "Search", icon: "⌕" },
  { id: "library", label: "Library", icon: "▤" },
  { id: "downloads", label: "Downloads", icon: "↓" },
];

function escapeHtml(str) {
  return String(str ?? "")
    .replace(/&/g, "&amp;")
    .replace(/</g, "&lt;")
    .replace(/>/g, "&gt;")
    .replace(/"/g, "&quot;")
    .replace(/'/g, "&#39;");
}

function formatDuration(ms) {
  if (!ms || ms <= 0) return "0:00";
  const totalSec = Math.floor(ms / 1000);
  const mins = Math.floor(totalSec / 60);
  const secs = totalSec % 60;
  return `${mins}:${String(secs).padStart(2, "0")}`;
}

function showToast(message) {
  const el = document.getElementById("toast");
  if (!el) return;
  el.textContent = message;
  el.hidden = false;
  clearTimeout(showToast._timer);
  showToast._timer = setTimeout(() => {
    el.hidden = true;
  }, 3200);
}

class MixPocketApp {
  constructor() {
    this.config = null;
    this.route = "home";
    this.selectedPlaylistId = null;

    this.accountState = {
      configured: false,
      initialized: false,
      user: null,
      profileReady: false,
      profileError: "",
    };
    this.accountMode = "login"; // login | signup | forgot

    this.playlists = [];
    this.events = [];
    this.importedTracks = [];
    this.cachedTracksMap = new Map();
    this.importedTracksMap = new Map();

    // Search state
    this.searchSource = "demo";
    this.searchQuery = "";
    this.searchLoading = false;
    this.searchError = "";
    this.searchQuotaError = false;
    this.jamendoResults = [];
    this.jamendoHasMore = false;
    this.jamendoOffset = 0;
    this.ytResults = [];
    this.ytCache = new Map();
    this.ytAbortController = null;
    this.jamendoAbortController = null;
    this.ytDebounceTimer = null;
    this.jamendoDebounceTimer = null;

    // YouTube Player state
    this.ytCurrentVideo = null;
    this.ytBaseQueue = [];
    this.ytHistory = [];
    this.ytNextHistory = [];
    this.ytUpNext = [];
    this.ytAutoplaySimilar = true;
    this.ytLoading = false;
    this.ytError = "";
    this.ytAutoplayBlocked = false;
    this.ytSuggestionCache = new Map();
    this.ytRecentIds = [];
    this.ytEmbedController = null;

    // Controllers
    this.downloadManager = new DownloadManagerWeb({
      onChange: () => this.render(),
    });
    this.audioPlayer = null;
    this.firebaseService = null;
    this.playerState = {
      currentTrack: null,
      queue: [],
      currentIndex: -1,
      isPlaying: false,
      isBuffering: false,
      positionMs: 0,
      durationMs: 0,
      error: null,
    };
    this.online = navigator.onLine;
  }

  async start() {
    this.config = await loadWebConfig();
    this.ytAutoplaySimilar = await getPref("youtubeAutoplaySimilar", true);

    if (this.config.youtubeApiKey) {
      this.searchSource = "youtube";
    } else if (this.config.jamendoClientId) {
      this.searchSource = "jamendo";
    } else {
      this.searchSource = "demo";
    }

    this.audioPlayer = new AudioPlayerController({
      getOwnerId: () => this.getActiveOwnerId(),
      getJamendoClientId: () => this.config?.jamendoClientId || "",
      onStateChange: (state) => {
        this.playerState = state;
        this.renderMiniPlayer();
        if (this.route === "now-playing" || this.route === "home" || this.route === "search") {
          this.updateAudioUiOnly();
        }
      },
      onQualifyingListen: async (track) => {
        await this.recordQualifyingListen(track);
      },
    });

    this.ytEmbedController = new YouTubeEmbedController({
      onLoadingChange: (loading) => {
        this.ytLoading = loading;
        if (this.route === "youtube-player") this.updateYouTubeOverlay();
      },
      onError: (msg) => {
        this.ytError = msg;
        this.ytLoading = false;
        if (this.route === "youtube-player") this.renderMainView();
      },
      onAutoplayBlocked: (blocked) => {
        this.ytAutoplayBlocked = blocked;
        if (this.route === "youtube-player") this.updateYouTubeOverlay();
      },
      onEnded: () => {
        this.handleYouTubeEnded();
      },
    });

    this.firebaseService = new FirebaseAccountService({
      config: this.config,
      onAuthStateChange: async (state) => {
        const prevUid = this.accountState.user?.uid || GUEST_OWNER_ID;
        const nextUid = state.user?.uid || GUEST_OWNER_ID;
        this.accountState = state;
        if (prevUid !== nextUid) {
          this.audioPlayer.stopAndClearQueue();
          this.downloadManager.clearMemory();
        }
        await this.reloadOwnerData();
        if (state.user && (await this.firebaseService.checkGuestImportAvailable())) {
          const promptedKey = `guestImportPrompted_${state.user.uid}`;
          const alreadyPrompted = await getPref(promptedKey, false);
          if (!alreadyPrompted) {
            await setPref(promptedKey, true);
            this.openGuestImportModal();
          }
        }
        this.render();
      },
      onSyncedDataChange: async () => {
        await this.reloadOwnerData();
        this.render();
      },
    });

    window.addEventListener("online", () => {
      this.online = true;
      this.renderNetworkPill();
    });
    window.addEventListener("offline", () => {
      this.online = false;
      this.renderNetworkPill();
    });

    this.bindChromeButtons();
    await this.reloadOwnerData();
    this.firebaseService.init();
    this.registerServiceWorker();
    this.render();
  }

  registerServiceWorker() {
    if ("serviceWorker" in navigator && (location.protocol === "https:" || location.hostname === "localhost" || location.hostname === "127.0.0.1")) {
      navigator.serviceWorker.register("./sw.js").catch(() => {});
    }
  }

  getActiveOwnerId() {
    return this.accountState.user?.uid || GUEST_OWNER_ID;
  }

  async reloadOwnerData() {
    const ownerId = this.getActiveOwnerId();
    this.playlists = await getPlaylistsByOwner(ownerId);
    this.events = await getEventsByOwner(ownerId);
    this.importedTracks = await getImportedTracksByOwner(ownerId);
    this.cachedTracksMap = await getAllCachedTracksMap();
    this.importedTracksMap = await getAllImportedTracksMap();
    await this.downloadManager.loadForOwner(ownerId);
  }

  getAllKnownTracksMap() {
    const map = new Map();
    for (const t of DEMO_TRACKS) map.set(t.id, t);
    for (const [k, v] of this.cachedTracksMap) map.set(k, v);
    for (const [k, v] of this.importedTracksMap) map.set(k, v);
    for (const t of this.jamendoResults) map.set(t.id, t);
    return map;
  }

  resolveTrackById(id) {
    return (
      getDemoTrackById(id) ||
      this.importedTracksMap.get(id) ||
      this.cachedTracksMap.get(id) ||
      this.jamendoResults.find((t) => t.id === id) ||
      null
    );
  }

  async recordQualifyingListen(track) {
    if (!track) return;
    const ownerId = this.getActiveOwnerId();
    const ev = {
      syncId: `ev_${Date.now()}_${Math.random().toString(36).slice(2, 8)}`,
      ownerId,
      trackId: track.id,
      genre: track.genre || "Unknown",
      playedAt: Date.now(),
    };
    await insertListeningEvent(ev);
    this.events = await getEventsByOwner(ownerId);
    try {
      await this.firebaseService?.pushListeningEvent(ev);
    } catch {
      // queued/offline safe
    }
    if (this.route === "home") this.renderMainView();
  }

  bindChromeButtons() {
    const navToAccount = () => this.navigate("account");
    const navToCredits = () => this.navigate("credits");
    document.getElementById("sidebar-account-btn")?.addEventListener("click", navToAccount);
    document.getElementById("header-account-btn")?.addEventListener("click", navToAccount);
    document.getElementById("sidebar-credits-btn")?.addEventListener("click", navToCredits);
    document.getElementById("header-credits-btn")?.addEventListener("click", navToCredits);
  }

  navigate(route, opts = {}) {
    if (route !== "youtube-player" && this.route === "youtube-player") {
      this.ytEmbedController?.destroy();
    }
    this.route = route;
    if (opts.playlistId) {
      this.selectedPlaylistId = opts.playlistId;
    }
    this.render();
    document.getElementById("main-view")?.scrollTo?.(0, 0);
  }

  render() {
    this.renderNav();
    this.renderNetworkPill();
    this.renderMainView();
    this.renderMiniPlayer();
  }

  renderNetworkPill() {
    const pill = document.getElementById("offline-pill");
    if (!pill) return;
    pill.hidden = this.online;
  }

  renderNav() {
    const activeNav = this.route === "playlist" ? "library" : this.route;
    const desktopNav = document.getElementById("desktop-nav");
    const mobileNav = document.getElementById("mobile-nav");

    const buildNavHtml = () =>
      NAV_ITEMS.map(
        (item) => `
      <button type="button" class="nav-item ${activeNav === item.id ? "active" : ""}" data-nav="${item.id}" aria-label="${item.label}" aria-current="${activeNav === item.id ? "page" : "false"}">
        <span class="nav-icon" aria-hidden="true">${item.icon}</span>
        <span>${item.label}</span>
      </button>
    `
      ).join("");

    if (desktopNav) {
      desktopNav.innerHTML = buildNavHtml();
      desktopNav.querySelectorAll("[data-nav]").forEach((btn) => {
        btn.addEventListener("click", () => this.navigate(btn.dataset.nav));
      });
    }
    if (mobileNav) {
      mobileNav.innerHTML = buildNavHtml();
      mobileNav.querySelectorAll("[data-nav]").forEach((btn) => {
        btn.addEventListener("click", () => this.navigate(btn.dataset.nav));
      });
    }

    const acctLabel = this.accountState.user
      ? this.accountState.user.displayName || "Account"
      : "Account (Guest)";
    const sbAcct = document.getElementById("sidebar-account-btn");
    if (sbAcct) sbAcct.textContent = acctLabel;
  }

  renderMiniPlayer() {
    const el = document.getElementById("mini-player");
    if (!el) return;
    const track = this.playerState.currentTrack;
    if (!track || this.route === "now-playing" || this.route === "youtube-player") {
      el.hidden = true;
      return;
    }

    el.hidden = false;
    const art = track.artworkUrl || getFallbackCoverForId(track.id);
    const pct =
      this.playerState.durationMs > 0
        ? Math.min(100, (this.playerState.positionMs / this.playerState.durationMs) * 100)
        : 0;

    el.innerHTML = `
      <div class="mini-player-inner">
        <div class="mini-progress-bar"><div class="mini-progress-fill" style="width:${pct.toFixed(1)}%"></div></div>
        <button type="button" class="mini-track-btn" id="mini-open-btn" aria-label="Open Now Playing for ${escapeHtml(track.title)}">
          <img class="mini-art" src="${escapeHtml(art)}" alt="" />
          <div class="mini-meta">
            <div class="mini-title">${escapeHtml(track.title)}</div>
            <div class="mini-artist">${escapeHtml(track.artist)}</div>
          </div>
        </button>
        <button type="button" class="icon-btn" id="mini-play-btn" aria-label="${this.playerState.isPlaying ? "Pause" : "Play"}">
          ${this.playerState.isPlaying ? "❚❚" : "▶"}
        </button>
      </div>
    `;
    document.getElementById("mini-open-btn")?.addEventListener("click", () => this.navigate("now-playing"));
    document.getElementById("mini-play-btn")?.addEventListener("click", () => this.audioPlayer.togglePlayPause());
  }

  updateAudioUiOnly() {
    if (this.route !== "now-playing") return;
    const posEl = document.getElementById("np-pos");
    const durEl = document.getElementById("np-dur");
    const seekEl = document.getElementById("np-seek");
    const playBtn = document.getElementById("np-play-btn");
    if (posEl) posEl.textContent = formatDuration(this.playerState.positionMs);
    if (durEl) durEl.textContent = formatDuration(this.playerState.durationMs);
    if (seekEl && !seekEl.matches(":active")) {
      seekEl.max = String(Math.max(1, this.playerState.durationMs));
      seekEl.value = String(this.playerState.positionMs);
    }
    if (playBtn) {
      playBtn.textContent = this.playerState.isPlaying ? "❚❚" : "▶";
      playBtn.setAttribute("aria-label", this.playerState.isPlaying ? "Pause" : "Play");
    }
  }

  updateYouTubeOverlay() {
    const spinner = document.getElementById("yt-spinner");
    const autoplayBtn = document.getElementById("yt-autoplay-btn");
    if (spinner) spinner.hidden = !this.ytLoading;
    if (autoplayBtn) autoplayBtn.hidden = !this.ytAutoplayBlocked;
  }

  renderMainView() {
    const main = document.getElementById("main-view");
    if (!main) return;
    switch (this.route) {
      case "home":
        this.renderHome(main);
        break;
      case "search":
        this.renderSearch(main);
        break;
      case "library":
        this.renderLibrary(main);
        break;
      case "playlist":
        this.renderPlaylistDetail(main);
        break;
      case "downloads":
        this.renderDownloads(main);
        break;
      case "now-playing":
        this.renderNowPlaying(main);
        break;
      case "youtube-player":
        this.renderYouTubePlayer(main);
        break;
      case "account":
        this.renderAccount(main);
        break;
      case "credits":
        this.renderCredits(main);
        break;
      default:
        this.renderHome(main);
    }
  }

  renderTrackCard(track, queue, opts = {}) {
    const art = track.artworkUrl || getFallbackCoverForId(track.id);
    const dlState = this.downloadManager.getState(track.id);
    const isPlaying = this.playerState.currentTrack?.id === track.id;
    const isEligibleDownload = track.source === "JAMENDO" && track.downloadAllowed && track.downloadUrl;

    let dlBadge = "";
    if (track.source === "JAMENDO") {
      if (dlState?.status === "COMPLETED") dlBadge = `<span class="badge badge-accent">Downloaded</span>`;
      else if (dlState?.status === "DOWNLOADING" || dlState?.status === "QUEUED")
        dlBadge = `<span class="badge">${dlState.progress || 0}%</span>`;
      else if (!track.downloadAllowed) dlBadge = `<span class="badge">Streaming only</span>`;
    } else if (track.source === "LOCAL") {
      dlBadge = `<span class="badge badge-accent">Offline audio</span>`;
    }

    return `
      <article class="track-card ${isPlaying ? "active-track" : ""}" data-track-id="${escapeHtml(track.id)}">
        <button type="button" class="track-card-main" data-play-track="${escapeHtml(track.id)}" aria-label="Play ${escapeHtml(track.title)} by ${escapeHtml(track.artist)}">
          <img class="track-art" src="${escapeHtml(art)}" alt="" loading="lazy" />
          <div class="track-info">
            <div class="track-title">${escapeHtml(track.title)}</div>
            <div class="track-sub">${escapeHtml(track.artist)} · ${escapeHtml(track.genre || track.source)}</div>
            <div class="track-badges">
              <span class="badge">${formatDuration(track.durationMs)}</span>
              ${dlBadge}
            </div>
          </div>
        </button>
        <div class="track-actions">
          ${
            isEligibleDownload && (!dlState || dlState.status === "FAILED")
              ? `<button type="button" class="icon-btn" data-dl-track="${escapeHtml(track.id)}" aria-label="Download ${escapeHtml(track.title)}">↓</button>`
              : ""
          }
          <button type="button" class="icon-btn" data-add-pl="${escapeHtml(track.id)}" aria-label="Add ${escapeHtml(track.title)} to playlist">+</button>
          ${
            opts.extraRemoveLocal
              ? `<button type="button" class="icon-btn" data-remove-local="${escapeHtml(track.id)}" aria-label="Remove imported file">✕</button>`
              : ""
          }
        </div>
      </article>
    `;
  }

  bindTrackListEvents(container, queue) {
    container.querySelectorAll("[data-play-track]").forEach((btn) => {
      btn.addEventListener("click", async () => {
        const id = btn.dataset.playTrack;
        const track = queue.find((t) => t.id === id) || this.resolveTrackById(id);
        if (!track) return;
        this.ytEmbedController?.destroy();
        if (track.source === "JAMENDO") {
          await upsertCachedTrack(track);
        }
        await this.audioPlayer.playTrack(track, queue);
      });
    });

    container.querySelectorAll("[data-dl-track]").forEach((btn) => {
      btn.addEventListener("click", async () => {
        const id = btn.dataset.dlTrack;
        const track = queue.find((t) => t.id === id) || this.resolveTrackById(id);
        if (!track) return;
        await upsertCachedTrack(track);
        await this.downloadManager.enqueue(this.getActiveOwnerId(), track);
        showToast(`Downloading "${track.title}"`);
      });
    });

    container.querySelectorAll("[data-add-pl]").forEach((btn) => {
      btn.addEventListener("click", () => {
        const id = btn.dataset.addPl;
        const track = queue.find((t) => t.id === id) || this.resolveTrackById(id);
        if (track) this.openAddToPlaylistModal(track);
      });
    });

    container.querySelectorAll("[data-remove-local]").forEach((btn) => {
      btn.addEventListener("click", async () => {
        await deleteImportedTrackById(btn.dataset.removeLocal);
        await this.reloadOwnerData();
        this.renderMainView();
        showToast("Removed imported track");
      });
    });
  }

  renderHome(main) {
    const allCatalog = [
      ...DEMO_TRACKS,
      ...Array.from(this.cachedTracksMap.values()),
      ...this.importedTracks,
    ];
    const { tracks: recommended, reason: recReason } = recommendTracks(allCatalog, this.events, 6);
    const recentlyPlayedIds = [];
    const seen = new Set();
    for (const ev of [...this.events].sort((a, b) => b.playedAt - a.playedAt)) {
      if (!seen.has(ev.trackId)) {
        seen.add(ev.trackId);
        const t = this.resolveTrackById(ev.trackId);
        if (t) recentlyPlayedIds.push(t);
      }
      if (recentlyPlayedIds.length >= 5) break;
    }

    main.innerHTML = `
      <div class="page-stack">
        <section class="hero-card">
          <div>
            <p class="eyebrow">MixPocket Web</p>
            <h1 class="page-title">${this.accountState.user ? `Welcome, ${escapeHtml(this.accountState.user.displayName)}` : "Listen anywhere"}</h1>
            <p class="muted">Play the built-in catalog offline, stream Jamendo &amp; YouTube, and sync playlists with your Firebase account.</p>
          </div>
          <div class="hero-actions">
            <button type="button" class="btn btn-primary" id="home-explore-btn">Search Music</button>
            <button type="button" class="btn btn-outline" id="home-library-btn">Open Library</button>
          </div>
        </section>

        ${
          recentlyPlayedIds.length
            ? `
          <section class="section-block">
            <h2 class="section-title">Recently played</h2>
            <div class="track-grid" id="home-recent-list">
              ${recentlyPlayedIds.map((t) => this.renderTrackCard(t, recentlyPlayedIds)).join("")}
            </div>
          </section>`
            : ""
        }

        <section class="section-block">
          <div class="section-header-row">
            <h2 class="section-title">Recommended for you</h2>
            <span class="muted small">${escapeHtml(recReason)}</span>
          </div>
          <div class="track-grid" id="home-rec-list">
            ${recommended.map((t) => this.renderTrackCard(t, recommended)).join("")}
          </div>
        </section>

        <section class="section-block">
          <h2 class="section-title">Demo catalog</h2>
          <div class="track-grid" id="home-demo-list">
            ${DEMO_TRACKS.map((t) => this.renderTrackCard(t, DEMO_TRACKS)).join("")}
          </div>
        </section>
      </div>
    `;

    document.getElementById("home-explore-btn")?.addEventListener("click", () => this.navigate("search"));
    document.getElementById("home-library-btn")?.addEventListener("click", () => this.navigate("library"));
    if (recentlyPlayedIds.length) {
      this.bindTrackListEvents(document.getElementById("home-recent-list"), recentlyPlayedIds);
    }
    this.bindTrackListEvents(document.getElementById("home-rec-list"), recommended);
    this.bindTrackListEvents(document.getElementById("home-demo-list"), DEMO_TRACKS);
  }

  renderSearch(main) {
    const demoMatches = searchDemoTracks(this.searchQuery);
    main.innerHTML = `
      <div class="page-stack">
        <div class="page-header">
          <h1 class="page-title">Search</h1>
        </div>

        <div class="segmented-tabs" role="tablist" aria-label="Search source">
          <button type="button" role="tab" aria-selected="${this.searchSource === "youtube"}" class="seg-tab ${this.searchSource === "youtube" ? "active" : ""}" data-source="youtube">YouTube</button>
          <button type="button" role="tab" aria-selected="${this.searchSource === "jamendo"}" class="seg-tab ${this.searchSource === "jamendo" ? "active" : ""}" data-source="jamendo">Jamendo</button>
          <button type="button" role="tab" aria-selected="${this.searchSource === "demo"}" class="seg-tab ${this.searchSource === "demo" ? "active" : ""}" data-source="demo">Demo catalog</button>
        </div>

        <form class="search-form" id="search-form">
          <label class="sr-only" for="search-input">Search songs, artists, or genres</label>
          <input
            id="search-input"
            class="text-input search-input"
            type="search"
            value="${escapeHtml(this.searchQuery)}"
            placeholder="${
              this.searchSource === "youtube"
                ? "Search YouTube music (auto-searches after 3 chars)…"
                : this.searchSource === "jamendo"
                ? "Search Jamendo tracks or artists…"
                : "Filter demo catalog by title, artist, or genre…"
            }"
            autocomplete="off"
          />
          ${
            this.searchQuery
              ? `<button type="button" class="btn btn-outline" id="search-clear-btn">Clear</button>`
              : ""
          }
        </form>

        <div id="search-results-area">
          ${this.renderSearchResultsHtml(demoMatches)}
        </div>
      </div>
    `;

    main.querySelectorAll("[data-source]").forEach((btn) => {
      btn.addEventListener("click", () => {
        this.searchSource = btn.dataset.source;
        this.searchError = "";
        this.searchQuotaError = false;
        this.renderMainView();
        if (this.searchQuery.trim().length >= 3) {
          this.triggerSearch(true);
        }
      });
    });

    const input = document.getElementById("search-input");
    input?.addEventListener("input", (e) => {
      this.searchQuery = e.target.value;
      this.onSearchQueryChanged();
    });
    document.getElementById("search-form")?.addEventListener("submit", (e) => {
      e.preventDefault();
      this.triggerSearch(true);
    });
    document.getElementById("search-clear-btn")?.addEventListener("click", () => {
      this.searchQuery = "";
      this.ytResults = [];
      this.jamendoResults = [];
      this.searchError = "";
      this.searchQuotaError = false;
      this.renderMainView();
      document.getElementById("search-input")?.focus();
    });

    this.bindSearchResultsEvents(demoMatches);
  }

  onSearchQueryChanged() {
    clearTimeout(this.ytDebounceTimer);
    clearTimeout(this.jamendoDebounceTimer);

    const q = this.searchQuery.trim();
    if (!q) {
      this.ytResults = [];
      this.jamendoResults = [];
      this.searchError = "";
      this.searchLoading = false;
      this.refreshSearchResultsOnly();
      return;
    }

    if (this.searchSource === "demo") {
      this.refreshSearchResultsOnly();
      return;
    }

    if (this.searchSource === "youtube") {
      if (q.length < 3) {
        this.ytResults = [];
        this.searchError = "";
        this.searchLoading = false;
        this.refreshSearchResultsOnly();
        return;
      }
      this.ytDebounceTimer = setTimeout(() => {
        this.executeYouTubeSearch(q);
      }, 600);
      return;
    }

    if (this.searchSource === "jamendo") {
      if (q.length < 2) return;
      this.jamendoDebounceTimer = setTimeout(() => {
        this.executeJamendoSearch(q, false);
      }, 400);
    }
  }

  triggerSearch(immediate = false) {
    const q = this.searchQuery.trim();
    if (!q) return;
    if (this.searchSource === "youtube" && q.length >= 3) {
      if (immediate) clearTimeout(this.ytDebounceTimer);
      this.executeYouTubeSearch(q);
    } else if (this.searchSource === "jamendo") {
      if (immediate) clearTimeout(this.jamendoDebounceTimer);
      this.executeJamendoSearch(q, false);
    } else {
      this.refreshSearchResultsOnly();
    }
  }

  async executeYouTubeSearch(query) {
    const apiKey = this.config?.youtubeApiKey;
    if (!apiKey) return;

    const normalized = query.toLowerCase();
    if (this.ytCache.has(normalized)) {
      this.ytResults = this.ytCache.get(normalized);
      this.searchError = "";
      this.searchQuotaError = false;
      this.searchLoading = false;
      this.refreshSearchResultsOnly();
      return;
    }

    this.ytAbortController?.abort();
    this.ytAbortController = new AbortController();
    this.searchLoading = true;
    this.searchError = "";
    this.searchQuotaError = false;
    this.refreshSearchResultsOnly();

    try {
      const results = await searchYouTubeMusic(apiKey, query, this.ytAbortController.signal);
      this.ytCache.set(normalized, results);
      this.ytResults = results;
      this.searchLoading = false;
      this.refreshSearchResultsOnly();
    } catch (err) {
      if (err.name === "AbortError") return;
      this.searchLoading = false;
      this.searchQuotaError = Boolean(err.isQuota);
      this.searchError = err.message || "YouTube search failed.";
      this.refreshSearchResultsOnly();
    }
  }

  async executeJamendoSearch(query, append = false) {
    const clientId = this.config?.jamendoClientId;
    if (!clientId) return;

    this.jamendoAbortController?.abort();
    this.jamendoAbortController = new AbortController();
    this.searchLoading = true;
    this.searchError = "";
    this.refreshSearchResultsOnly();

    try {
      const offset = append ? this.jamendoOffset : 0;
      const { tracks, hasMore } = await searchJamendoTracks(
        clientId,
        query,
        offset,
        this.jamendoAbortController.signal
      );
      this.jamendoResults = append ? [...this.jamendoResults, ...tracks] : tracks;
      this.jamendoOffset = offset + tracks.length;
      this.jamendoHasMore = hasMore;
      this.searchLoading = false;
      this.refreshSearchResultsOnly();
    } catch (err) {
      if (err.name === "AbortError") return;
      this.searchLoading = false;
      this.searchError = err.message || "Jamendo search failed.";
      this.refreshSearchResultsOnly();
    }
  }

  refreshSearchResultsOnly() {
    const area = document.getElementById("search-results-area");
    if (!area) return;
    const demoMatches = searchDemoTracks(this.searchQuery);
    area.innerHTML = this.renderSearchResultsHtml(demoMatches);
    this.bindSearchResultsEvents(demoMatches);
  }

  renderSearchResultsHtml(demoMatches) {
    if (this.searchSource === "demo") {
      if (!demoMatches.length) {
        return `<div class="empty-card"><p>No demo tracks match “${escapeHtml(this.searchQuery)}”.</p></div>`;
      }
      return `<div class="track-grid">${demoMatches.map((t) => this.renderTrackCard(t, demoMatches)).join("")}</div>`;
    }

    if (this.searchSource === "youtube") {
      if (!this.config?.youtubeApiKey) {
        return `
          <div class="empty-card">
            <h3>YouTube API key not configured</h3>
            <p class="muted">Add a browser-restricted <code>youtubeApiKey</code> in <code>web/config.js</code> (restricted to YouTube Data API v3 and <code>http://localhost:4173/*</code>) to enable YouTube search. Jamendo and Demo catalog remain ready to use.</p>
          </div>
        `;
      }
      if (!this.online) {
        return `<div class="empty-card"><p>You are offline. Switch to Demo catalog or Downloads to play saved audio.</p></div>`;
      }
      if (this.searchLoading) {
        return `<div class="empty-card"><div class="spinner"></div><p class="muted">Searching YouTube music…</p></div>`;
      }
      if (this.searchError) {
        return `
          <div class="empty-card">
            <p class="error-text">${escapeHtml(this.searchError)}</p>
            <button type="button" class="btn btn-outline" id="search-retry-btn">Retry</button>
          </div>
        `;
      }
      if (!this.searchQuery.trim() || this.searchQuery.trim().length < 3) {
        return `<div class="empty-card"><p class="muted">Type at least 3 characters to search embeddable YouTube music.</p></div>`;
      }
      if (!this.ytResults.length) {
        return `<div class="empty-card"><p>No embeddable music videos matched “${escapeHtml(this.searchQuery)}”.</p></div>`;
      }
      return `
        <p class="muted small">YouTube music results · Embeddable videos (Shorts/reels filtered where metadata indicates)</p>
        <div class="track-grid">
          ${this.ytResults
            .map(
              (v) => `
            <article class="track-card">
              <button type="button" class="track-card-main" data-yt-play="${escapeHtml(v.videoId)}" aria-label="Watch ${escapeHtml(v.title)}">
                <img class="track-art yt-thumb" src="${escapeHtml(v.thumbnailUrl)}" alt="" loading="lazy" />
                <div class="track-info">
                  <div class="track-title">${escapeHtml(v.title)}</div>
                  <div class="track-sub">${escapeHtml(v.channelTitle)}</div>
                  <div class="track-badges">
                    <span class="badge">YouTube</span>
                    ${v.durationMs ? `<span class="badge">${formatDuration(v.durationMs)}</span>` : ""}
                  </div>
                </div>
              </button>
            </article>
          `
            )
            .join("")}
        </div>
      `;
    }

    // Jamendo
    if (!this.config?.jamendoClientId) {
      return `
        <div class="empty-card">
          <h3>Jamendo client ID not configured</h3>
          <p class="muted">Add <code>jamendoClientId</code> to <code>web/config.js</code> to search and stream Jamendo tracks.</p>
        </div>
      `;
    }
    if (!this.online) {
      return `<div class="empty-card"><p>You are offline. Check Downloads or Demo catalog for offline listening.</p></div>`;
    }
    if (this.searchLoading && !this.jamendoResults.length) {
      return `<div class="empty-card"><div class="spinner"></div><p class="muted">Searching Jamendo…</p></div>`;
    }
    if (this.searchError) {
      return `
        <div class="empty-card">
          <p class="error-text">${escapeHtml(this.searchError)}</p>
          <button type="button" class="btn btn-outline" id="search-retry-btn">Retry</button>
        </div>
      `;
    }
    if (!this.searchQuery.trim()) {
      return `<div class="empty-card"><p class="muted">Search Jamendo for Creative Commons &amp; independent tracks.</p></div>`;
    }
    if (!this.jamendoResults.length) {
      return `<div class="empty-card"><p>No Jamendo tracks matched “${escapeHtml(this.searchQuery)}”.</p></div>`;
    }
    return `
      <p class="muted small">Search Jamendo · Independent tracks licensed for streaming (download shown when permitted)</p>
      <div class="track-grid" id="jamendo-results-grid">
        ${this.jamendoResults.map((t) => this.renderTrackCard(t, this.jamendoResults)).join("")}
      </div>
      ${
        this.jamendoHasMore
          ? `<div class="center-row"><button type="button" class="btn btn-outline" id="jamendo-more-btn">${this.searchLoading ? "Loading…" : "Load more"}</button></div>`
          : ""
      }
    `;
  }

  bindSearchResultsEvents(demoMatches) {
    const area = document.getElementById("search-results-area");
    if (!area) return;

    if (this.searchSource === "demo") {
      this.bindTrackListEvents(area, demoMatches);
    } else if (this.searchSource === "jamendo") {
      this.bindTrackListEvents(area, this.jamendoResults);
      document.getElementById("jamendo-more-btn")?.addEventListener("click", () => {
        this.executeJamendoSearch(this.searchQuery.trim(), true);
      });
    } else if (this.searchSource === "youtube") {
      area.querySelectorAll("[data-yt-play]").forEach((btn) => {
        btn.addEventListener("click", () => {
          const video = this.ytResults.find((v) => v.videoId === btn.dataset.ytPlay);
          if (video) this.openYouTubeVideo(video, [...this.ytResults]);
        });
      });
    }

    document.getElementById("search-retry-btn")?.addEventListener("click", () => this.triggerSearch(true));
  }

  async openYouTubeVideo(video, baseQueue = null) {
    this.audioPlayer.pauseIfPlaying();
    if (baseQueue) {
      this.ytBaseQueue = baseQueue;
      this.ytHistory = [];
      this.ytNextHistory = [];
    }
    this.ytCurrentVideo = video;
    this.ytError = "";
    this.ytAutoplayBlocked = false;
    this.ytLoading = true;
    this.ytRecentIds = [video.videoId, ...this.ytRecentIds.filter((id) => id !== video.videoId)].slice(0, 12);

    this.navigate("youtube-player");
    this.refreshYouTubeUpNext(video);
  }

  async refreshYouTubeUpNext(video) {
    if (!video) return;
    const pool = [...this.ytBaseQueue];
    if (this.ytSuggestionCache.has(video.videoId)) {
      pool.push(...this.ytSuggestionCache.get(video.videoId));
    } else if (this.config?.youtubeApiKey) {
      const queries = buildRecommendationQueries(video);
      const fetched = [];
      for (const q of queries.slice(0, 2)) {
        try {
          const res = await searchYouTubeMusic(this.config.youtubeApiKey, q);
          fetched.push(...res);
        } catch {
          // fallback to existing pool
        }
      }
      this.ytSuggestionCache.set(video.videoId, fetched);
      pool.push(...fetched);
    }

    const recentObjs = this.ytRecentIds.map((id) => ({ videoId: id }));
    this.ytUpNext = rankUpNextSuggestions(video, pool, recentObjs, 8);
    if (this.route === "youtube-player") {
      this.renderYouTubeUpNextOnly();
    }
  }

  getNextYouTubeVideo() {
    if (this.ytNextHistory.length > 0) {
      return this.ytNextHistory[0];
    }
    if (this.ytAutoplaySimilar) {
      if (this.ytUpNext.length > 0) return this.ytUpNext[0];
    }
    const idx = this.ytBaseQueue.findIndex((v) => v.videoId === this.ytCurrentVideo?.videoId);
    const remaining = idx >= 0 ? this.ytBaseQueue.slice(idx + 1) : [];
    const recentObjs = this.ytRecentIds.map((id) => ({ videoId: id }));
    const filtered = filterDifferentSongs(this.ytCurrentVideo, remaining, recentObjs);
    return filtered[0] || null;
  }

  playNextYouTubeVideo() {
    if (!this.ytCurrentVideo) return;
    let next = null;
    if (this.ytNextHistory.length > 0) {
      next = this.ytNextHistory.shift();
    } else {
      next = this.getNextYouTubeVideo();
    }
    if (!next) {
      showToast("End of YouTube queue");
      return;
    }
    this.ytHistory.push(this.ytCurrentVideo);
    this.switchYouTubeVideo(next);
  }

  playPrevYouTubeVideo() {
    if (!this.ytHistory.length) return;
    const prev = this.ytHistory.pop();
    if (this.ytCurrentVideo) {
      this.ytNextHistory.unshift(this.ytCurrentVideo);
    }
    this.switchYouTubeVideo(prev);
  }

  switchYouTubeVideo(video) {
    this.ytCurrentVideo = video;
    this.ytError = "";
    this.ytAutoplayBlocked = false;
    this.ytLoading = true;
    this.ytRecentIds = [video.videoId, ...this.ytRecentIds.filter((id) => id !== video.videoId)].slice(0, 12);
    this.ytEmbedController.loadVideo(video.videoId);
    this.refreshYouTubeUpNext(video);
    this.renderMainView();
  }

  handleYouTubeEnded() {
    const next = this.getNextYouTubeVideo();
    if (!next) {
      this.ytLoading = false;
      this.updateYouTubeOverlay();
      return;
    }
    this.playNextYouTubeVideo();
  }

  renderYouTubePlayer(main) {
    const v = this.ytCurrentVideo;
    if (!v) {
      main.innerHTML = `<div class="empty-card"><p>Select a YouTube track from Search to watch here.</p><button type="button" class="btn btn-primary" id="yt-back-search">Go to Search</button></div>`;
      document.getElementById("yt-back-search")?.addEventListener("click", () => this.navigate("search"));
      return;
    }

    const canPrev = this.ytHistory.length > 0;
    const canNext = Boolean(this.getNextYouTubeVideo());

    main.innerHTML = `
      <div class="yt-player-layout">
        <div class="yt-primary-col">
          <div class="yt-top-bar">
            <button type="button" class="btn btn-outline btn-sm" id="yt-back-btn">← Search</button>
            <span class="badge badge-accent">Online video</span>
          </div>

          <div class="yt-frame-wrap">
            <div id="yt-iframe-host" class="yt-iframe-host"></div>
            <div id="yt-spinner" class="yt-overlay" ${this.ytLoading ? "" : "hidden"}>
              <div class="spinner"></div>
            </div>
            <div id="yt-autoplay-btn" class="yt-overlay" ${this.ytAutoplayBlocked ? "" : "hidden"}>
              <button type="button" class="btn btn-primary" id="yt-force-play">▶ Tap to Play</button>
            </div>
          </div>

          ${
            this.ytError
              ? `<div class="error-banner"><span>${escapeHtml(this.ytError)}</span><button type="button" class="btn btn-outline btn-sm" id="yt-retry-btn">Retry</button></div>`
              : ""
          }

          <div class="yt-meta-block">
            <h1 class="yt-title">${escapeHtml(v.title)}</h1>
            <p class="muted">${escapeHtml(v.channelTitle)}</p>
          </div>

          <div class="yt-controls-row">
            <button type="button" class="btn btn-outline" id="yt-prev-btn" ${canPrev ? "" : "disabled"}>⏮ Previous</button>
            <button type="button" class="btn btn-outline" id="yt-next-btn" ${canNext ? "" : "disabled"}>Next ⏭</button>
            <button type="button" class="btn btn-outline" id="yt-share-btn">Share</button>
          </div>
        </div>

        <aside class="yt-upnext-col">
          <div class="yt-upnext-header">
            <h2 class="section-title">Up next</h2>
            <label class="switch-label">
              <input type="checkbox" id="yt-autoplay-toggle" ${this.ytAutoplaySimilar ? "checked" : ""} />
              <span>Autoplay similar songs</span>
            </label>
          </div>
          <div id="yt-upnext-list" class="yt-upnext-list">
            ${this.renderYouTubeUpNextHtml()}
          </div>
        </aside>
      </div>
    `;

    const host = document.getElementById("yt-iframe-host");
    if (host) {
      this.ytEmbedController.mount(host, v.videoId);
    }

    document.getElementById("yt-back-btn")?.addEventListener("click", () => this.navigate("search"));
    document.getElementById("yt-prev-btn")?.addEventListener("click", () => this.playPrevYouTubeVideo());
    document.getElementById("yt-next-btn")?.addEventListener("click", () => this.playNextYouTubeVideo());
    document.getElementById("yt-force-play")?.addEventListener("click", () => this.ytEmbedController.playCurrent());
    document.getElementById("yt-retry-btn")?.addEventListener("click", () => this.switchYouTubeVideo(v));
    document.getElementById("yt-share-btn")?.addEventListener("click", async () => {
      const url = `https://www.youtube.com/watch?v=${v.videoId}`;
      if (navigator.share) {
        try {
          await navigator.share({ title: v.title, url });
          return;
        } catch {
          // fallback to clipboard
        }
      }
      try {
        await navigator.clipboard.writeText(url);
        showToast("YouTube link copied to clipboard");
      } catch {
        showToast(url);
      }
    });

    document.getElementById("yt-autoplay-toggle")?.addEventListener("change", async (e) => {
      this.ytAutoplaySimilar = e.target.checked;
      await setPref("youtubeAutoplaySimilar", this.ytAutoplaySimilar);
      try {
        await this.firebaseService?.pushPreference(this.ytAutoplaySimilar);
      } catch {
        // ignore
      }
      this.renderMainView();
    });

    this.bindYouTubeUpNextClicks();
  }

  renderYouTubeUpNextHtml() {
    if (!this.ytUpNext.length) {
      return `<div class="empty-card"><p class="muted">No similar songs found.</p></div>`;
    }
    return this.ytUpNext
      .map(
        (item) => `
      <button type="button" class="upnext-item" data-upnext-id="${escapeHtml(item.videoId)}">
        <img class="upnext-thumb" src="${escapeHtml(item.thumbnailUrl)}" alt="" />
        <div class="upnext-meta">
          <div class="track-title">${escapeHtml(item.title)}</div>
          <div class="track-sub">${escapeHtml(item.channelTitle)}</div>
        </div>
      </button>
    `
      )
      .join("");
  }

  renderYouTubeUpNextOnly() {
    const list = document.getElementById("yt-upnext-list");
    if (!list) return;
    list.innerHTML = this.renderYouTubeUpNextHtml();
    this.bindYouTubeUpNextClicks();
    const nextBtn = document.getElementById("yt-next-btn");
    if (nextBtn) nextBtn.disabled = !this.getNextYouTubeVideo();
  }

  bindYouTubeUpNextClicks() {
    document.querySelectorAll("[data-upnext-id]").forEach((btn) => {
      btn.addEventListener("click", () => {
        const next = this.ytUpNext.find((x) => x.videoId === btn.dataset.upnextId);
        if (next && this.ytCurrentVideo) {
          this.ytHistory.push(this.ytCurrentVideo);
          this.ytNextHistory = [];
          this.switchYouTubeVideo(next);
        }
      });
    });
  }

  renderLibrary(main) {
    const hasContent = this.playlists.length > 0 || this.importedTracks.length > 0;
    main.innerHTML = `
      <div class="page-stack">
        <div class="page-header">
          <h1 class="page-title">Library</h1>
        </div>

        <div class="library-actions-row">
          <button type="button" class="btn btn-primary" id="lib-create-pl-btn">Create playlist</button>
          <button type="button" class="btn btn-outline" id="lib-import-btn">Import audio</button>
          <input type="file" id="lib-import-input" accept=".mp3,.m4a,audio/mpeg,audio/mp4" multiple hidden />
        </div>

        ${
          !hasContent
            ? `
          <div class="empty-card">
            <h3>Your library is empty</h3>
            <p class="muted">Create a playlist or import MP3/M4A audio from your device.</p>
          </div>`
            : ""
        }

        ${
          this.playlists.length
            ? `
          <section class="section-block">
            <h2 class="section-title">Playlists</h2>
            <div class="playlist-grid">
              ${this.playlists
                .map(
                  (pl) => `
                <button type="button" class="playlist-card" data-open-pl="${escapeHtml(pl.id)}">
                  <div class="playlist-icon" aria-hidden="true">♫</div>
                  <div class="playlist-meta">
                    <div class="track-title">${escapeHtml(pl.name)}</div>
                    <div class="track-sub">${(pl.trackIds || []).length} tracks</div>
                  </div>
                </button>
              `
                )
                .join("")}
            </div>
          </section>`
            : ""
        }

        ${
          this.importedTracks.length
            ? `
          <section class="section-block">
            <h2 class="section-title">Imported audio</h2>
            <div class="track-grid" id="lib-imported-list">
              ${this.importedTracks.map((t) => this.renderTrackCard(t, this.importedTracks, { extraRemoveLocal: true })).join("")}
            </div>
          </section>`
            : ""
        }
      </div>
    `;

    document.getElementById("lib-create-pl-btn")?.addEventListener("click", () => this.openCreatePlaylistModal());
    document.getElementById("lib-import-btn")?.addEventListener("click", () => {
      document.getElementById("lib-import-input")?.click();
    });
    document.getElementById("lib-import-input")?.addEventListener("change", async (e) => {
      const files = Array.from(e.target.files || []);
      let count = 0;
      for (const file of files) {
        try {
          await importLocalAudioFile(this.getActiveOwnerId(), file);
          count++;
        } catch (err) {
          showToast(err.message || "Could not import file");
        }
      }
      if (count > 0) {
        await this.reloadOwnerData();
        this.renderMainView();
        showToast(`Imported ${count} audio file${count > 1 ? "s" : ""}`);
      }
      e.target.value = "";
    });

    main.querySelectorAll("[data-open-pl]").forEach((btn) => {
      btn.addEventListener("click", () => {
        this.navigate("playlist", { playlistId: btn.dataset.openPl });
      });
    });

    if (this.importedTracks.length) {
      this.bindTrackListEvents(document.getElementById("lib-imported-list"), this.importedTracks);
    }
  }

  renderPlaylistDetail(main) {
    const pl = this.playlists.find((p) => p.id === this.selectedPlaylistId);
    if (!pl) {
      this.navigate("library");
      return;
    }
    const tracks = (pl.trackIds || []).map((id) => this.resolveTrackById(id)).filter(Boolean);

    main.innerHTML = `
      <div class="page-stack">
        <div class="yt-top-bar">
          <button type="button" class="btn btn-outline btn-sm" id="pl-back-btn">← Library</button>
        </div>

        <div class="page-header-split">
          <div>
            <h1 class="page-title">${escapeHtml(pl.name)}</h1>
            <p class="muted">${tracks.length} tracks</p>
          </div>
          <div class="hero-actions">
            <button type="button" class="btn btn-primary" id="pl-play-btn" ${tracks.length ? "" : "disabled"}>▶ Play playlist</button>
            <button type="button" class="btn btn-outline" id="pl-rename-btn">Rename</button>
            <button type="button" class="btn btn-danger-outline" id="pl-delete-btn">Delete</button>
          </div>
        </div>

        ${
          !tracks.length
            ? `<div class="empty-card"><p class="muted">No tracks in this playlist yet. Add songs from Home or Search.</p></div>`
            : `
          <div class="playlist-tracks">
            ${tracks
              .map(
                (t, idx) => `
              <div class="playlist-row">
                <button type="button" class="track-card-main" data-pl-play="${idx}">
                  <img class="track-art" src="${escapeHtml(t.artworkUrl || getFallbackCoverForId(t.id))}" alt="" />
                  <div class="track-info">
                    <div class="track-title">${escapeHtml(t.title)}</div>
                    <div class="track-sub">${escapeHtml(t.artist)}</div>
                  </div>
                </button>
                <div class="track-actions">
                  <button type="button" class="icon-btn" data-pl-up="${idx}" ${idx === 0 ? "disabled" : ""} aria-label="Move up">↑</button>
                  <button type="button" class="icon-btn" data-pl-down="${idx}" ${idx === tracks.length - 1 ? "disabled" : ""} aria-label="Move down">↓</button>
                  <button type="button" class="icon-btn" data-pl-remove="${idx}" aria-label="Remove from playlist">✕</button>
                </div>
              </div>
            `
              )
              .join("")}
          </div>`
        }
      </div>
    `;

    document.getElementById("pl-back-btn")?.addEventListener("click", () => this.navigate("library"));
    document.getElementById("pl-play-btn")?.addEventListener("click", () => {
      if (tracks.length) {
        this.ytEmbedController?.destroy();
        this.audioPlayer.playTrack(tracks[0], tracks);
      }
    });
    document.getElementById("pl-rename-btn")?.addEventListener("click", () => this.openRenamePlaylistModal(pl));
    document.getElementById("pl-delete-btn")?.addEventListener("click", async () => {
      await deletePlaylistById(pl.id);
      try {
        await this.firebaseService?.deletePlaylist(pl.syncId);
      } catch {
        // ignore
      }
      await this.reloadOwnerData();
      this.navigate("library");
      showToast(`Deleted "${pl.name}"`);
    });

    main.querySelectorAll("[data-pl-play]").forEach((btn) => {
      btn.addEventListener("click", () => {
        const idx = Number(btn.dataset.plPlay);
        this.ytEmbedController?.destroy();
        this.audioPlayer.playTrack(tracks[idx], tracks);
      });
    });

    const saveOrder = async (newIds) => {
      pl.trackIds = newIds;
      await putPlaylist(pl);
      try {
        await this.firebaseService?.pushPlaylist(pl, this.getAllKnownTracksMap());
      } catch {
        // ignore
      }
      await this.reloadOwnerData();
      this.renderMainView();
    };

    main.querySelectorAll("[data-pl-up]").forEach((btn) => {
      btn.addEventListener("click", () => {
        const idx = Number(btn.dataset.plUp);
        if (idx <= 0) return;
        const ids = [...pl.trackIds];
        [ids[idx - 1], ids[idx]] = [ids[idx], ids[idx - 1]];
        saveOrder(ids);
      });
    });

    main.querySelectorAll("[data-pl-down]").forEach((btn) => {
      btn.addEventListener("click", () => {
        const idx = Number(btn.dataset.plDown);
        if (idx >= pl.trackIds.length - 1) return;
        const ids = [...pl.trackIds];
        [ids[idx], ids[idx + 1]] = [ids[idx + 1], ids[idx]];
        saveOrder(ids);
      });
    });

    main.querySelectorAll("[data-pl-remove]").forEach((btn) => {
      btn.addEventListener("click", () => {
        const idx = Number(btn.dataset.plRemove);
        const ids = [...pl.trackIds];
        ids.splice(idx, 1);
        saveOrder(ids);
      });
    });
  }

  renderDownloads(main) {
    const items = this.downloadManager.getAllItems();
    const completedTracks = items
      .filter((d) => d.status === "COMPLETED")
      .map((d) => this.resolveTrackById(d.trackId) || {
        id: d.trackId,
        title: d.title,
        artist: d.artist,
        genre: d.genre,
        artworkUrl: d.artworkUrl,
        source: d.source || "JAMENDO",
      });

    main.innerHTML = `
      <div class="page-stack">
        <div class="page-header">
          <h1 class="page-title">Downloads</h1>
          <p class="muted small">Saved in browser IndexedDB for offline playback. Android downloads remain on your phone.</p>
        </div>

        ${
          !items.length
            ? `<div class="empty-card"><h3>No offline downloads yet</h3><p class="muted">Eligible Jamendo tracks show a Download button in Search and Now Playing.</p></div>`
            : `
          <div class="track-grid">
            ${items
              .map(
                (d) => `
              <article class="track-card">
                <button type="button" class="track-card-main" data-dl-play="${escapeHtml(d.trackId)}" ${d.status !== "COMPLETED" ? "disabled" : ""}>
                  <img class="track-art" src="${escapeHtml(d.artworkUrl || getFallbackCoverForId(d.trackId))}" alt="" />
                  <div class="track-info">
                    <div class="track-title">${escapeHtml(d.title)}</div>
                    <div class="track-sub">${escapeHtml(d.artist)}</div>
                    <div class="track-badges">
                      <span class="badge ${d.status === "COMPLETED" ? "badge-accent" : ""}">${escapeHtml(d.status)}${d.status === "DOWNLOADING" ? ` ${d.progress}%` : ""}</span>
                      ${d.error ? `<span class="error-text small">${escapeHtml(d.error)}</span>` : ""}
                    </div>
                  </div>
                </button>
                <div class="track-actions">
                  ${
                    d.status === "FAILED"
                      ? `<button type="button" class="btn btn-outline btn-sm" data-dl-retry="${escapeHtml(d.trackId)}">Retry</button>`
                      : ""
                  }
                  <button type="button" class="icon-btn" data-dl-remove="${escapeHtml(d.trackId)}" aria-label="${d.status === "COMPLETED" ? "Remove download" : "Cancel download"}">✕</button>
                </div>
              </article>
            `
              )
              .join("")}
          </div>`
        }
      </div>
    `;

    main.querySelectorAll("[data-dl-play]").forEach((btn) => {
      btn.addEventListener("click", () => {
        const track = completedTracks.find((t) => t.id === btn.dataset.dlPlay);
        if (track) {
          this.ytEmbedController?.destroy();
          this.audioPlayer.playTrack(track, completedTracks);
        }
      });
    });

    main.querySelectorAll("[data-dl-retry]").forEach((btn) => {
      btn.addEventListener("click", () => {
        this.downloadManager.retry(this.getActiveOwnerId(), btn.dataset.dlRetry);
      });
    });

    main.querySelectorAll("[data-dl-remove]").forEach((btn) => {
      btn.addEventListener("click", () => {
        this.downloadManager.removeOrCancel(this.getActiveOwnerId(), btn.dataset.dlRemove);
      });
    });
  }

  renderNowPlaying(main) {
    const track = this.playerState.currentTrack;
    if (!track) {
      this.navigate("home");
      return;
    }
    const art = track.artworkUrl || getFallbackCoverForId(track.id);
    const dlState = this.downloadManager.getState(track.id);
    const canDownload = track.source === "JAMENDO" && track.downloadAllowed && track.downloadUrl;
    const hasPrev = this.playerState.currentIndex > 0;
    const hasNext = this.playerState.currentIndex >= 0 && this.playerState.currentIndex < this.playerState.queue.length - 1;

    main.innerHTML = `
      <div class="now-playing-wrap">
        <div class="yt-top-bar">
          <button type="button" class="btn btn-outline btn-sm" id="np-back-btn">← Back</button>
          <span class="badge">${escapeHtml(track.source)}</span>
        </div>

        <img class="np-art" src="${escapeHtml(art)}" alt="${escapeHtml(track.title)} artwork" />

        <div class="np-meta">
          <h1 class="np-title">${escapeHtml(track.title)}</h1>
          <p class="muted">${escapeHtml(track.artist)} · ${escapeHtml(track.genre || "Music")}</p>
          ${
            track.licenseName
              ? `<p class="muted small">License: ${escapeHtml(track.licenseName)}</p>`
              : ""
          }
        </div>

        ${
          this.playerState.error
            ? `<div class="error-banner"><span>${escapeHtml(this.playerState.error)}</span></div>`
            : ""
        }

        <div class="np-seek-wrap">
          <input id="np-seek" class="seek-slider" type="range" min="0" max="${Math.max(1, this.playerState.durationMs)}" value="${this.playerState.positionMs}" aria-label="Seek position" />
          <div class="np-times">
            <span id="np-pos">${formatDuration(this.playerState.positionMs)}</span>
            <span id="np-dur">${formatDuration(this.playerState.durationMs)}</span>
          </div>
        </div>

        <div class="np-controls">
          <button type="button" class="icon-btn icon-btn-lg" id="np-prev-btn" ${hasPrev ? "" : "disabled"} aria-label="Previous track">⏮</button>
          <button type="button" class="btn btn-primary np-play-btn" id="np-play-btn" aria-label="${this.playerState.isPlaying ? "Pause" : "Play"}">${this.playerState.isPlaying ? "❚❚" : "▶"}</button>
          <button type="button" class="icon-btn icon-btn-lg" id="np-next-btn" ${hasNext ? "" : "disabled"} aria-label="Next track">⏭</button>
        </div>

        <div class="np-secondary-actions">
          <button type="button" class="btn btn-outline" id="np-add-pl-btn">+ Add to playlist</button>
          ${
            track.source === "JAMENDO"
              ? canDownload
                ? `<button type="button" class="btn btn-outline" id="np-dl-btn" ${dlState?.status === "COMPLETED" || dlState?.status === "DOWNLOADING" ? "disabled" : ""}>${
                    dlState?.status === "COMPLETED"
                      ? "Downloaded"
                      : dlState?.status === "DOWNLOADING"
                      ? `Downloading ${dlState.progress}%`
                      : "Download"
                  }</button>`
                : `<span class="badge">Streaming only</span>`
              : ""
          }
        </div>
      </div>
    `;

    document.getElementById("np-back-btn")?.addEventListener("click", () => this.navigate("home"));
    document.getElementById("np-play-btn")?.addEventListener("click", () => this.audioPlayer.togglePlayPause());
    document.getElementById("np-prev-btn")?.addEventListener("click", () => this.audioPlayer.skipPrevious());
    document.getElementById("np-next-btn")?.addEventListener("click", () => this.audioPlayer.skipNext());
    document.getElementById("np-seek")?.addEventListener("change", (e) => {
      this.audioPlayer.seekTo(Number(e.target.value));
    });
    document.getElementById("np-add-pl-btn")?.addEventListener("click", () => this.openAddToPlaylistModal(track));
    document.getElementById("np-dl-btn")?.addEventListener("click", async () => {
      await upsertCachedTrack(track);
      await this.downloadManager.enqueue(this.getActiveOwnerId(), track);
      showToast(`Downloading "${track.title}"`);
    });
  }

  renderAccount(main) {
    const { configured, user, profileReady, profileError } = this.accountState;
    if (user) {
      main.innerHTML = `
        <div class="page-stack narrow-stack">
          <h1 class="page-title">Account</h1>
          <div class="card">
            <h2 class="section-title">${escapeHtml(user.displayName)}</h2>
            <p class="muted">${escapeHtml(user.email)}</p>
            <p class="small ${profileReady ? "accent-text" : "error-text"}">
              ${profileReady ? "Cloud sync active (Firestore)" : escapeHtml(profileError || "Profile setup pending")}
            </p>
            <div class="hero-actions" style="margin-top:16px;">
              ${
                !profileReady
                  ? `<button type="button" class="btn btn-primary" id="acct-retry-profile">Retry profile setup</button>`
                  : ""
              }
              <button type="button" class="btn btn-outline" id="acct-import-guest">Import guest data</button>
              <button type="button" class="btn btn-danger-outline" id="acct-signout-btn">Sign out</button>
            </div>
          </div>
        </div>
      `;

      document.getElementById("acct-retry-profile")?.addEventListener("click", async () => {
        await this.firebaseService.retryProfileSetup();
      });
      document.getElementById("acct-import-guest")?.addEventListener("click", async () => {
        try {
          const res = await this.firebaseService.importGuestDataToCurrentAccount();
          await this.reloadOwnerData();
          showToast(`Imported ${res.playlistsImported} playlists & ${res.eventsImported} history items`);
        } catch (err) {
          showToast(err.message || "Import failed");
        }
      });
      document.getElementById("acct-signout-btn")?.addEventListener("click", async () => {
        await this.firebaseService.signOut();
        showToast("Signed out (Guest mode)");
      });
      return;
    }

    main.innerHTML = `
      <div class="page-stack narrow-stack">
        <h1 class="page-title">Account</h1>
        <div class="card">
          <p class="muted">Currently browsing in <strong>Guest mode</strong>. Playlists and downloads stay on this browser.</p>
          ${
            !configured
              ? `<p class="muted small" style="margin-top:10px;">Firebase Web App credentials are not configured in <code>web/config.js</code> yet. Add your Firebase Web App <code>apiKey</code> and <code>appId</code> for project <code>add-app-60ba8</code> to enable cross-device login and sync.</p>`
              : ""
          }
        </div>

        ${
          configured
            ? `
          <div class="segmented-tabs">
            <button type="button" class="seg-tab ${this.accountMode === "login" ? "active" : ""}" data-acct-mode="login">Log In</button>
            <button type="button" class="seg-tab ${this.accountMode === "signup" ? "active" : ""}" data-acct-mode="signup">Sign Up</button>
            <button type="button" class="seg-tab ${this.accountMode === "forgot" ? "active" : ""}" data-acct-mode="forgot">Forgot Password</button>
          </div>

          <form class="card form-stack" id="acct-form">
            ${
              this.accountMode === "signup"
                ? `<label class="field-label">Display name<input class="text-input" id="acct-name" type="text" required maxlength="50" /></label>`
                : ""
            }
            <label class="field-label">Email<input class="text-input" id="acct-email" type="email" required /></label>
            ${
              this.accountMode !== "forgot"
                ? `<label class="field-label">Password<input class="text-input" id="acct-pass" type="password" required minlength="6" /></label>`
                : ""
            }
            ${
              this.accountMode === "signup"
                ? `<label class="field-label">Confirm password<input class="text-input" id="acct-pass2" type="password" required minlength="6" /></label>`
                : ""
            }
            <p class="error-text small" id="acct-error" hidden></p>
            <button type="submit" class="btn btn-primary" id="acct-submit-btn">
              ${this.accountMode === "login" ? "Log In" : this.accountMode === "signup" ? "Create Account" : "Send Reset Email"}
            </button>
          </form>`
            : ""
        }
      </div>
    `;

    main.querySelectorAll("[data-acct-mode]").forEach((btn) => {
      btn.addEventListener("click", () => {
        this.accountMode = btn.dataset.acctMode;
        this.renderMainView();
      });
    });

    document.getElementById("acct-form")?.addEventListener("submit", async (e) => {
      e.preventDefault();
      const errEl = document.getElementById("acct-error");
      const btn = document.getElementById("acct-submit-btn");
      errEl.hidden = true;
      btn.disabled = true;

      try {
        const email = document.getElementById("acct-email").value;
        if (this.accountMode === "forgot") {
          await this.firebaseService.sendPasswordReset(email);
          showToast("Password reset email sent");
          this.accountMode = "login";
          this.renderMainView();
        } else if (this.accountMode === "login") {
          const pass = document.getElementById("acct-pass").value;
          await this.firebaseService.logIn(email, pass);
          showToast("Signed in");
        } else {
          const name = document.getElementById("acct-name").value;
          const pass = document.getElementById("acct-pass").value;
          const pass2 = document.getElementById("acct-pass2").value;
          if (pass !== pass2) throw new Error("Passwords do not match.");
          await this.firebaseService.signUp(name, email, pass);
          showToast("Account created");
        }
      } catch (err) {
        errEl.textContent = err.message || "Authentication failed.";
        errEl.hidden = false;
      } finally {
        btn.disabled = false;
      }
    });
  }

  renderCredits(main) {
    main.innerHTML = `
      <div class="page-stack">
        <div class="page-header">
          <h1 class="page-title">Audio Credits &amp; Licenses</h1>
          <p class="muted">MixPocket built-in demo catalog tracks and open licenses.</p>
        </div>

        <div class="track-grid">
          ${DEMO_TRACKS.map(
            (t) => `
            <div class="card">
              <div class="track-title">${escapeHtml(t.title)}</div>
              <div class="track-sub">${escapeHtml(t.artist)} · ${escapeHtml(t.genre)}</div>
              <p class="small muted" style="margin-top:6px;">${escapeHtml(t.licenseName)}</p>
              <a class="small accent-text" href="${escapeHtml(t.sourceUrl)}" target="_blank" rel="noopener noreferrer">Source &amp; License</a>
            </div>
          `
          ).join("")}
        </div>
      </div>
    `;
  }

  openModal(html, bindFn) {
    const root = document.getElementById("modal-root");
    if (!root) return;
    root.hidden = false;
    root.innerHTML = `<div class="modal-backdrop" id="modal-backdrop"><div class="modal-dialog" role="dialog" aria-modal="true">${html}</div></div>`;
    document.getElementById("modal-backdrop")?.addEventListener("click", (e) => {
      if (e.target.id === "modal-backdrop") this.closeModal();
    });
    bindFn(root);
  }

  closeModal() {
    const root = document.getElementById("modal-root");
    if (!root) return;
    root.hidden = true;
    root.innerHTML = "";
  }

  openCreatePlaylistModal() {
    this.openModal(
      `
      <h2 class="section-title">Create playlist</h2>
      <form id="modal-pl-form" class="form-stack">
        <input class="text-input" id="modal-pl-name" type="text" placeholder="Playlist name" maxlength="60" required autofocus />
        <div class="hero-actions">
          <button type="button" class="btn btn-outline" id="modal-cancel">Cancel</button>
          <button type="submit" class="btn btn-primary">Create</button>
        </div>
      </form>
      `,
      () => {
        document.getElementById("modal-cancel")?.addEventListener("click", () => this.closeModal());
        document.getElementById("modal-pl-form")?.addEventListener("submit", async (e) => {
          e.preventDefault();
          const name = document.getElementById("modal-pl-name").value.trim();
          if (!name) return;
          const ownerId = this.getActiveOwnerId();
          const syncId = `pl_${Date.now()}_${Math.random().toString(36).slice(2, 7)}`;
          const pl = {
            id: `${ownerId}:${syncId}`,
            syncId,
            ownerId,
            name,
            createdAt: Date.now(),
            trackIds: [],
          };
          await putPlaylist(pl);
          try {
            await this.firebaseService?.pushPlaylist(pl, this.getAllKnownTracksMap());
          } catch {
            // ignore
          }
          await this.reloadOwnerData();
          this.closeModal();
          this.renderMainView();
          showToast(`Created "${name}"`);
        });
      }
    );
  }

  openRenamePlaylistModal(pl) {
    this.openModal(
      `
      <h2 class="section-title">Rename playlist</h2>
      <form id="modal-rename-form" class="form-stack">
        <input class="text-input" id="modal-rename-input" type="text" value="${escapeHtml(pl.name)}" maxlength="60" required autofocus />
        <div class="hero-actions">
          <button type="button" class="btn btn-outline" id="modal-cancel">Cancel</button>
          <button type="submit" class="btn btn-primary">Save</button>
        </div>
      </form>
      `,
      () => {
        document.getElementById("modal-cancel")?.addEventListener("click", () => this.closeModal());
        document.getElementById("modal-rename-form")?.addEventListener("submit", async (e) => {
          e.preventDefault();
          const name = document.getElementById("modal-rename-input").value.trim();
          if (!name) return;
          pl.name = name;
          await putPlaylist(pl);
          try {
            await this.firebaseService?.pushPlaylist(pl, this.getAllKnownTracksMap());
          } catch {
            // ignore
          }
          await this.reloadOwnerData();
          this.closeModal();
          this.renderMainView();
        });
      }
    );
  }

  openAddToPlaylistModal(track) {
    this.openModal(
      `
      <h2 class="section-title">Add to playlist</h2>
      <p class="muted small">${escapeHtml(track.title)}</p>
      <div class="form-stack" style="margin-top:12px;">
        ${
          this.playlists.length
            ? this.playlists
                .map(
                  (pl) => `
              <button type="button" class="btn btn-outline" data-pick-pl="${escapeHtml(pl.id)}">${escapeHtml(pl.name)} (${(pl.trackIds || []).length})</button>
            `
                )
                .join("")
            : `<p class="muted small">No playlists yet.</p>`
        }
        <button type="button" class="btn btn-primary" id="modal-new-pl">+ New playlist</button>
        <button type="button" class="btn btn-outline" id="modal-cancel">Close</button>
      </div>
      `,
      (root) => {
        document.getElementById("modal-cancel")?.addEventListener("click", () => this.closeModal());
        document.getElementById("modal-new-pl")?.addEventListener("click", () => {
          this.closeModal();
          this.openCreatePlaylistModal();
        });
        root.querySelectorAll("[data-pick-pl]").forEach((btn) => {
          btn.addEventListener("click", async () => {
            const pl = this.playlists.find((p) => p.id === btn.dataset.pickPl);
            if (!pl) return;
            if ((pl.trackIds || []).includes(track.id)) {
              showToast(`"${track.title}" is already in ${pl.name}`);
              return;
            }
            if (track.source === "JAMENDO") {
              await upsertCachedTrack(track);
            }
            pl.trackIds = [...(pl.trackIds || []), track.id];
            await putPlaylist(pl);
            try {
              await this.firebaseService?.pushPlaylist(pl, this.getAllKnownTracksMap());
            } catch {
              // ignore
            }
            await this.reloadOwnerData();
            this.closeModal();
            showToast(`Added to "${pl.name}"`);
          });
        });
      }
    );
  }

  openGuestImportModal() {
    this.openModal(
      `
      <h2 class="section-title">Import guest playlists &amp; history?</h2>
      <p class="muted">You have local guest playlists or listening history in this browser. Import them into your account now? Guest data stays available on this device.</p>
      <div class="hero-actions" style="margin-top:16px;">
        <button type="button" class="btn btn-outline" id="modal-cancel">Skip</button>
        <button type="button" class="btn btn-primary" id="modal-import-confirm">Import</button>
      </div>
      `,
      () => {
        document.getElementById("modal-cancel")?.addEventListener("click", () => this.closeModal());
        document.getElementById("modal-import-confirm")?.addEventListener("click", async () => {
          try {
            const res = await this.firebaseService.importGuestDataToCurrentAccount();
            await this.reloadOwnerData();
            this.closeModal();
            this.render();
            showToast(`Imported ${res.playlistsImported} playlists`);
          } catch (err) {
            showToast(err.message || "Could not import guest data");
          }
        });
      }
    );
  }
}

const app = new MixPocketApp();
app.start();

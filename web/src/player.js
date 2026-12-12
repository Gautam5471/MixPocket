import { resolveOfflineBlob } from "./downloads.js";
import { fetchJamendoTrackById } from "./jamendo.js";
import { ListeningSessionTracker } from "./recommendations.js";

export class AudioPlayerController {
  constructor({ getOwnerId, getJamendoClientId, onStateChange, onQualifyingListen }) {
    this.getOwnerId = getOwnerId;
    this.getJamendoClientId = getJamendoClientId;
    this.onStateChange = onStateChange;
    this.onQualifyingListen = onQualifyingListen;

    this.audio = new Audio();
    this.audio.preload = "metadata";
    this.sessionTracker = new ListeningSessionTracker();
    this.activeObjectUrl = null;
    this.retriedStaleIds = new Set();

    this.state = {
      currentTrack: null,
      queue: [],
      currentIndex: -1,
      isPlaying: false,
      isLoading: false,
      positionMs: 0,
      durationMs: 0,
      hasNext: false,
      hasPrevious: false,
      errorMessage: null,
    };

    this._bindAudioEvents();
    this._bindMediaSession();
  }

  _emit() {
    this.onStateChange({ ...this.state });
  }

  _revokeObjectUrl() {
    if (this.activeObjectUrl) {
      URL.revokeObjectURL(this.activeObjectUrl);
      this.activeObjectUrl = null;
    }
  }

  _bindAudioEvents() {
    this.audio.addEventListener("playing", () => {
      this.state.isPlaying = true;
      this.state.isLoading = false;
      this.state.errorMessage = null;
      this._updateMediaSessionPlaybackState();
      this._emit();
    });

    this.audio.addEventListener("pause", () => {
      this.state.isPlaying = false;
      this._updateMediaSessionPlaybackState();
      this._emit();
    });

    this.audio.addEventListener("waiting", () => {
      this.state.isLoading = true;
      this._emit();
    });

    this.audio.addEventListener("loadedmetadata", () => {
      if (Number.isFinite(this.audio.duration) && this.audio.duration > 0) {
        this.state.durationMs = Math.round(this.audio.duration * 1000);
        this._emit();
      }
    });

    this.audio.addEventListener("timeupdate", () => {
      const posMs = Math.round((this.audio.currentTime || 0) * 1000);
      this.state.positionMs = posMs;
      this.state.hasPrevious = this.state.currentIndex > 0 || posMs > 3000;

      const track = this.state.currentTrack;
      if (track && this.sessionTracker.onPlaybackTick(track, posMs, !this.audio.paused)) {
        this.onQualifyingListen(track);
      }
      this._emit();
    });

    this.audio.addEventListener("ended", () => {
      if (this.state.hasNext) {
        this.skipNext();
      } else {
        this.state.isPlaying = false;
        this._emit();
      }
    });

    this.audio.addEventListener("error", async () => {
      const track = this.state.currentTrack;
      if (
        track &&
        track.source === "JAMENDO" &&
        track.externalId &&
        !this.activeObjectUrl &&
        !this.retriedStaleIds.has(track.id)
      ) {
        this.retriedStaleIds.add(track.id);
        const refreshed = await fetchJamendoTrackById(this.getJamendoClientId(), track.externalId);
        if (refreshed && this.state.currentTrack?.id === track.id) {
          this.state.queue = this.state.queue.map((t) => (t.id === refreshed.id ? refreshed : t));
          this.state.currentTrack = refreshed;
          this.audio.src = refreshed.audioUrl;
          this.audio.play().catch(() => {});
          return;
        }
      }

      this.state.isPlaying = false;
      this.state.isLoading = false;
      this.state.errorMessage = track
        ? `Unable to play "${track.title}". Check your connection or play a downloaded track.`
        : "Unable to play this track.";
      this._emit();
    });
  }

  _bindMediaSession() {
    if (!("mediaSession" in navigator)) return;
    const ms = navigator.mediaSession;
    try {
      ms.setActionHandler("play", () => this.togglePlayPause(true));
      ms.setActionHandler("pause", () => this.togglePlayPause(false));
      ms.setActionHandler("previoustrack", () => this.skipPrevious());
      ms.setActionHandler("nexttrack", () => this.skipNext());
      ms.setActionHandler("seekto", (details) => {
        if (typeof details.seekTime === "number") {
          this.seekTo(Math.round(details.seekTime * 1000));
        }
      });
    } catch {
      // Some browsers restrict a subset of MediaSession actions.
    }
  }

  _updateMediaSessionMetadata(track) {
    if (!("mediaSession" in navigator) || typeof MediaMetadata === "undefined") return;
    const art = track.artworkUrl || track.fallbackArtwork;
    navigator.mediaSession.metadata = new MediaMetadata({
      title: track.title,
      artist: track.artist,
      album: track.genre || track.sourceName || "MixPocket",
      artwork: art ? [{ src: art, sizes: "300x300" }] : [],
    });
  }

  _updateMediaSessionPlaybackState() {
    if (!("mediaSession" in navigator)) return;
    navigator.mediaSession.playbackState = this.state.isPlaying ? "playing" : "paused";
  }

  async playTrack(track, queue = []) {
    const effectiveQueue = queue.some((t) => t.id === track.id) ? [...queue] : [track];
    const index = Math.max(0, effectiveQueue.findIndex((t) => t.id === track.id));
    this.retriedStaleIds.delete(track.id);

    this.state = {
      ...this.state,
      currentTrack: track,
      queue: effectiveQueue,
      currentIndex: index,
      isLoading: true,
      isPlaying: false,
      positionMs: 0,
      durationMs: track.durationMs || 0,
      hasNext: index < effectiveQueue.length - 1,
      hasPrevious: index > 0,
      errorMessage: null,
    };
    this.sessionTracker.onTrackChanged(track.id, 0);
    this._updateMediaSessionMetadata(track);
    this._emit();

    this._revokeObjectUrl();
    const offlineBlob = await resolveOfflineBlob(this.getOwnerId(), track);
    if (this.state.currentTrack?.id !== track.id) return;

    if (offlineBlob) {
      this.activeObjectUrl = URL.createObjectURL(offlineBlob);
      this.audio.src = this.activeObjectUrl;
    } else {
      this.audio.src = track.audioUrl;
    }

    try {
      await this.audio.play();
    } catch (err) {
      this.state.isPlaying = false;
      this.state.isLoading = false;
      if (err?.name === "NotAllowedError") {
        this.state.errorMessage = "Tap Play to start audio playback.";
      }
      this._emit();
    }
  }

  async togglePlayPause(forcePlay = null) {
    if (!this.state.currentTrack) return;
    const shouldPlay = forcePlay !== null ? forcePlay : this.audio.paused;
    if (shouldPlay) {
      this.state.errorMessage = null;
      try {
        await this.audio.play();
      } catch {
        this.state.isPlaying = false;
        this.state.errorMessage = "Tap Play to resume audio.";
        this._emit();
      }
    } else {
      this.audio.pause();
    }
  }

  pauseIfPlaying() {
    if (!this.audio.paused) {
      this.audio.pause();
    }
  }

  seekTo(posMs) {
    const dur = this.state.durationMs || 0;
    const clamped = Math.max(0, Math.min(posMs, dur));
    this.sessionTracker.onSeek(clamped);
    this.audio.currentTime = clamped / 1000;
    this.state.positionMs = clamped;
    this._emit();
  }

  skipNext() {
    if (!this.state.hasNext) return;
    const nextTrack = this.state.queue[this.state.currentIndex + 1];
    if (nextTrack) {
      this.playTrack(nextTrack, this.state.queue);
    }
  }

  skipPrevious() {
    if (this.state.positionMs > 3000 || this.state.currentIndex <= 0) {
      this.seekTo(0);
      return;
    }
    const prevTrack = this.state.queue[this.state.currentIndex - 1];
    if (prevTrack) {
      this.playTrack(prevTrack, this.state.queue);
    }
  }

  clearError() {
    this.state.errorMessage = null;
    this._emit();
  }

  stopAndClearQueue() {
    this.audio.pause();
    this.audio.removeAttribute("src");
    this.audio.load();
    this._revokeObjectUrl();
    this.sessionTracker.onTrackChanged(null, 0);
    this.state = {
      currentTrack: null,
      queue: [],
      currentIndex: -1,
      isPlaying: false,
      isLoading: false,
      positionMs: 0,
      durationMs: 0,
      hasNext: false,
      hasPrevious: false,
      errorMessage: null,
    };
    this._emit();
  }
}

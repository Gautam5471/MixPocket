let ytApiPromise = null;

export function loadYouTubeIframeApi() {
  if (window.YT && window.YT.Player) return Promise.resolve(window.YT);
  if (ytApiPromise) return ytApiPromise;

  ytApiPromise = new Promise((resolve, reject) => {
    const prevCallback = window.onYouTubeIframeAPIReady;
    window.onYouTubeIframeAPIReady = () => {
      if (typeof prevCallback === "function") prevCallback();
      resolve(window.YT);
    };
    const tag = document.createElement("script");
    tag.src = "https://www.youtube.com/iframe_api";
    tag.onerror = () => reject(new Error("Unable to load YouTube IFrame Player API."));
    document.head.appendChild(tag);
  });
  return ytApiPromise;
}

export function mapYouTubeError(code) {
  switch (Number(code)) {
    case 2:
      return "Invalid video request.";
    case 5:
      return "This video could not be played in the embedded player.";
    case 100:
      return "This video was not found or is private.";
    case 101:
    case 150:
      return "The video owner does not allow embedded playback or it is unavailable in your region.";
    case 153:
      return "Embedded player configuration error.";
    default:
      return `Playback error (code ${code}). Tap Retry or skip to Next.`;
  }
}

export class YouTubeEmbedController {
  constructor({ onLoadingChange, onError, onEnded, onAutoplayBlocked }) {
    this.onLoadingChange = onLoadingChange;
    this.onError = onError;
    this.onEnded = onEnded;
    this.onAutoplayBlocked = onAutoplayBlocked;

    this.player = null;
    this.isReady = false;
    this.currentVideoId = null;
    this.endedReportedForId = null;
    this.stallTimer = null;
    this.autoplayCheckTimer = null;
  }

  _clearTimers() {
    if (this.stallTimer) {
      clearTimeout(this.stallTimer);
      this.stallTimer = null;
    }
    if (this.autoplayCheckTimer) {
      clearTimeout(this.autoplayCheckTimer);
      this.autoplayCheckTimer = null;
    }
  }

  _startStallTimer(expectedId) {
    this._clearTimers();
    this.stallTimer = setTimeout(() => {
      if (this.currentVideoId === expectedId) {
        this.onLoadingChange(false);
        this.onAutoplayBlocked(true);
      }
    }, 8000);
  }

  async mount(containerEl, initialVideoId) {
    this.currentVideoId = initialVideoId;
    this.endedReportedForId = null;
    this.onLoadingChange(true);
    this.onError(null);
    this.onAutoplayBlocked(false);

    try {
      const YT = await loadYouTubeIframeApi();
      if (!containerEl.isConnected) return;

      const targetDiv = document.createElement("div");
      containerEl.innerHTML = "";
      containerEl.appendChild(targetDiv);

      this.player = new YT.Player(targetDiv, {
        width: "100%",
        height: "100%",
        videoId: initialVideoId,
        playerVars: {
          playsinline: 1,
          controls: 1,
          rel: 0,
          origin: window.location.origin,
        },
        events: {
          onReady: (event) => {
            this.isReady = true;
            if (this.currentVideoId && this.currentVideoId !== initialVideoId) {
              this.loadVideo(this.currentVideoId);
            } else {
              this._startStallTimer(this.currentVideoId);
              try {
                event.target.playVideo();
              } catch {
                this.onLoadingChange(false);
                this.onAutoplayBlocked(true);
              }
            }
          },
          onStateChange: (event) => {
            const activeId = event?.target?.getVideoData?.()?.video_id || this.currentVideoId;
            if (activeId !== this.currentVideoId) return;

            if (event.data === YT.PlayerState.PLAYING || event.data === 1) {
              this._clearTimers();
              this.onLoadingChange(false);
              this.onError(null);
              this.onAutoplayBlocked(false);
            } else if (event.data === YT.PlayerState.BUFFERING || event.data === 3) {
              this.onLoadingChange(true);
            } else if (event.data === YT.PlayerState.CUED || event.data === 5) {
              this.onLoadingChange(false);
              this.onAutoplayBlocked(true);
            } else if (event.data === YT.PlayerState.ENDED || event.data === 0) {
              if (this.endedReportedForId === activeId) return;
              this.endedReportedForId = activeId;
              this._clearTimers();
              this.onEnded(activeId);
            }
          },
          onError: (event) => {
            const activeId = event?.target?.getVideoData?.()?.video_id || this.currentVideoId;
            if (activeId !== this.currentVideoId) return;
            this._clearTimers();
            this.onLoadingChange(false);
            this.onError(mapYouTubeError(event.data));
          },
        },
      });
    } catch (err) {
      this.onLoadingChange(false);
      this.onError(err.message || "Unable to initialize YouTube player.");
    }
  }

  loadVideo(videoId) {
    this.currentVideoId = videoId;
    this.endedReportedForId = null;
    this.onError(null);
    this.onAutoplayBlocked(false);
    this.onLoadingChange(true);
    if (this.isReady && this.player && typeof this.player.loadVideoById === "function") {
      this._startStallTimer(videoId);
      this.player.loadVideoById(videoId);
    }
  }

  playCurrent() {
    if (this.player && typeof this.player.playVideo === "function") {
      this.onAutoplayBlocked(false);
      this.player.playVideo();
    }
  }

  destroy() {
    this._clearTimers();
    try {
      this.player?.destroy?.();
    } catch {
      // ignore
    }
    this.player = null;
    this.isReady = false;
    this.currentVideoId = null;
  }
}

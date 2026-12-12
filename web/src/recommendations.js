const RECENT_WINDOW_SIZE = 25;

export function recommendTracks(catalog, events, limit = 6) {
  if (!catalog || catalog.length === 0) {
    return { tracks: [], reason: "No tracks available", isColdStart: true };
  }

  if (!events || events.length === 0) {
    const mix = buildColdStartMix(catalog).slice(0, limit);
    const genreCount = new Set(mix.map((t) => t.genre).filter(Boolean)).size;
    return {
      tracks: mix,
      reason: `Curated mix across ${genreCount} genres`,
      isColdStart: true,
    };
  }

  const sorted = [...events].sort((a, b) => (b.playedAt || 0) - (a.playedAt || 0));
  const recent = sorted.slice(0, RECENT_WINDOW_SIZE);

  const genreScores = new Map();
  recent.forEach((ev, index) => {
    if (ev.genre && ev.genre.trim()) {
      const weight = 1 / (1 + index * 0.25);
      genreScores.set(ev.genre, (genreScores.get(ev.genre) || 0) + weight);
    }
  });

  const playCounts = new Map();
  sorted.forEach((ev) => {
    playCounts.set(ev.trackId, (playCounts.get(ev.trackId) || 0) + 1);
  });

  const catalogIndex = new Map(catalog.map((t, i) => [t.id, i]));

  const ranked = [...catalog].sort((a, b) => {
    const gDiff = (genreScores.get(b.genre) || 0) - (genreScores.get(a.genre) || 0);
    if (gDiff !== 0) return gDiff;
    const pDiff = (playCounts.get(a.id) || 0) - (playCounts.get(b.id) || 0);
    if (pDiff !== 0) return pDiff;
    return (catalogIndex.get(a.id) ?? 9999) - (catalogIndex.get(b.id) ?? 9999);
  }).slice(0, limit);

  const topGenres = [...genreScores.entries()]
    .sort((a, b) => b[1] - a[1])
    .slice(0, 2)
    .map(([g]) => g);

  const reason =
    topGenres.length === 0
      ? "Curated for you"
      : topGenres.length === 1
      ? `Inspired by your recent ${topGenres[0]} listens`
      : `Inspired by your ${topGenres[0]} & ${topGenres[1]} listens`;

  return { tracks: ranked, reason, isColdStart: false };
}

function buildColdStartMix(catalog) {
  const buckets = new Map();
  for (const track of catalog) {
    if (!buckets.has(track.genre)) buckets.set(track.genre, []);
    buckets.get(track.genre).push(track);
  }
  const lists = [...buckets.values()];
  const mixed = [];
  while (lists.some((b) => b.length > 0)) {
    for (const b of lists) {
      if (b.length > 0) mixed.push(b.shift());
    }
  }
  return mixed;
}

export class ListeningSessionTracker {
  constructor() {
    this.activeTrackId = null;
    this.accumulatedMs = 0;
    this.lastPositionMs = 0;
    this.recorded = false;
  }

  onTrackChanged(trackId, initialPosMs = 0) {
    this.activeTrackId = trackId;
    this.accumulatedMs = 0;
    this.lastPositionMs = Math.max(0, initialPosMs);
    this.recorded = false;
  }

  onSeek(newPosMs) {
    this.lastPositionMs = Math.max(0, newPosMs);
  }

  onPlaybackTick(track, currentPosMs, isPlaying) {
    if (!track) return false;
    if (this.activeTrackId !== track.id) {
      this.onTrackChanged(track.id, currentPosMs);
      return false;
    }
    if (this.recorded || !isPlaying) {
      this.lastPositionMs = Math.max(0, currentPosMs);
      return false;
    }

    const clamped = Math.max(0, currentPosMs);
    const delta = clamped - this.lastPositionMs;
    this.lastPositionMs = clamped;

    if (delta > 0 && delta <= 1500) {
      this.accumulatedMs += delta;
    }

    const threshold = Math.min(15000, Math.max(1000, Math.floor((track.durationMs || 30000) / 2)));
    if (this.accumulatedMs >= threshold) {
      this.recorded = true;
      return true;
    }
    return false;
  }
}

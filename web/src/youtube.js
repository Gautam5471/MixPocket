const YT_SEARCH_URL = "https://www.googleapis.com/youtube/v3/search";
const YT_VIDEOS_URL = "https://www.googleapis.com/youtube/v3/videos";
const MUSIC_CATEGORY_ID = "10";
const MAX_CACHE_ENTRIES = 20;

const queryCache = new Map();

const EXPLICIT_SHORT_MARKERS = ["#shorts", "#short", "#reels", "#reel", "#ytshorts", "youtube.com/shorts"];
const OFFICIAL_CHANNEL_SUFFIXES = [" - topic", "vevo", "music", "records", "official"];
const SONG_TITLE_HINTS = ["official", "audio", "lyric", "lyrics", "music video", "full song", "video song"];

const NOISE_PARENS_REGEX = /\([^)]*\)|\[[^\]]*\]/g;
const NON_ALNUM_REGEX = /[^\p{L}\p{Nd}]+/gu;
const VERSION_AND_NOISE_WORDS = new Set([
  "official", "video", "audio", "lyrical", "lyrics", "lyric", "song", "full",
  "cover", "female", "male", "version", "remix", "mix", "dandiya", "slowed",
  "reverb", "lofi", "lo", "fi", "unplugged", "reprise", "mashup", "8d", "hd",
  "4k", "status", "ringtone", "teaser", "promo", "jukebox", "from", "ft", "feat",
]);
const GENERIC_SEGMENTS = new Set([
  "official", "official video", "official audio", "official music video",
  "lyrical", "lyrics", "full song", "full video", "video song", "audio",
  "hd", "4k", "jukebox",
]);
const GENERIC_CHANNELS = new Set([
  "zee music company", "t-series", "sony music india", "saregama music",
  "tips official", "yrf", "polo music official", "youtube",
]);
const LANGUAGE_KEYWORDS = ["hindi", "punjabi", "bollywood", "romantic", "lofi", "sufi", "indie", "acoustic", "tamil", "telugu"];
const COMPILATION_TITLE_MARKERS = [
  "full album", "jukebox", "audio jukebox", "video jukebox", "full movie audio",
  "nonstop", "non-stop", "non stop", "megamix", "mega mix", "compilation",
  "all songs", "back to back", "songs collection", "playlist",
];
const SECONDARY_COMPILATION_HINTS = ["album", "songs", "tracks", "collection", "mix", "00:00"];

export function decodeHtmlEntities(input) {
  return String(input || "")
    .replace(/&amp;/g, "&")
    .replace(/&quot;/g, "\"")
    .replace(/&#39;/g, "'")
    .replace(/&#x27;/g, "'")
    .replace(/&lt;/g, "<")
    .replace(/&gt;/g, ">");
}

export function parseIso8601DurationSeconds(iso) {
  const m = String(iso || "").trim().toUpperCase().match(/^PT(?:(\d+)H)?(?:(\d+)M)?(?:(\d+)S)?$/);
  if (!m) return null;
  const h = Number(m[1] || 0);
  const min = Number(m[2] || 0);
  const s = Number(m[3] || 0);
  return h * 3600 + min * 60 + s;
}

export function officialMusicScore(video) {
  let score = 0;
  const ch = (video.channelTitle || "").toLowerCase();
  const title = (video.title || "").toLowerCase();
  if (OFFICIAL_CHANNEL_SUFFIXES.some((s) => ch.endsWith(s) || ch.includes(s))) score += 2;
  if (SONG_TITLE_HINTS.some((s) => title.includes(s))) score += 1;
  return score;
}

export function isLikelyShortOrReel(video) {
  const combined = `${video.title || ""} ${video.description || ""}`.toLowerCase();
  if (EXPLICIT_SHORT_MARKERS.some((m) => combined.includes(m))) return true;
  const dur = video.durationSeconds;
  if (dur == null) return false;
  if (dur >= 1 && dur <= 35) return true;
  if (dur >= 36 && dur <= 60 && officialMusicScore(video) === 0) return true;
  return false;
}

export function isCompilationOrAlbum(video) {
  const rawTitleLower = (video.title || "").toLowerCase();
  if (COMPILATION_TITLE_MARKERS.some((m) => rawTitleLower.includes(m))) return true;
  const dur = video.durationSeconds;
  if (dur != null && dur >= 900) {
    const hay = `${rawTitleLower} ${(video.description || "").toLowerCase()}`;
    if (SECONDARY_COMPILATION_HINTS.some((h) => hay.includes(h))) return true;
  }
  return false;
}

export function normalizeTitleKey(raw) {
  const stripped = String(raw || "").replace(NOISE_PARENS_REGEX, " ").toLowerCase();
  const tokens = stripped.split(NON_ALNUM_REGEX).filter((t) => t && !VERSION_AND_NOISE_WORDS.has(t));
  return tokens.slice(0, 6).join(" ");
}

export function extractContext(video) {
  const rawSegments = String(video.title || "").split(/\||—|–/).map((s) => s.trim()).filter(Boolean);
  const firstSeg = rawSegments[0] || "";
  const dashParts = firstSeg.split(" - ").map((s) => s.trim()).filter(Boolean);

  let filmOrAlbum = null;
  const artists = [];
  let rawSongTitle = firstSeg;

  if (dashParts.length >= 2) {
    const leftNorm = normalizeTitleKey(dashParts[0]);
    const rightNorm = normalizeTitleKey(dashParts[1]);
    const rightLower = dashParts[1].toLowerCase();
    if (rightLower.startsWith("from ") || rightLower.split(" ").some((w) => VERSION_AND_NOISE_WORDS.has(w))) {
      if (rightLower.startsWith("from ")) {
        filmOrAlbum = dashParts[1].replace(/^from\s+/i, "").replace(NOISE_PARENS_REGEX, "").replace(/"/g, "").trim();
      }
      rawSongTitle = dashParts[0];
    } else if (!rightNorm) {
      rawSongTitle = dashParts[0];
    } else if (!leftNorm) {
      rawSongTitle = dashParts[1];
    } else {
      rawSongTitle = dashParts[1];
    }
  }

  if (dashParts.length >= 2 && rawSongTitle === dashParts[1]) {
    artists.push(dashParts[0]);
  }

  const chClean = String(video.channelTitle || "").replace(/ - Topic$/i, "").trim();
  if (chClean && !GENERIC_CHANNELS.has(chClean.toLowerCase())) {
    artists.push(chClean);
  }

  for (const seg of rawSegments.slice(1)) {
    const cleaned = seg.replace(NOISE_PARENS_REGEX, "").trim();
    const lower = cleaned.toLowerCase();
    if (!cleaned || GENERIC_SEGMENTS.has(lower)) continue;
    if (lower.startsWith("from ")) {
      filmOrAlbum = cleaned.replace(/^from\s+/i, "").replace(/"/g, "").trim();
      continue;
    }
    if (!filmOrAlbum && !cleaned.includes(",") && cleaned.split(" ").length <= 4 && !lower.includes("feat") && !lower.includes("ft.")) {
      filmOrAlbum = cleaned.replace(/"/g, "").trim();
    } else {
      cleaned.split(/,|&|feat\.|ft\./i).map((p) => p.trim()).filter((p) => p.length >= 3 && !GENERIC_SEGMENTS.has(p.toLowerCase()))
        .forEach((p) => artists.push(p));
    }
  }

  const hay = `${video.title || ""} ${video.description || ""}`.toLowerCase();
  const languageHints = LANGUAGE_KEYWORDS.filter((k) => hay.includes(k));

  return {
    songTitle: normalizeTitleKey(rawSongTitle),
    filmOrAlbum: filmOrAlbum && filmOrAlbum.length >= 2 ? filmOrAlbum : null,
    artists: [...new Set(artists.map((a) => a.trim()))].slice(0, 4),
    languageHints,
  };
}

export function extractIdentityKeys(video) {
  const firstSeg = (String(video.title || "").split(/\||—|–/)[0] || "").trim();
  const keys = new Set(firstSeg.split(" - ").map(normalizeTitleKey).filter(Boolean));
  const primary = extractContext(video).songTitle;
  if (primary) keys.add(primary);
  return keys;
}

export function similarityScore(ctx, candidate) {
  let score = officialMusicScore(candidate);
  const hay = `${candidate.title || ""} ${candidate.channelTitle || ""} ${candidate.description || ""}`.toLowerCase();
  if (ctx.filmOrAlbum && hay.includes(ctx.filmOrAlbum.toLowerCase())) score += 6;
  for (const a of ctx.artists) {
    if (a.length >= 3 && hay.includes(a.toLowerCase())) score += 4;
  }
  for (const h of ctx.languageHints) {
    if (hay.includes(h)) score += 2;
  }
  return score;
}

export function filterDifferentSongs(currentVideo, candidates, recentlyPlayedVideos = []) {
  const blockedIds = new Set([currentVideo.videoId, ...recentlyPlayedVideos.map((v) => v.videoId)]);
  const seenKeys = new Set(extractIdentityKeys(currentVideo));
  recentlyPlayedVideos.forEach((v) => extractIdentityKeys(v).forEach((k) => seenKeys.add(k)));

  const out = [];
  const seenIds = new Set();
  for (const cand of candidates) {
    if (seenIds.has(cand.videoId)) continue;
    seenIds.add(cand.videoId);
    if (blockedIds.has(cand.videoId)) continue;
    if (isLikelyShortOrReel(cand)) continue;
    if (isCompilationOrAlbum(cand)) continue;

    const candKeys = extractIdentityKeys(cand);
    if ([...candKeys].some((k) => seenKeys.has(k))) continue;

    const primary = extractContext(cand).songTitle;
    if (primary) seenKeys.add(primary);
    out.push(cand);
  }
  return out;
}

export function rankUpNextSuggestions(currentVideo, candidates, recentlyPlayedVideos = [], limit = 8) {
  const ctx = extractContext(currentVideo);
  return filterDifferentSongs(currentVideo, candidates, recentlyPlayedVideos)
    .sort((a, b) => similarityScore(ctx, b) - similarityScore(ctx, a))
    .slice(0, limit);
}

export function buildRecommendationQueries(video) {
  const ctx = extractContext(video);
  const queries = [];
  if (ctx.filmOrAlbum) queries.push(`${ctx.filmOrAlbum} songs`);
  const lead = ctx.artists[0];
  if (lead) {
    const lang = ctx.languageHints.find((l) => l === "hindi" || l === "punjabi" || l === "romantic");
    queries.push(lang ? `${lead} ${lang} songs` : `${lead} songs`);
  } else if (ctx.filmOrAlbum) {
    queries.push("latest Hindi romantic songs");
  }
  if (queries.length === 0) queries.push(`${ctx.songTitle || video.title} similar songs`);
  return [...new Set(queries)].slice(0, 2);
}

export async function searchYouTubeMusic(apiKey, query, signal = undefined) {
  if (!apiKey) return { status: "NOT_CONFIGURED" };
  const trimmed = (query || "").trim();
  if (!trimmed) return { status: "SUCCESS", videos: [] };

  const cacheKey = trimmed.toLowerCase();
  if (queryCache.has(cacheKey)) {
    const hit = queryCache.get(cacheKey);
    queryCache.delete(cacheKey);
    queryCache.set(cacheKey, hit);
    return { status: "SUCCESS", videos: hit };
  }

  const params = new URLSearchParams({
    part: "snippet",
    type: "video",
    videoEmbeddable: "true",
    videoCategoryId: MUSIC_CATEGORY_ID,
    maxResults: "20",
    q: trimmed,
    key: apiKey,
  });

  try {
    const resp = await fetch(`${YT_SEARCH_URL}?${params.toString()}`, { signal });
    const data = await resp.json().catch(() => ({}));
    if (!resp.ok) {
      const reason = data?.error?.errors?.[0]?.reason;
      if (reason === "quotaExceeded" || reason === "dailyLimitExceeded") {
        return { status: "QUOTA_EXCEEDED" };
      }
      return { status: "ERROR", message: data?.error?.message || `YouTube returned HTTP ${resp.status}` };
    }

    const initial = (data?.items || []).map((item) => {
      const videoId = item?.id?.videoId?.trim();
      const sn = item?.snippet;
      if (!videoId || !sn?.title) return null;
      const thumbs = sn.thumbnails || {};
      const thumbnailUrl = thumbs.high?.url || thumbs.medium?.url || thumbs.default?.url || null;
      return {
        videoId,
        title: decodeHtmlEntities(sn.title),
        channelTitle: decodeHtmlEntities(sn.channelTitle || "YouTube"),
        description: decodeHtmlEntities(sn.description || ""),
        thumbnailUrl,
        durationSeconds: null,
      };
    }).filter(Boolean);

    let enriched = initial;
    if (initial.length > 0) {
      const durParams = new URLSearchParams({
        part: "contentDetails",
        id: initial.map((v) => v.videoId).join(","),
        key: apiKey,
      });
      try {
        const vResp = await fetch(`${YT_VIDEOS_URL}?${durParams.toString()}`, { signal });
        if (vResp.ok) {
          const vData = await vResp.json();
          const durMap = new Map();
          for (const v of vData?.items || []) {
            const sec = parseIso8601DurationSeconds(v?.contentDetails?.duration);
            if (v?.id && sec != null) durMap.set(v.id, sec);
          }
          enriched = initial.map((v) => ({ ...v, durationSeconds: durMap.get(v.videoId) ?? null }));
        }
      } catch {
        // Duration enrichment is best-effort.
      }
    }

    const filtered = enriched
      .filter((v) => !isLikelyShortOrReel(v))
      .sort((a, b) => officialMusicScore(b) - officialMusicScore(a));

    if (queryCache.size >= MAX_CACHE_ENTRIES) {
      const oldestKey = queryCache.keys().next().value;
      queryCache.delete(oldestKey);
    }
    queryCache.set(cacheKey, filtered);
    return { status: "SUCCESS", videos: filtered };
  } catch (err) {
    if (err.name === "AbortError") return { status: "ABORTED" };
    if (!navigator.onLine || err instanceof TypeError) {
      return { status: "NO_CONNECTION" };
    }
    return { status: "ERROR", message: err.message || "Unable to search YouTube." };
  }
}

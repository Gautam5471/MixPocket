import { getFallbackCoverForId } from "./catalog.js";

const JAMENDO_BASE_URL = "https://api.jamendo.com/v3.0/tracks/";
export const JAMENDO_PAGE_SIZE = 20;

function formatLicenseLabel(licenseUrl) {
  const lower = (licenseUrl || "").toLowerCase();
  if (lower.includes("creativecommons.org/licenses/")) {
    const parts = lower.split("creativecommons.org/licenses/")[1].split("/").filter(Boolean);
    const code = parts[0]?.toUpperCase();
    const version = parts[1];
    if (code) return version ? `CC ${code} ${version}` : `CC ${code}`;
  }
  return "Creative Commons";
}

function mapJamendoTrack(obj) {
  const rawId = String(obj.id || "").trim();
  const title = String(obj.name || "").trim();
  const artist = String(obj.artist_name || "").trim() || "Unknown Artist";
  const streamUrl = String(obj.audio || "").trim();
  if (!rawId || !title || !streamUrl) return null;

  const durationSec = Math.max(0, Number(obj.duration || 0));
  const imageUrl = String(obj.image || "").trim() || null;
  const rawDownloadUrl = String(obj.audiodownload || "").trim();
  const downloadAllowed = Boolean(obj.audiodownload_allowed) &&
    (rawDownloadUrl.startsWith("https://") || rawDownloadUrl.startsWith("http://"));

  const licenseUrl = String(obj.license_ccurl || "").trim() || "https://www.jamendo.com/legal/licenses";
  const licenseName = formatLicenseLabel(licenseUrl);

  const rawGenre = obj.musicinfo?.tags?.genres?.[0] ? String(obj.musicinfo.tags.genres[0]).trim() : "";
  const genre = rawGenre ? rawGenre.charAt(0).toUpperCase() + rawGenre.slice(1) : "";

  return {
    id: `jamendo:${rawId}`,
    externalId: rawId,
    source: "JAMENDO",
    title,
    artist,
    genre,
    durationMs: durationSec * 1000,
    fallbackArtwork: getFallbackCoverForId(rawId),
    artworkUrl: imageUrl,
    audioUrl: streamUrl,
    downloadUrl: downloadAllowed ? rawDownloadUrl : null,
    downloadAllowed,
    sourceName: "Jamendo",
    licenseName,
    licenseUrl,
    attributionText: `"${title}" by ${artist} via Jamendo (${licenseName})`,
  };
}

export async function searchJamendoTracks(clientId, query, offset = 0, signal = undefined) {
  if (!clientId) return { status: "NOT_CONFIGURED" };
  const trimmed = (query || "").trim();
  if (!trimmed) return { status: "SUCCESS", tracks: [], hasMore: false, totalCount: 0 };

  const params = new URLSearchParams({
    client_id: clientId,
    format: "json",
    search: trimmed,
    limit: String(JAMENDO_PAGE_SIZE),
    offset: String(offset),
    audioformat: "mp32",
    audiodlformat: "mp32",
    imagesize: "300",
    include: "musicinfo",
  });

  try {
    const resp = await fetch(`${JAMENDO_BASE_URL}?${params.toString()}`, { signal });
    if (!resp.ok) {
      return { status: "ERROR", message: `Jamendo returned HTTP ${resp.status}` };
    }
    const data = await resp.json();
    const code = data?.headers?.code ?? 0;
    if (code !== 0) {
      return { status: "ERROR", message: data?.headers?.error_message || `Jamendo API error (${code})` };
    }
    const fullCount = Number(data?.headers?.results_fullcount || 0);
    const tracks = (data?.results || []).map(mapJamendoTrack).filter(Boolean);
    const nextOffset = offset + tracks.length;
    const hasMore = tracks.length > 0 && (fullCount === 0 || nextOffset < fullCount);
    return { status: "SUCCESS", tracks, hasMore, totalCount: fullCount };
  } catch (err) {
    if (err.name === "AbortError") return { status: "ABORTED" };
    if (!navigator.onLine || err instanceof TypeError) {
      return { status: "NO_CONNECTION" };
    }
    return { status: "ERROR", message: err.message || "Unable to search Jamendo." };
  }
}

export async function fetchJamendoTrackById(clientId, rawJamendoId) {
  if (!clientId || !rawJamendoId) return null;
  const params = new URLSearchParams({
    client_id: clientId,
    format: "json",
    id: String(rawJamendoId),
    audioformat: "mp32",
    audiodlformat: "mp32",
    imagesize: "300",
    include: "musicinfo",
  });
  try {
    const resp = await fetch(`${JAMENDO_BASE_URL}?${params.toString()}`);
    if (!resp.ok) return null;
    const data = await resp.json();
    const first = data?.results?.[0];
    return first ? mapJamendoTrack(first) : null;
  } catch {
    return null;
  }
}

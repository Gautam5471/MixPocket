import { getFallbackCoverForId } from "./catalog.js";
import { putImportedTrack } from "./db.js";

export function isSupportedAudioFile(file) {
  const name = (file?.name || "").toLowerCase();
  const type = (file?.type || "").toLowerCase();
  if (name.endsWith(".mp3") || name.endsWith(".m4a")) return true;
  return ["audio/mpeg", "audio/mp3", "audio/mp4", "audio/x-m4a", "audio/m4a", "audio/aac"].includes(type);
}

function probeAudioDurationMs(blob) {
  return new Promise((resolve) => {
    const url = URL.createObjectURL(blob);
    const audio = new Audio();
    const done = (ms) => {
      URL.revokeObjectURL(url);
      resolve(ms);
    };
    audio.onloadedmetadata = () => {
      const dur = Number.isFinite(audio.duration) ? Math.round(audio.duration * 1000) : 0;
      done(dur);
    };
    audio.onerror = () => done(0);
    audio.src = url;
  });
}

export async function importLocalAudioFile(ownerId, file) {
  if (!isSupportedAudioFile(file)) {
    throw new Error("Unsupported file format. Please select an MP3 or M4A audio file.");
  }
  const id = `local:${crypto.randomUUID ? crypto.randomUUID() : Date.now() + "_" + Math.random().toString(16).slice(2)}`;
  const durationMs = await probeAudioDurationMs(file);
  const title = file.name.replace(/\.[^.]+$/, "").trim() || "Imported Audio";
  const record = {
    id,
    ownerId,
    title,
    artist: "Local Audio",
    genre: "Local",
    durationMs,
    mimeType: file.type || (file.name.toLowerCase().endsWith(".mp3") ? "audio/mpeg" : "audio/mp4"),
    fallbackArtwork: getFallbackCoverForId(id),
    artworkUrl: null,
    source: "LOCAL",
    sourceName: "Local File",
    licenseName: "Personal Audio",
    licenseUrl: "",
    attributionText: `${title} — Imported local audio`,
    downloadAllowed: false,
    blob: file,
    addedAt: Date.now(),
  };

  try {
    await putImportedTrack(record);
  } catch (err) {
    if (err?.name === "QuotaExceededError") {
      throw new Error("Browser storage quota exceeded. Remove unused downloads or imported files.");
    }
    throw err;
  }
  return record;
}

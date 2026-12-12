import { WEB_CONFIG as FALLBACK_CONFIG } from "../config.example.js";

let cachedConfig = null;

export async function loadWebConfig() {
  if (cachedConfig) return cachedConfig;
  try {
    const mod = await import("../config.js");
    const cfg = mod.WEB_CONFIG || {};
    cachedConfig = {
      jamendoClientId: (cfg.jamendoClientId || "").trim(),
      youtubeApiKey: (cfg.youtubeApiKey || "").trim(),
      firebase: {
        apiKey: (cfg.firebase?.apiKey || "").trim(),
        authDomain: (cfg.firebase?.authDomain || FALLBACK_CONFIG.firebase.authDomain).trim(),
        projectId: (cfg.firebase?.projectId || FALLBACK_CONFIG.firebase.projectId).trim(),
        appId: (cfg.firebase?.appId || "").trim(),
      },
    };
  } catch {
    cachedConfig = {
      jamendoClientId: "",
      youtubeApiKey: "",
      firebase: { ...FALLBACK_CONFIG.firebase },
    };
  }
  return cachedConfig;
}

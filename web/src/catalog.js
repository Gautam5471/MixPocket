const CC_BY_4_URL = "https://creativecommons.org/licenses/by/4.0/";
const INCOMPETECH_SOURCE = "Incompetech (incompetech.com)";
const SOUNDHELIX_SOURCE = "SoundHelix (soundhelix.com)";

function svgDataUri(svgInner) {
  const full = `<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 240 240">${svgInner}</svg>`;
  return `data:image/svg+xml;utf8,${encodeURIComponent(full)}`;
}

export const COVER_DATA_URIS = {
  carefree: svgDataUri(
    `<rect width="240" height="240" fill="#F59E0B"/><path d="M0,130 Q60,90 120,130 T240,130 L240,240 L0,240 Z" fill="#FBBF24"/><path d="M0,180 Q60,150 120,180 T240,180 L240,240 L0,240 Z" fill="#D97706"/><circle cx="165" cy="65" r="32" fill="#FEF3C7"/>`
  ),
  life_of_riley: svgDataUri(
    `<rect width="240" height="240" fill="#059669"/><polygon points="0,0 240,0 120,120" fill="#10B981"/><circle cx="120" cy="120" r="54" fill="#34D399"/><circle cx="120" cy="120" r="24" fill="#065F46"/>`
  ),
  lobby_time: svgDataUri(
    `<rect width="240" height="240" fill="#7C2D12"/><rect x="30" y="30" width="180" height="180" fill="#EA580C"/><rect x="60" y="60" width="120" height="120" fill="#FB923C"/><circle cx="120" cy="120" r="28" fill="#FFEDD5"/>`
  ),
  backed_vibes: svgDataUri(
    `<rect width="240" height="240" fill="#1E1B4B"/><polygon points="0,140 240,60 240,240 0,240" fill="#4F46E5"/><circle cx="75" cy="85" r="35" fill="#818CF8"/><circle cx="165" cy="165" r="20" fill="#E0E7FF"/>`
  ),
  fretless: svgDataUri(
    `<rect width="240" height="240" fill="#831843"/><path d="M0,120 Q60,40 120,120 T240,120 L240,240 L0,240 Z" fill="#DB2777"/><path d="M0,170 Q60,120 120,170 T240,170 L240,240 L0,240 Z" fill="#F472B6"/><polygon points="120,70 145,115 95,115" fill="#FCE7F3"/>`
  ),
  floating_cities: svgDataUri(
    `<rect width="240" height="240" fill="#0C4A6E"/><polygon points="24,140 90,80 160,120 216,60 216,216 24,216" fill="#0284C7"/><polygon points="24,170 100,125 170,155 216,110 216,216 24,216" fill="#38BDF8"/><circle cx="65" cy="65" r="22" fill="#E0F2FE"/>`
  ),
  deliberate_thought: svgDataUri(
    `<rect width="240" height="240" fill="#3B0764"/><circle cx="120" cy="120" r="80" fill="#7E22CE"/><circle cx="120" cy="120" r="48" fill="#A855F7"/><circle cx="120" cy="120" r="18" fill="#F3E8FF"/>`
  ),
  impact_moderato: svgDataUri(
    `<rect width="240" height="240" fill="#134E4A"/><polygon points="0,240 240,0 240,240" fill="#0D9488"/><rect x="50" y="50" width="80" height="80" fill="#2DD4BF"/><circle cx="140" cy="140" r="26" fill="#CCFBF1"/>`
  ),
  space_jazz: svgDataUri(
    `<rect width="240" height="240" fill="#0F172A"/><polygon points="0,120 120,0 240,120 120,240" fill="#06B6D4"/><polygon points="45,120 120,45 195,120 120,195" fill="#22D3EE"/><circle cx="120" cy="120" r="22" fill="#ECFEFF"/>`
  ),
  harbor_pulse: svgDataUri(
    `<rect width="240" height="240" fill="#111827"/><polygon points="30,190 70,70 110,190" fill="#14B8A6"/><polygon points="85,190 135,50 185,190" fill="#2DD4BF"/><polygon points="140,190 180,95 220,190" fill="#99F6E4"/>`
  ),
};

const FALLBACK_LIST = Object.values(COVER_DATA_URIS);

export function getFallbackCoverForId(id) {
  let hash = 0;
  for (let i = 0; i < id.length; i++) {
    hash = ((hash << 5) - hash + id.charCodeAt(i)) | 0;
  }
  return FALLBACK_LIST[Math.abs(hash) % FALLBACK_LIST.length];
}

export const DEMO_TRACKS = [
  {
    id: "carefree",
    title: "Carefree",
    artist: "Kevin MacLeod",
    genre: "Acoustic",
    durationMs: 205000,
    fallbackArtwork: COVER_DATA_URIS.carefree,
    artworkUrl: null,
    audioUrl: "https://incompetech.com/music/royalty-free/mp3-royaltyfree/Carefree.mp3",
    downloadUrl: "https://incompetech.com/music/royalty-free/mp3-royaltyfree/Carefree.mp3",
    downloadAllowed: true,
    source: "DEMO",
    sourceName: INCOMPETECH_SOURCE,
    licenseName: "CC BY 4.0",
    licenseUrl: CC_BY_4_URL,
    attributionText: "\"Carefree\" Kevin MacLeod (incompetech.com) — Licensed under Creative Commons: By Attribution 4.0 License",
  },
  {
    id: "life_of_riley",
    title: "Life of Riley",
    artist: "Kevin MacLeod",
    genre: "Acoustic",
    durationMs: 235000,
    fallbackArtwork: COVER_DATA_URIS.life_of_riley,
    artworkUrl: null,
    audioUrl: "https://incompetech.com/music/royalty-free/mp3-royaltyfree/Life%20of%20Riley.mp3",
    downloadUrl: "https://incompetech.com/music/royalty-free/mp3-royaltyfree/Life%20of%20Riley.mp3",
    downloadAllowed: true,
    source: "DEMO",
    sourceName: INCOMPETECH_SOURCE,
    licenseName: "CC BY 4.0",
    licenseUrl: CC_BY_4_URL,
    attributionText: "\"Life of Riley\" Kevin MacLeod (incompetech.com) — Licensed under Creative Commons: By Attribution 4.0 License",
  },
  {
    id: "lobby_time",
    title: "Lobby Time",
    artist: "Kevin MacLeod",
    genre: "Jazz",
    durationMs: 193000,
    fallbackArtwork: COVER_DATA_URIS.lobby_time,
    artworkUrl: null,
    audioUrl: "https://incompetech.com/music/royalty-free/mp3-royaltyfree/Lobby%20Time.mp3",
    downloadUrl: "https://incompetech.com/music/royalty-free/mp3-royaltyfree/Lobby%20Time.mp3",
    downloadAllowed: true,
    source: "DEMO",
    sourceName: INCOMPETECH_SOURCE,
    licenseName: "CC BY 4.0",
    licenseUrl: CC_BY_4_URL,
    attributionText: "\"Lobby Time\" Kevin MacLeod (incompetech.com) — Licensed under Creative Commons: By Attribution 4.0 License",
  },
  {
    id: "backed_vibes",
    title: "Backed Vibes Clean",
    artist: "Kevin MacLeod",
    genre: "Jazz",
    durationMs: 228000,
    fallbackArtwork: COVER_DATA_URIS.backed_vibes,
    artworkUrl: null,
    audioUrl: "https://incompetech.com/music/royalty-free/mp3-royaltyfree/Backed%20Vibes%20Clean.mp3",
    downloadUrl: "https://incompetech.com/music/royalty-free/mp3-royaltyfree/Backed%20Vibes%20Clean.mp3",
    downloadAllowed: true,
    source: "DEMO",
    sourceName: INCOMPETECH_SOURCE,
    licenseName: "CC BY 4.0",
    licenseUrl: CC_BY_4_URL,
    attributionText: "\"Backed Vibes Clean\" Kevin MacLeod (incompetech.com) — Licensed under Creative Commons: By Attribution 4.0 License",
  },
  {
    id: "fretless",
    title: "Fretless",
    artist: "Kevin MacLeod",
    genre: "Jazz",
    durationMs: 336000,
    fallbackArtwork: COVER_DATA_URIS.fretless,
    artworkUrl: null,
    audioUrl: "https://incompetech.com/music/royalty-free/mp3-royaltyfree/Fretless.mp3",
    downloadUrl: "https://incompetech.com/music/royalty-free/mp3-royaltyfree/Fretless.mp3",
    downloadAllowed: true,
    source: "DEMO",
    sourceName: INCOMPETECH_SOURCE,
    licenseName: "CC BY 4.0",
    licenseUrl: CC_BY_4_URL,
    attributionText: "\"Fretless\" Kevin MacLeod (incompetech.com) — Licensed under Creative Commons: By Attribution 4.0 License",
  },
  {
    id: "floating_cities",
    title: "Floating Cities",
    artist: "Kevin MacLeod",
    genre: "Ambient",
    durationMs: 184000,
    fallbackArtwork: COVER_DATA_URIS.floating_cities,
    artworkUrl: null,
    audioUrl: "https://incompetech.com/music/royalty-free/mp3-royaltyfree/Floating%20Cities.mp3",
    downloadUrl: "https://incompetech.com/music/royalty-free/mp3-royaltyfree/Floating%20Cities.mp3",
    downloadAllowed: true,
    source: "DEMO",
    sourceName: INCOMPETECH_SOURCE,
    licenseName: "CC BY 4.0",
    licenseUrl: CC_BY_4_URL,
    attributionText: "\"Floating Cities\" Kevin MacLeod (incompetech.com) — Licensed under Creative Commons: By Attribution 4.0 License",
  },
  {
    id: "deliberate_thought",
    title: "Deliberate Thought",
    artist: "Kevin MacLeod",
    genre: "Ambient",
    durationMs: 177000,
    fallbackArtwork: COVER_DATA_URIS.deliberate_thought,
    artworkUrl: null,
    audioUrl: "https://incompetech.com/music/royalty-free/mp3-royaltyfree/Deliberate%20Thought.mp3",
    downloadUrl: "https://incompetech.com/music/royalty-free/mp3-royaltyfree/Deliberate%20Thought.mp3",
    downloadAllowed: true,
    source: "DEMO",
    sourceName: INCOMPETECH_SOURCE,
    licenseName: "CC BY 4.0",
    licenseUrl: CC_BY_4_URL,
    attributionText: "\"Deliberate Thought\" Kevin MacLeod (incompetech.com) — Licensed under Creative Commons: By Attribution 4.0 License",
  },
  {
    id: "impact_moderato",
    title: "Impact Moderato",
    artist: "Kevin MacLeod",
    genre: "Ambient",
    durationMs: 76000,
    fallbackArtwork: COVER_DATA_URIS.impact_moderato,
    artworkUrl: null,
    audioUrl: "https://incompetech.com/music/royalty-free/mp3-royaltyfree/Impact%20Moderato.mp3",
    downloadUrl: "https://incompetech.com/music/royalty-free/mp3-royaltyfree/Impact%20Moderato.mp3",
    downloadAllowed: true,
    source: "DEMO",
    sourceName: INCOMPETECH_SOURCE,
    licenseName: "CC BY 4.0",
    licenseUrl: CC_BY_4_URL,
    attributionText: "\"Impact Moderato\" Kevin MacLeod (incompetech.com) — Licensed under Creative Commons: By Attribution 4.0 License",
  },
  {
    id: "space_jazz",
    title: "Space Jazz",
    artist: "Kevin MacLeod",
    genre: "Electronic",
    durationMs: 370000,
    fallbackArtwork: COVER_DATA_URIS.space_jazz,
    artworkUrl: null,
    audioUrl: "https://incompetech.com/music/royalty-free/mp3-royaltyfree/Space%20Jazz.mp3",
    downloadUrl: "https://incompetech.com/music/royalty-free/mp3-royaltyfree/Space%20Jazz.mp3",
    downloadAllowed: true,
    source: "DEMO",
    sourceName: INCOMPETECH_SOURCE,
    licenseName: "CC BY 4.0",
    licenseUrl: CC_BY_4_URL,
    attributionText: "\"Space Jazz\" Kevin MacLeod (incompetech.com) — Licensed under Creative Commons: By Attribution 4.0 License",
  },
  {
    id: "harbor_pulse",
    title: "Harbor Pulse (Song 1)",
    artist: "Thomas Schuerger",
    genre: "Electronic",
    durationMs: 373000,
    fallbackArtwork: COVER_DATA_URIS.harbor_pulse,
    artworkUrl: null,
    audioUrl: "https://www.soundhelix.com/examples/mp3/SoundHelix-Song-1.mp3",
    downloadUrl: "https://www.soundhelix.com/examples/mp3/SoundHelix-Song-1.mp3",
    downloadAllowed: true,
    source: "DEMO",
    sourceName: SOUNDHELIX_SOURCE,
    licenseName: "Free Demo Audio",
    licenseUrl: "https://www.soundhelix.com/audio-examples",
    attributionText: "\"SoundHelix Song 1\" by Thomas Schuerger (soundhelix.com) — Free algorithmic demo audio",
  },
];

const BY_ID = new Map(DEMO_TRACKS.map((t) => [t.id, t]));

export function getDemoTrackById(id) {
  return BY_ID.get(id) || null;
}

export function searchDemoTracks(query) {
  const q = (query || "").trim().toLowerCase();
  if (!q) return DEMO_TRACKS;
  return DEMO_TRACKS.filter(
    (t) =>
      t.title.toLowerCase().includes(q) ||
      t.artist.toLowerCase().includes(q) ||
      t.genre.toLowerCase().includes(q)
  );
}

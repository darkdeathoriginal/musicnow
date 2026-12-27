// Format selection, ported from Raganork-MD (plugins/utils/yt-engine.js and yt.js),
// Copyright (C) 2021-2026 Sourav K (souravkl11). Changed for MusicNow in December 2026.
// GPL-3.0 with additional terms; see the LICENSE and NOTICE files.

const VIDEO_QUALITIES = ["4320p", "2160p", "1440p", "1080p", "720p", "480p", "360p", "240p", "144p"];
const AUDIO_QUALITIES = ["AUDIO_QUALITY_HIGH", "AUDIO_QUALITY_MEDIUM", "AUDIO_QUALITY_LOW"];

export const extOf = (mime = "") => (mime.includes("webm") ? "webm" : mime.startsWith("audio/") ? "m4a" : "mp4");

/** "720p60" and "720p" are both 720p. */
export const labelOf = (format) => {
  const height = /^(\d+)p/.exec(format.qualityLabel || "")?.[1];
  return height ? `${height}p` : undefined;
};

function nearest(wanted, available, order) {
  if (available.includes(wanted)) return wanted;
  const at = order.indexOf(wanted);
  if (at === -1) return available[0];
  return (
    order.slice(at + 1).find((q) => available.includes(q)) ||
    order.slice(0, at).reverse().find((q) => available.includes(q))
  );
}

function codecRank(mime = "") {
  if (mime.includes("avc1")) return 0;
  if (mime.includes("vp9") || mime.includes("vp09")) return 1;
  if (mime.includes("av01")) return 2;
  return 3;
}

export function pickVideo(formats, wanted = "360p") {
  const all = formats.filter((f) => f.hasVideo);
  const sdr = all.filter((f) => !f.isHdr);
  const pool = sdr.length ? sdr : all;
  const label = nearest(wanted, [...new Set(pool.map(labelOf).filter(Boolean))], VIDEO_QUALITIES);
  if (!label) return undefined;
  return pool
    .filter((f) => labelOf(f) === label)
    .sort((a, b) => codecRank(a.mimeType) - codecRank(b.mimeType) || (b.bitrate || 0) - (a.bitrate || 0))[0];
}

function audioPool(formats) {
  const all = formats.filter((f) => f.hasAudio && !f.hasVideo);
  const original = all.filter((f) => f.isOriginal !== false && !f.isDrc);
  return original.length ? original : all;
}

/** AAC in an m4a file: plays everywhere and can carry cover art. */
export function pickAudio(formats, wanted = "AUDIO_QUALITY_MEDIUM") {
  const everything = audioPool(formats);
  const aac = everything.filter((f) => f.mimeType?.includes("mp4a"));
  const pool = aac.length ? aac : everything;
  const quality = nearest(wanted, [...new Set(pool.map((f) => f.audioQuality).filter(Boolean))], AUDIO_QUALITIES);
  const byBitrate = (a, b) => (b.bitrate || 0) - (a.bitrate || 0);
  return pool.filter((f) => !quality || f.audioQuality === quality).sort(byBitrate)[0];
}

/** Highest-quality track, preferring Opus. */
export function pickBestAudio(formats) {
  const tier = (f) =>
    AUDIO_QUALITIES.includes(f.audioQuality) ? AUDIO_QUALITIES.indexOf(f.audioQuality) : AUDIO_QUALITIES.length;
  const opus = (f) => Number(/opus/i.test(f.mimeType || ""));
  return audioPool(formats).sort(
    (a, b) => opus(b) - opus(a) || tier(a) - tier(b) || (b.bitrate || 0) - (a.bitrate || 0),
  )[0];
}

/** What the quality sheet offers, best video first. Sizes include the audio track. */
export function qualityOptions(formats) {
  const height = (label) => parseInt(label, 10);
  const labels = [...new Set(formats.filter((f) => f.hasVideo).map(labelOf).filter(Boolean))];
  const aac = pickAudio(formats);
  const best = pickBestAudio(formats);
  const video = labels
    .sort((a, b) => height(b) - height(a))
    .map((quality) => {
      const format = pickVideo(formats, quality);
      const webm = extOf(format.mimeType) === "webm";
      const audio = webm ? best : aac;
      const size = format.size && audio?.size ? format.size + audio.size : 0;
      return { kind: "video", quality, size, container: webm ? "WebM" : "MP4" };
    });
  const audio = [];
  if (aac?.mimeType.includes("mp4a")) audio.push({ kind: "m4a", quality: null, size: aac.size, container: "M4A" });
  if (/opus/i.test(best?.mimeType || "")) audio.push({ kind: "opus", quality: null, size: best.size, container: "Opus" });
  return { audio, video };
}

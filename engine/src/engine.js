// MusicNow YouTube engine.
//
// Ported in December 2026 from Raganork-MD (plugins/utils/yt-engine.js and yt-auth.js),
// Copyright (C) 2021-2026 Sourav K (souravkl11), https://github.com/souravkl11/raganork-md
// Changed for MusicNow: runs in an Android WebView (or Node for tests) behind a small `host`
// interface, reports progress, can be cancelled, and pairs audio with the video's container so
// Android's own muxer can join the tracks without ffmpeg. The original's BotGuard token generation
// is left out on purpose: when YouTube asks for proof of a real person, the person signs in.
//
// Free software under version 3 of the GNU General Public License with additional terms.
// See the LICENSE and NOTICE files.

import * as yt from "youtubei.js";
import { SabrStream } from "googlevideo/sabr-stream";
import { buildSabrFormat, EnabledTrackTypes } from "googlevideo/utils";
import { extOf, labelOf, pickAudio, pickBestAudio, pickVideo, qualityOptions } from "./formats.js";

const DEVICE_FIELDS = ["deviceMake", "deviceModel", "osName", "osVersion"];
const INNERTUBE_TTL_MS = 30 * 60 * 1000;
const INFO_TTL_MS = 2 * 60 * 1000;
const PROGRESS_INTERVAL_MS = 250;
const MAX_STALLED_REQUESTS = 5;
const TV_PROFILE = {
  clientVersion: "7.20260707.07.00",
  userAgent:
    "Mozilla/5.0 (SMART-TV; Linux; Tizen 2.4.0) AppleWebKit/538.1 (KHTML, like Gecko) Version/2.4.0 TV Safari/538.1",
  deviceMake: "Samsung",
  deviceModel: "UKS9800",
  osName: "Tizen",
  osVersion: "2.4.0",
};

/**
 * @param host {{
 *   fetch: typeof fetch,
 *   openSink: (name: string) => { write(chunk: Uint8Array): void | Promise<void>, close(): void | Promise<void> },
 *   removeFile: (name: string) => void,
 *   loadCredentials: () => object | null,
 *   saveCredentials: (credentials: object | null) => void,
 * }}
 */
export function createEngine(host) {
  yt.Parser.setParserErrorHandler(() => {});
  yt.Platform.load({
    ...yt.Platform.shim,
    // the host's fetch may set User-Agent and Origin, which youtubei.js only sends in server mode
    server: true,
    fetch: host.fetch,
    eval: (data) => new Function(typeof data === "string" ? data : data.output)(),
  });

  const timed = (url, ms, init = {}) => host.fetch(url, { ...init, signal: AbortSignal.timeout(ms) });

  // ---- Innertube sessions ----

  const cache = new yt.UniversalCache(false);
  const innertubes = new Map();

  /** Signed in, requests go out as the TV app the sign-in belongs to; otherwise as the website. */
  function innertubeFor(credentials = null) {
    const key = credentials ? "auth" : "anon";
    const hit = innertubes.get(key);
    if (hit && Date.now() - hit.at < INNERTUBE_TTL_MS) return hit.promise;

    const promise = (async () => {
      const innertube = await yt.Innertube.create({
        cache,
        fetch: host.fetch,
        generate_session_locally: true,
        retrieve_player: true,
        client_type: yt.Constants.CLIENTS[credentials ? "TV" : "WEB"].NAME,
        user_agent: credentials ? TV_PROFILE.userAgent : undefined,
      });
      if (credentials) {
        Object.assign(innertube.session.context.client, TV_PROFILE);
        innertube.session.on("update-credentials", ({ credentials: fresh }) => host.saveCredentials(fresh));
        await innertube.session.signIn(credentials);
      }
      return innertube;
    })();
    innertubes.set(key, { at: Date.now(), promise });
    promise.catch(() => innertubes.delete(key));
    return promise;
  }

  /** Turns whatever went wrong into an error with a code the app has a message for. */
  async function withCodes(credentials, task) {
    try {
      return await task();
    } catch (err) {
      if (err.code) throw err;
      if (isIpBlock(err)) throw coded("IP_BLOCKED", err.message);
      if (isBotCheck(err)) throw coded(credentials ? "SIGNIN_CHECK" : "LOGIN_REQUIRED", err.message);
      throw coded(codeOf(err.message), err.message);
    }
  }

  async function playerResponse(innertube, videoId) {
    const info = await innertube.getBasicInfo(videoId);
    const page = Array.isArray(info.page) ? info.page[0] : info.page;
    const status = page?.playability_status;
    if (status?.status !== "OK") {
      throw new Error(`${status?.status || "UNPLAYABLE"}${status?.reason ? ` (${status.reason})` : ""}`);
    }
    return { info, page };
  }

  async function fillMetadata(value) {
    if (value.title !== "Unknown" && value.author) return value;
    try {
      const watch = `https://www.youtube.com/watch?v=${value.id}`;
      const res = await timed(`https://www.youtube.com/oembed?format=json&url=${encodeURIComponent(watch)}`, 10000);
      if (res.ok) {
        const data = await res.json();
        if (value.title === "Unknown") value.title = data.title || value.title;
        value.author ||= data.author_name;
      }
    } catch (_) {}
    return value;
  }

  // ---- public API ----

  const infoCache = new Map();

  async function getInfo(videoId) {
    const hit = infoCache.get(videoId);
    if (hit && Date.now() - hit.at < INFO_TTL_MS) return hit.value;
    const credentials = host.loadCredentials();
    const value = await withCodes(credentials, async () => {
      const { info, page } = await playerResponse(await innertubeFor(credentials), videoId);
      return describe(info, page, videoId);
    });
    await fillMetadata(value);
    value.options = qualityOptions(value.formats);
    delete value.formats;
    infoCache.set(videoId, { at: Date.now(), value });
    if (infoCache.size > 50) infoCache.delete(infoCache.keys().next().value);
    return value;
  }

  const jobs = new Map();

  /**
   * Downloads the raw track files. kind: "m4a" (AAC audio), "opus" (best audio) or "video".
   * onProgress receives { received, total } in bytes.
   */
  async function download({ jobId, videoId, kind, quality }, onProgress = () => {}) {
    const job = { cancelled: false, stream: null };
    jobs.set(jobId, job);
    try {
      const credentials = host.loadCredentials();
      return await withCodes(credentials, () =>
        sabrDownload(credentials, { jobId, videoId, kind, quality }, job, onProgress),
      );
    } finally {
      jobs.delete(jobId);
    }
  }

  function cancel(jobId) {
    const job = jobs.get(jobId);
    if (!job) return;
    job.cancelled = true;
    job.stream?.abort().catch(() => {});
  }

  async function sabrDownload(credentials, { jobId, videoId, kind, quality }, job, onProgress) {
    const assertActive = () => {
      if (job.cancelled) throw coded("CANCELLED", "cancelled");
    };
    assertActive();
    const innertube = await innertubeFor(credentials);

    const loadPlayer = async () => {
      const { info, page } = await playerResponse(innertube, videoId);
      if (info.basic_info?.is_live) throw coded("LIVE", "live stream");
      const url = page.streaming_data?.server_abr_streaming_url;
      const ustreamer =
        page.player_config?.media_common_config?.media_ustreamer_request_config?.video_playback_ustreamer_config;
      if (!url || !ustreamer) throw new Error("no SABR stream in the player response");
      return {
        info,
        page,
        serverAbrStreamingUrl: await innertube.session.player.decipher(url),
        videoPlaybackUstreamerConfig: ustreamer,
      };
    };

    const player = await loadPlayer();
    const formats = player.page.streaming_data.adaptive_formats.map(buildSabrFormat);
    const videoFormat = kind === "video" ? pickVideo(formats, quality) : undefined;
    if (kind === "video" && !videoFormat) throw new Error("no video format");
    const webm = videoFormat && extOf(videoFormat.mimeType) === "webm";
    const audioFormat = kind === "opus" || webm ? pickBestAudio(formats) : pickAudio(formats);
    if (!audioFormat) throw new Error("no audio format");

    const context = innertube.session.context.client;
    const stream = new SabrStream({
      videoId,
      formats,
      serverAbrStreamingUrl: player.serverAbrStreamingUrl,
      videoPlaybackUstreamerConfig: player.videoPlaybackUstreamerConfig,
      clientInfo: {
        clientName: parseInt(yt.Constants.CLIENT_NAME_IDS[context.clientName]),
        clientVersion: context.clientVersion,
        ...Object.fromEntries(DEVICE_FIELDS.filter((f) => context[f]).map((f) => [f, context[f]])),
      },
      fetchFunction: (url, init) => innertube.session.http.fetch(url, init),
      callbacks: {
        onReloadPlayerResponse: async () => {
          const { serverAbrStreamingUrl, videoPlaybackUstreamerConfig } = await loadPlayer();
          return { serverAbrStreamingUrl, videoPlaybackUstreamerConfig };
        },
      },
    });
    job.stream = stream;

    // Without proof of a real person YouTube serves about a minute of media, then stops.
    // Ask for a sign-in right away instead of retrying.
    let refused = null;
    let stalledRequests = 0;
    stream.on("streamProtectionStatusUpdate", ({ status }) => {
      stalledRequests = status === 2 ? stalledRequests + 1 : 0;
      if (refused || (status !== 3 && stalledRequests < MAX_STALLED_REQUESTS)) return;
      refused = coded(credentials ? "SIGNIN_CHECK" : "LOGIN_REQUIRED", `stream refused (protection status ${status})`);
      stream.abort().catch(() => {});
    });

    const sizeOf = (format) => Number(format?.contentLength) || 0;
    const total = sizeOf(audioFormat) + sizeOf(videoFormat);
    let received = 0;
    let lastReport = 0;
    const report = (bytes) => {
      received += bytes;
      stalledRequests = 0;
      const now = Date.now();
      if (now - lastReport < PROGRESS_INTERVAL_MS) return;
      lastReport = now;
      onProgress({ received, total });
    };

    const audioFile = `${jobId}_a.${extOf(audioFormat.mimeType)}`;
    const videoFile = videoFormat ? `${jobId}_v.${extOf(videoFormat.mimeType)}` : null;
    try {
      assertActive();
      const { audioStream, videoStream } = await stream.start({
        audioFormat,
        videoFormat,
        enabledTrackTypes: videoFormat ? EnabledTrackTypes.VIDEO_AND_AUDIO : EnabledTrackTypes.AUDIO_ONLY,
      });
      const [audioBytes, videoBytes] = await Promise.all([
        drain(audioStream, host.openSink(audioFile), report),
        videoFile ? drain(videoStream, host.openSink(videoFile), report) : 0,
      ]);
      assertActive();
      assertComplete("audio", audioBytes, sizeOf(audioFormat));
      if (videoFile) assertComplete("video", videoBytes, sizeOf(videoFormat));
      onProgress({ received, total: received });
    } catch (err) {
      stream.abort().catch(() => {});
      for (const file of [audioFile, videoFile]) if (file) host.removeFile(file);
      assertActive();
      throw refused || err;
    }

    const info = await fillMetadata(describe(player.info, player.page, videoId));
    return {
      audioFile,
      audioMime: audioFormat.mimeType,
      videoFile,
      videoMime: videoFormat?.mimeType ?? null,
      quality: videoFormat ? labelOf(videoFormat) : null,
      title: info.title,
      author: info.author ?? null,
      thumbnail: info.thumbnail,
      duration: info.duration,
    };
  }

  async function search(query, limit = 25) {
    const innertube = await withCodes(null, () => innertubeFor());
    const res = await withCodes(null, () => innertube.search(query, { type: "video" }));
    return (res.videos || [])
      .filter((v) => v.type === "Video" && v.video_id)
      .slice(0, limit)
      .map((v) => ({
        id: v.video_id,
        title: String(v.title ?? ""),
        duration: v.duration?.text || null,
        thumbnail: `https://i.ytimg.com/vi/${v.video_id}/mqdefault.jpg`,
        views: parseInt(String(v.view_count ?? "").replace(/\D/g, ""), 10) || 0,
        published: v.published ? String(v.published) : null,
        channel: v.author?.name ?? null,
      }));
  }

  /** Device-code sign-in: onCode receives { url, code }; resolves once approved. */
  let loginRunning = null;
  let loginCode = null;
  const codeListeners = new Set();
  function login(onCode) {
    // asking again while a code is waiting for approval shows the same code
    if (loginCode) onCode(loginCode);
    else codeListeners.add(onCode);
    loginRunning ??= (async () => {
      const innertube = await yt.Innertube.create({ cache, fetch: host.fetch, generate_session_locally: true });
      const session = innertube.session;
      await new Promise((resolve, reject) => {
        let timer;
        session.once("auth-pending", (data) => {
          loginCode = { url: data.verification_url, code: data.user_code };
          codeListeners.forEach((listener) => listener(loginCode));
          codeListeners.clear();
          timer = setTimeout(
            () => reject(coded("LOGIN_EXPIRED", "login code expired")),
            ((data.expires_in || 1800) + 15) * 1000,
          );
        });
        session.once("auth", ({ credentials }) => {
          clearTimeout(timer);
          host.saveCredentials(credentials);
          dropSignedIn();
          resolve();
        });
        session.once("auth-error", (err) => {
          clearTimeout(timer);
          reject(err);
        });
        session.signIn().catch(reject);
      });
    })().finally(() => {
      loginRunning = null;
      loginCode = null;
      codeListeners.clear();
    });
    return loginRunning;
  }

  function logout() {
    host.saveCredentials(null);
    dropSignedIn();
  }

  function dropSignedIn() {
    innertubes.delete("auth");
    infoCache.clear();
  }

  return { search, getInfo, download, cancel, login, logout };
}

function coded(code, message) {
  return Object.assign(new Error(message || code), { code });
}

const isBotCheck = (err) => /LOGIN_REQUIRED|not a bot/i.test(err.message);
const isIpBlock = (err) => /youtubei\/v1\/\S* failed with status code 403/i.test(err.message);

function codeOf(message = "") {
  if (/live stream/i.test(message)) return "LIVE";
  if (/AGE_CHECK_REQUIRED|AGE_VERIFICATION_REQUIRED|confirm your age/i.test(message)) return "AGE_RESTRICTED";
  if (/LOGIN_REQUIRED|not a bot/i.test(message)) return "SIGNIN_CHECK";
  if (/private video|video unavailable|has been removed|ERROR \(/i.test(message)) return "UNAVAILABLE";
  return "FAILED";
}

function assertComplete(track, bytes, expected) {
  if (!bytes) throw new Error(`downloaded ${track} stream is empty`);
  // a stream that ends early would otherwise be saved as a silently truncated file
  if (expected && bytes < expected * 0.98) throw new Error(`${track} stream ended early (${bytes} of ${expected} bytes)`);
}

async function drain(stream, sink, report) {
  const reader = stream.getReader();
  let bytes = 0;
  try {
    for (;;) {
      const { done, value } = await reader.read();
      if (done) break;
      await sink.write(value);
      bytes += value.length;
      report(value.length);
    }
  } finally {
    await sink.close();
  }
  return bytes;
}

function describe(info, page, videoId) {
  const basic = {
    ...page?.video_details,
    ...Object.fromEntries(Object.entries(info.basic_info || {}).filter(([, v]) => v != null)),
  };
  const thumbs = basic.thumbnail?.length ? basic.thumbnail : [];
  return {
    id: basic.id || videoId,
    title: basic.title || "Unknown",
    author: basic.author,
    duration: Number(basic.duration) || 0,
    views: Number(basic.view_count) || 0,
    isLive: !!basic.is_live,
    thumbnail:
      [...thumbs].sort((a, b) => (b.width || 0) - (a.width || 0))[0]?.url ||
      `https://i.ytimg.com/vi/${videoId}/hqdefault.jpg`,
    formats: (page?.streaming_data?.adaptive_formats || []).map((f) => ({
      hasVideo: !!f.has_video,
      hasAudio: !!f.has_audio,
      mimeType: f.mime_type,
      qualityLabel: f.quality_label,
      audioQuality: f.audio_quality,
      bitrate: f.bitrate,
      size: Number(f.content_length) || 0,
      isHdr: /hdr/i.test(f.quality_label || ""),
      isDrc: !!f.is_drc,
      isOriginal: f.audio_track ? !!f.audio_track.audio_is_default : true,
    })),
  };
}


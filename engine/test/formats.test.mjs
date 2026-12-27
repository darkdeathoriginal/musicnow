import test from "node:test";
import assert from "node:assert/strict";
import { labelOf, pickAudio, pickBestAudio, pickVideo, qualityOptions } from "../src/formats.js";

const video = (qualityLabel, codec, size = 100, extra = {}) => ({
  hasVideo: true,
  mimeType: codec === "vp9" ? 'video/webm; codecs="vp9"' : `video/mp4; codecs="${codec}"`,
  qualityLabel,
  size,
  bitrate: size,
  ...extra,
});
const aac = { hasAudio: true, mimeType: 'audio/mp4; codecs="mp4a.40.2"', audioQuality: "AUDIO_QUALITY_MEDIUM", bitrate: 128, size: 10 };
const opus = { hasAudio: true, mimeType: 'audio/webm; codecs="opus"', audioQuality: "AUDIO_QUALITY_MEDIUM", bitrate: 140, size: 12 };
const dub = { ...aac, bitrate: 999, isOriginal: false };
const formats = [video("2160p60", "vp9", 900), video("2160p60", "av01.0"), video("1080p", "vp9"), video("1080p", "avc1.64"), video("360p", "avc1.4d"), aac, opus, dub];

test("labels ignore the frame rate", () => assert.equal(labelOf({ qualityLabel: "720p60" }), "720p"));
test("H.264 wins when the quality has it", () => assert.match(pickVideo(formats, "1080p").mimeType, /avc1/));
test("falls back to the next lower quality", () => assert.equal(pickVideo(formats, "720p").qualityLabel, "360p"));
test("HDR is only used when nothing else exists", () =>
  assert.equal(pickVideo([video("1080p", "vp9", 1, { isHdr: true }), video("720p", "avc1")], "1080p").qualityLabel, "720p"));
test("original audio is preferred over dubs", () => assert.equal(pickAudio(formats), aac));
test("best audio is Opus", () => assert.equal(pickBestAudio(formats), opus));
test("menu pairs each video with audio its container can hold", () => {
  const { audio, video } = qualityOptions(formats);
  assert.deepEqual(video.map((v) => [v.quality, v.container, v.size]), [
    ["2160p", "WebM", 912],
    ["1080p", "MP4", 110],
    ["360p", "MP4", 110],
  ]);
  assert.deepEqual(audio.map((a) => a.kind), ["m4a", "opus"]);
});

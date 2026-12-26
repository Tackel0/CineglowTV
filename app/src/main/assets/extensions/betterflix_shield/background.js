"use strict";

const NATIVE_APP = "betterflix_bridge";

let adblockEnabled = true;
let blockPopups = true;
let blockedCount = 0;

// High-impact ad, tracker, VAST/VPAID video ad, and popunder domains
const BLOCKED_DOMAINS = [
  "doubleclick.net",
  "googlesyndication.com",
  "googleadservices.com",
  "google-analytics.com",
  "googletagmanager.com",
  "adservice.google.com",
  "pagead2.googlesyndication.com",
  "adnxs.com",
  "adsrvr.org",
  "amazon-adsystem.com",
  "taboola.com",
  "outbrain.com",
  "criteo.com",
  "criteo.net",
  "pubmatic.com",
  "rubiconproject.com",
  "openx.net",
  "casalemedia.com",
  "moatads.com",
  "scorecardresearch.com",
  "quantserve.com",
  "popads.net",
  "popcash.net",
  "propellerads.com",
  "propellerclick.com",
  "exoclick.com",
  "exosrv.com",
  "realsrv.com",
  "juicyads.com",
  "trafficjunky.net",
  "trafficfactory.biz",
  "adsterra.com",
  "highperformanceformat.com",
  "effectivegatecpm.com",
  "profitablegatecpm.com",
  "hilltopads.net",
  "clickadu.com",
  "clickaine.com",
  "adcash.com",
  "acscdn.com",
  "ad-maven.com",
  "admaven.com",
  "onclkds.com",
  "onclickmax.com",
  "onclickalgo.com",
  "pushame.com",
  "notifpush.com",
  "monetag.com",
  "alwingulla.com",
  "tsyndicate.com",
  "mgid.com",
  "revcontent.com",
  "zedo.com",
  "undertone.com",
  "yieldmo.com",
  "smartadserver.com",
  "spotxchange.com",
  "spotx.tv",
  "springserve.com",
  "imasdk.googleapis.com",
  "vpaid.ads",
  "vidazoo.com",
  "connatix.com",
  "aniview.com",
  "cedexis.com",
  "hotjar.com",
  "fullstory.com",
  "clarity.ms",
  "facebook.net",
  "connect.facebook.net",
  "ads-twitter.com",
  "tiktok.com/i18n/pixel",
  "histats.com",
  "amung.us",
  "statcounter.com",
  "mc.yandex.ru",
  "doubleverify.com",
  "adsafeprotected.com",
  "adform.net",
  "adroll.com",
  "bidswitch.net",
  "bluekai.com",
  "demdex.net",
  "everesttech.net",
  "krxd.net",
  "liadm.com",
  "mathtag.com",
  "media.net",
  "narrative.io",
  "omtrdc.net",
  "pippio.com",
  "rfihub.com",
  "rlcdn.com",
  "sharethrough.com",
  "simpli.fi",
  "tapad.com",
  "teads.tv",
  "triplelift.com",
  "turn.com",
  "w55c.net",
  "yahoo.com/ads",
  "bet365",
  "1xbet",
  "mcclick.net",
  "bidgear.com",
  "galaksion.com",
  "richads.com",
  "evadav.com",
  "kadam.net",
  "rollerads.com",
  "adspyglass.com",
  "tsyndicate.net",
  "mndsrv.com",
  "magsrv.com",
  "a-ads.com",
  "coinzilla.com"
];

const BLOCKED_URL_PATTERNS = [
  /\/ads\/|\/adserver\/|\/adsystem\/|\/popunder|\/popup\.js|\/vast\.xml|\/vmap\.xml/i,
  /[?&](ad_type|ad_tag|vast|vpaid|preroll|midroll)=/i,
  /doubleclick|googlesyndication|popads|propeller|adsterra|exoclick|clickadu/i
];

// Cache request headers per requestId so when headers arrive we know exact Referer/UA/Origin/Cookie
const pendingHeaders = new Map();
const seenMediaUrls = new Set();

function extractHost(url) {
  try {
    return new URL(url).hostname.toLowerCase();
  } catch (e) {
    return "";
  }
}

function isAdRequest(url, resourceType) {
  if (!adblockEnabled) return false;
  if (!url || !url.startsWith("http")) return false;
  // Never block main top-level navigation to avoid locking users out of their own chosen URL
  if (resourceType === "main_frame") return false;

  const host = extractHost(url);
  for (let i = 0; i < BLOCKED_DOMAINS.length; i++) {
    const d = BLOCKED_DOMAINS[i];
    if (host === d || host.endsWith("." + d)) {
      return true;
    }
  }
  for (let i = 0; i < BLOCKED_URL_PATTERNS.length; i++) {
    if (BLOCKED_URL_PATTERNS[i].test(url)) {
      return true;
    }
  }
  return false;
}

function classifyMediaUrl(url, contentType) {
  if (!url || !url.startsWith("http")) return null;
  const cleanUrl = url.split("?")[0].split("#")[0].toLowerCase();
  const ct = (contentType || "").toLowerCase();

  // Ignore small media segments & thumbnails
  if (
    cleanUrl.endsWith(".ts") ||
    cleanUrl.endsWith(".m4s") ||
    cleanUrl.endsWith(".cmfv") ||
    cleanUrl.endsWith(".cmfa") ||
    cleanUrl.endsWith(".jpg") ||
    cleanUrl.endsWith(".jpeg") ||
    cleanUrl.endsWith(".png") ||
    cleanUrl.endsWith(".webp") ||
    cleanUrl.endsWith(".gif") ||
    cleanUrl.includes("init.mp4") ||
    cleanUrl.includes("seg-") ||
    cleanUrl.includes("chunk-")
  ) {
    return null;
  }

  // Subtitles
  if (
    cleanUrl.endsWith(".vtt") ||
    cleanUrl.endsWith(".srt") ||
    cleanUrl.endsWith(".ass") ||
    ct.includes("text/vtt") ||
    ct.includes("subrip")
  ) {
    return {
      kind: "subtitle",
      mimeType: cleanUrl.endsWith(".srt") ? "application/x-subrip" : "text/vtt"
    };
  }

  // HLS playlists
  if (
    cleanUrl.endsWith(".m3u8") ||
    url.toLowerCase().includes(".m3u8?") ||
    ct.includes("mpegurl")
  ) {
    return { kind: "stream", mimeType: "application/x-mpegURL", hint: inferQualityHint(url, "HLS") };
  }

  // DASH manifests
  if (
    cleanUrl.endsWith(".mpd") ||
    url.toLowerCase().includes(".mpd?") ||
    ct.includes("dash+xml")
  ) {
    return { kind: "stream", mimeType: "application/dash+xml", hint: inferQualityHint(url, "DASH") };
  }

  // Direct MP4 / MKV / WebM
  if (
    cleanUrl.endsWith(".mp4") ||
    cleanUrl.endsWith(".mkv") ||
    cleanUrl.endsWith(".webm") ||
    ct.startsWith("video/mp4") ||
    ct.startsWith("video/x-matroska") ||
    ct.startsWith("video/webm")
  ) {
    const format = cleanUrl.endsWith(".mkv") ? "MKV" : (cleanUrl.endsWith(".webm") ? "WEBM" : "MP4");
    return { kind: "stream", mimeType: ct || "video/mp4", hint: inferQualityHint(url, format) };
  }

  return null;
}

function inferQualityHint(url, format) {
  const lower = url.toLowerCase();
  if (lower.includes("2160") || lower.includes("4k") || lower.includes("uhd")) return `4K ${format}`;
  if (lower.includes("1440") || lower.includes("2k")) return `1440p ${format}`;
  if (lower.includes("1080")) return `1080p ${format}`;
  if (lower.includes("720")) return `720p ${format}`;
  if (lower.includes("master") || lower.includes("index") || lower.includes("playlist")) return `Auto ${format}`;
  return format;
}

function notifyNative(payload) {
  try {
    browser.runtime.sendNativeMessage(NATIVE_APP, payload).catch(() => {});
  } catch (e) {
    // Ignore when native listener isn't attached yet
  }
}

function reportMedia(url, classification, headersObj) {
  const key = classification.kind + "|" + url;
  if (seenMediaUrls.has(key)) return;
  seenMediaUrls.add(key);
  if (seenMediaUrls.size > 150) {
    seenMediaUrls.clear();
  }

  if (classification.kind === "stream") {
    notifyNative({
      type: "stream_detected",
      url: url,
      mimeType: classification.mimeType,
      qualityHint: classification.hint || "",
      headers: headersObj || {}
    });
  } else if (classification.kind === "subtitle") {
    notifyNative({
      type: "subtitle_detected",
      url: url,
      mimeType: classification.mimeType,
      label: extractFilename(url)
    });
  }
}

function extractFilename(url) {
  try {
    const path = new URL(url).pathname;
    const file = path.substring(path.lastIndexOf("/") + 1);
    return decodeURIComponent(file || "Untertitel");
  } catch (e) {
    return "Untertitel";
  }
}

// 1. Block ad & tracker requests before they leave the device
browser.webRequest.onBeforeRequest.addListener(
  (details) => {
    if (isAdRequest(details.url, details.type)) {
      blockedCount++;
      notifyNative({ type: "ad_blocked", count: blockedCount, url: details.url });
      return { cancel: true };
    }
    return {};
  },
  { urls: ["<all_urls>"] },
  ["blocking"]
);

// 2. Capture outgoing headers (Referer, Origin, User-Agent, Cookie) for stream handoff
browser.webRequest.onBeforeSendHeaders.addListener(
  (details) => {
    const headersMap = {};
    if (Array.isArray(details.requestHeaders)) {
      for (const h of details.requestHeaders) {
        const lowerName = h.name.toLowerCase();
        if (
          lowerName === "referer" ||
          lowerName === "origin" ||
          lowerName === "user-agent" ||
          lowerName === "cookie" ||
          lowerName === "authorization"
        ) {
          headersMap[h.name] = h.value || "";
        }
      }
    }
    pendingHeaders.set(details.requestId, headersMap);
    if (pendingHeaders.size > 200) {
      const firstKey = pendingHeaders.keys().next().value;
      pendingHeaders.delete(firstKey);
    }

    const byUrl = classifyMediaUrl(details.url, "");
    if (byUrl) {
      reportMedia(details.url, byUrl, headersMap);
    }
  },
  { urls: ["<all_urls>"] },
  ["requestHeaders"]
);

// 3. Also inspect response Content-Type (catches obfuscated stream URLs without .m3u8 extension!)
browser.webRequest.onHeadersReceived.addListener(
  (details) => {
    const headersMap = pendingHeaders.get(details.requestId) || {};
    pendingHeaders.delete(details.requestId);

    if (details.statusCode >= 200 && details.statusCode < 400) {
      let contentType = "";
      if (Array.isArray(details.responseHeaders)) {
        for (const h of details.responseHeaders) {
          if (h.name.toLowerCase() === "content-type") {
            contentType = h.value || "";
            break;
          }
        }
      }
      const cls = classifyMediaUrl(details.url, contentType);
      if (cls) {
        reportMedia(details.url, cls, headersMap);
      }
    }
  },
  { urls: ["<all_urls>"] },
  ["responseHeaders"]
);

// 4. Listen for messages from content.js (DOM <video>/<track> elements)
browser.runtime.onMessage.addListener((msg, sender) => {
  if (!msg || typeof msg !== "object") return;
  if (msg.type === "dom_video" && msg.url) {
    const cls = classifyMediaUrl(msg.url, msg.mimeType || "video/mp4") || {
      kind: "stream",
      mimeType: msg.mimeType || "video/mp4",
      hint: "HTML5"
    };
    const headers = {};
    if (sender && sender.tab && sender.tab.url) {
      headers["Referer"] = sender.tab.url;
    }
    reportMedia(msg.url, cls, headers);
  } else if (msg.type === "dom_subtitle" && msg.url) {
    notifyNative({
      type: "subtitle_detected",
      url: msg.url,
      mimeType: msg.url.toLowerCase().endsWith(".srt") ? "application/x-subrip" : "text/vtt",
      label: msg.label || extractFilename(msg.url),
      language: msg.language || "und"
    });
  } else if (msg.type === "dom_next_episode" && msg.url) {
    notifyNative({
      type: "next_episode_detected",
      url: msg.url,
      label: msg.label || "Nächste Folge"
    });
  } else if (msg.type === "popup_blocked") {
    blockedCount++;
    notifyNative({ type: "popup_blocked", count: blockedCount });
  } else if (msg.type === "get_config") {
    return Promise.resolve({ adblockEnabled, blockPopups });
  }
});

// 5. Connect persistent native port so Kotlin can update adblock/popup toggles & reset per page
try {
  const port = browser.runtime.connectNative(NATIVE_APP);
  port.onMessage.addListener((msg) => {
    if (!msg || typeof msg !== "object") return;
    if (typeof msg.adblockEnabled === "boolean") {
      adblockEnabled = msg.adblockEnabled;
    }
    if (typeof msg.blockPopups === "boolean") {
      blockPopups = msg.blockPopups;
    }
    if (msg.type === "reset_page") {
      seenMediaUrls.clear();
      blockedCount = 0;
    }
  });
} catch (e) {
  // Handled gracefully
}

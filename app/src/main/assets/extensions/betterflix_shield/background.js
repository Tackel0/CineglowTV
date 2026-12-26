"use strict";

const NATIVE_APP = "betterflix_bridge";

let adblockEnabled = true;
let blockPopups = true;
let blockedCount = 0;
let mainPageHost = "";
let nativePort = null;

// Focused high-confidence Ad, Popunder, VAST/VPAID & Redirect networks
// Carefully avoids false positives on video player CDNs and iframe embeds!
const BLOCKED_DOMAINS = [
  "doubleclick.net", "googlesyndication.com", "googleadservices.com",
  "google-analytics.com", "googletagmanager.com", "adservice.google.com",
  "pagead2.googlesyndication.com", "imasdk.googleapis.com",
  "adnxs.com", "adsrvr.org", "amazon-adsystem.com", "taboola.com",
  "outbrain.com", "criteo.com", "criteo.net", "pubmatic.com",
  "rubiconproject.com", "openx.net", "casalemedia.com", "moatads.com",
  "scorecardresearch.com", "quantserve.com", "popads.net", "popcash.net",
  "propellerads.com", "propellerclick.com", "exoclick.com", "exosrv.com",
  "realsrv.com", "juicyads.com", "trafficjunky.net", "trafficfactory.biz",
  "adsterra.com", "highperformanceformat.com", "effectivegatecpm.com",
  "profitablegatecpm.com", "hilltopads.net", "clickadu.com", "clickaine.com",
  "adcash.com", "acscdn.com", "ad-maven.com", "admaven.com", "onclkds.com",
  "onclickmax.com", "onclickalgo.com", "onclickperformance.com",
  "pushame.com", "notifpush.com", "monetag.com", "alwingulla.com",
  "tsyndicate.com", "tsyndicate.net", "mgid.com", "revcontent.com",
  "zedo.com", "undertone.com", "yieldmo.com", "smartadserver.com",
  "spotxchange.com", "spotx.tv", "springserve.com", "vidazoo.com",
  "connatix.com", "aniview.com", "hotjar.com", "fullstory.com",
  "clarity.ms", "histats.com", "amung.us", "statcounter.com",
  "mc.yandex.ru", "doubleverify.com", "adsafeprotected.com", "adform.net",
  "adroll.com", "bidswitch.net", "bluekai.com", "demdex.net",
  "krxd.net", "mathtag.com", "media.net", "omtrdc.net",
  "sharethrough.com", "teads.tv", "triplelift.com", "mcclick.net",
  "bidgear.com", "galaksion.com", "richads.com", "evadav.com",
  "kadam.net", "rollerads.com", "adspyglass.com", "mndsrv.com",
  "magsrv.com", "a-ads.com", "coinzilla.com", "adskeeper.com",
  "adskeeper.co.uk", "popunderjs.com", "popmyads.com", "betteradsystem.com",
  "plugrush.com", "ero-advertising.com", "adxpansion.com", "trafficstars.com",
  "adnium.com", "adtng.com", "crakrevenue.com", "chaturbate.com",
  "stripchat.com", "bongacams.com", "livejasmin.com", "1xbet.com",
  "bet365.com", "melbet.com", "pushwhy.com", "pushnest.com",
  "pushub.net", "pushwelcome.com", "dolohen.com", "deloplen.com",
  "whos.amung.us", "inpagepush.com", "propu.sh", "wpushsdk.com",
  "o333o.com", "cdn4ads.com", "adsupply.com", "exdynsrv.com",
  "syndication.realsrv.com", "a.magsrv.com", "s.magsrv.com",
  "go.onclasrv.com", "go.oclasrv.com", "dtscout.com", "rtbhouse.com"
];

const BLOCKED_URL_PATTERNS = [
  /\/(adserver|adsystem|adservice|popunder|vast\.xml|vmap\.xml|vpaid|preroll|midroll)\b/i,
  /[?&](ad_tag|vast_url|vpaid|popunder)=/i,
  /\b(popads|propellerads|adsterra|exoclick|clickadu|monetag|adcash|admaven|hilltopads|galaksion|trafficjunky|juicyads|mgid|taboola|outbrain|doubleclick|googlesyndication)\b/i,
  /\/(ima3|gpt|adsbygoogle|popunder)\.js/i
];

// Always allow video, subtitle, and well-known player engine assets
const MEDIA_ALLOW_PATTERNS = [
  /\.(m3u8|mpd|mp4|mkv|webm|vtt|srt|ass|ts|m4s|m4v|m4a|aac|opus)(\?|$)/i,
  /(hls\.min|hls\.js|dash\.all|jwplayer|video\.min|videojs|plyr|clappr|artplayer|shaka|dplayer|fluidplayer|subtitle|caption|pass_md5|master\.txt)/i
];

const pendingHeaders = new Map();
const seenMediaUrls = new Set();

function extractHost(url) {
  try {
    return new URL(url).hostname.toLowerCase();
  } catch (e) {
    return "";
  }
}

function isMediaSafeUrl(url) {
  for (let i = 0; i < MEDIA_ALLOW_PATTERNS.length; i++) {
    if (MEDIA_ALLOW_PATTERNS[i].test(url)) return true;
  }
  return false;
}

function isAdRequest(url, resourceType) {
  if (!adblockEnabled) return false;
  if (!url || !url.startsWith("http")) return false;
  if (resourceType === "main_frame") {
    mainPageHost = extractHost(url);
    return false;
  }
  if (isMediaSafeUrl(url)) return false;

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

function classifyMediaUrl(url, contentType, contentLength, statusCode, hasContentRange) {
  if (!url || !url.startsWith("http")) return null;
  const cleanUrl = url.split("?")[0].split("#")[0].toLowerCase();
  const ct = (contentType || "").toLowerCase();

  // Ignore small media segments, images, fonts & stylesheets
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
    cleanUrl.endsWith(".svg") ||
    cleanUrl.endsWith(".css") ||
    cleanUrl.endsWith(".woff2") ||
    cleanUrl.endsWith(".js") ||
    cleanUrl.includes("init.mp4") ||
    cleanUrl.includes("seg-") ||
    cleanUrl.includes("chunk-") ||
    ct.startsWith("image/") ||
    ct.startsWith("font/") ||
    ct.includes("javascript") ||
    ct.includes("text/html") ||
    ct.includes("text/css")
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

  // HLS playlists (including extensionless / obfuscated playlists detected by Content-Type!)
  if (
    cleanUrl.endsWith(".m3u8") ||
    url.toLowerCase().includes(".m3u8?") ||
    cleanUrl.endsWith("/master.txt") ||
    ct.includes("mpegurl") ||
    ct.includes("x-mpegurl") ||
    (url.toLowerCase().includes("m3u8") && ct.includes("text/plain"))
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

  // Direct MP4 / MKV / WebM by extension or video/* Content-Type
  if (
    cleanUrl.endsWith(".mp4") ||
    cleanUrl.endsWith(".mkv") ||
    cleanUrl.endsWith(".webm") ||
    ct.startsWith("video/")
  ) {
    // Ignore tiny preview/ad clips under 400 KB if length is known
    if (contentLength > 0 && contentLength < 400000 && !hasContentRange) {
      return null;
    }
    const format = cleanUrl.endsWith(".mkv") || ct.includes("matroska")
      ? "MKV"
      : (cleanUrl.endsWith(".webm") || ct.includes("webm") ? "WEBM" : "MP4");
    const mime = ct.startsWith("video/") ? ct.split(";")[0].trim() : (format === "MKV" ? "video/x-matroska" : "video/mp4");
    return { kind: "stream", mimeType: mime, hint: inferQualityHint(url, format) };
  }

  // Extensionless tokenized video streams (e.g. CDN serving MP4 as application/octet-stream with 206 Partial Content or > 2MB)
  if (
    (ct.includes("octet-stream") || ct === "") &&
    ((statusCode === 206 && hasContentRange) || contentLength > 2000000)
  ) {
    return { kind: "stream", mimeType: "video/mp4", hint: inferQualityHint(url, "HD Video") };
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
    if (nativePort) {
      nativePort.postMessage(payload);
    } else {
      browser.runtime.sendNativeMessage(NATIVE_APP, payload).catch(() => {});
    }
  } catch (e) {}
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

// 1. Block high-confidence ad, popunder & VAST requests before they hit the network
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

// 2. Capture complete headers (Referer, Origin, User-Agent, Cookie) including iframe origin fallback!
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
    // Fallback Referer from iframe/document URL if header wasn't explicitly populated
    if (!headersMap["Referer"] && !headersMap["referer"]) {
      const ref = details.documentUrl || details.originUrl || "";
      if (ref.startsWith("http")) {
        headersMap["Referer"] = ref;
      }
    }
    pendingHeaders.set(details.requestId, headersMap);
    if (pendingHeaders.size > 300) {
      const firstKey = pendingHeaders.keys().next().value;
      pendingHeaders.delete(firstKey);
    }

    const byUrl = classifyMediaUrl(details.url, "", 0, 200, false);
    if (byUrl) {
      reportMedia(details.url, byUrl, headersMap);
    }
  },
  { urls: ["<all_urls>"] },
  ["requestHeaders"]
);

// 3. Inspect response Content-Type, Content-Length & 206 Partial Content (catches extensionless CDN streams!)
browser.webRequest.onHeadersReceived.addListener(
  (details) => {
    const headersMap = pendingHeaders.get(details.requestId) || {};
    pendingHeaders.delete(details.requestId);

    if (details.statusCode >= 200 && details.statusCode < 400) {
      let contentType = "";
      let contentLength = 0;
      let hasContentRange = false;
      if (Array.isArray(details.responseHeaders)) {
        for (const h of details.responseHeaders) {
          const n = h.name.toLowerCase();
          if (n === "content-type") contentType = h.value || "";
          else if (n === "content-length") contentLength = parseInt(h.value || "0", 10) || 0;
          else if (n === "content-range") hasContentRange = true;
        }
      }
      const cls = classifyMediaUrl(details.url, contentType, contentLength, details.statusCode, hasContentRange);
      if (cls) {
        reportMedia(details.url, cls, headersMap);
      }
    }
  },
  { urls: ["<all_urls>"] },
  ["responseHeaders"]
);

// 4. Forward commands from Kotlin to the active tab's content.js
function sendToActiveTab(commandObj) {
  browser.tabs.query({ active: true }).then((tabs) => {
    for (const tab of tabs) {
      if (tab && tab.id != null) {
        browser.tabs.sendMessage(tab.id, commandObj).catch(() => {});
      }
    }
  }).catch(() => {});
}

// 5. Listen for structured messages from content.js (all frames including embedded video iframes!)
browser.runtime.onMessage.addListener((msg, sender) => {
  if (!msg || typeof msg !== "object") return;
  if (msg.type === "dom_video" && msg.url) {
    const cls = classifyMediaUrl(msg.url, msg.mimeType || "video/mp4", 0, 200, false) || {
      kind: "stream",
      mimeType: msg.mimeType || "video/mp4",
      hint: "HTML5"
    };
    const headers = {};
    if (msg.referer && msg.referer.startsWith("http")) {
      headers["Referer"] = msg.referer;
    } else if (sender && sender.url && sender.url.startsWith("http")) {
      headers["Referer"] = sender.url;
    } else if (sender && sender.tab && sender.tab.url) {
      headers["Referer"] = sender.tab.url;
    }
    if (msg.cookie) {
      headers["Cookie"] = msg.cookie;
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
  } else if (msg.type === "page_catalog") {
    notifyNative(msg);
  } else if (msg.type === "search_status") {
    notifyNative(msg);
  } else if (msg.type === "popup_blocked") {
    blockedCount++;
    notifyNative({ type: "popup_blocked", count: blockedCount });
  } else if (msg.type === "get_config") {
    return Promise.resolve({ adblockEnabled, blockPopups });
  }
});

// 6. Persistent native port for bidirectional Kotlin <-> Extension commands
try {
  nativePort = browser.runtime.connectNative(NATIVE_APP);
  nativePort.onMessage.addListener((msg) => {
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
    } else if (msg.type === "site_search" && msg.query) {
      sendToActiveTab({ type: "perform_site_search", query: String(msg.query) });
    } else if (msg.type === "activate_server" && msg.serverId) {
      sendToActiveTab({ type: "click_server_option", serverId: String(msg.serverId) });
    } else if (msg.type === "scan_all_servers") {
      sendToActiveTab({ type: "scan_all_servers" });
    } else if (msg.type === "trigger_player_play") {
      sendToActiveTab({ type: "trigger_player_play" });
    } else if (msg.type === "rescan_page") {
      sendToActiveTab({ type: "rescan_page" });
    }
  });
} catch (e) {}

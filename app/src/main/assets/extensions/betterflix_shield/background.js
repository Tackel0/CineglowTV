"use strict";

const NATIVE_APP = "betterflix_bridge";

let adblockEnabled = true;
let blockPopups = true;
let blockedCount = 0;
let mainPageHost = "";
let nativePort = null;

// Comprehensive Ad, Tracker, VAST/VPAID, Popunder, Redirect & Crypto-Miner Domain Blocklist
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
  "connatix.com", "aniview.com", "cedexis.com", "hotjar.com",
  "fullstory.com", "clarity.ms", "facebook.net", "connect.facebook.net",
  "ads-twitter.com", "histats.com", "amung.us", "statcounter.com",
  "mc.yandex.ru", "doubleverify.com", "adsafeprotected.com", "adform.net",
  "adroll.com", "bidswitch.net", "bluekai.com", "demdex.net",
  "everesttech.net", "krxd.net", "liadm.com", "mathtag.com", "media.net",
  "narrative.io", "omtrdc.net", "pippio.com", "rfihub.com", "rlcdn.com",
  "sharethrough.com", "simpli.fi", "tapad.com", "teads.tv", "triplelift.com",
  "turn.com", "w55c.net", "mcclick.net", "bidgear.com", "galaksion.com",
  "richads.com", "evadav.com", "kadam.net", "rollerads.com", "adspyglass.com",
  "mndsrv.com", "magsrv.com", "a-ads.com", "coinzilla.com", "adskeeper.com",
  "adskeeper.co.uk", "popunderjs.com", "poperblocker.com", "popmyads.com",
  "betteradsystem.com", "plugrush.com", "ero-advertising.com", "adxpansion.com",
  "trafficstars.com", "adnium.com", "adtng.com", "crakrevenue.com",
  "chaturbate.com", "stripchat.com", "bongacams.com", "livejasmin.com",
  "1xbet.com", "bet365.com", "stake.com", "bc.game", "melbet.com",
  "pushwhy.com", "pushnest.com", "pushub.net", "pushwelcome.com",
  "dolohen.com", "deloplen.com", "whos.amung.us", "yandex.ru",
  "adtrue.com", "adkernel.com", "adsymptotic.com", "bidr.io",
  "contextweb.com", "eyeota.net", "gumgum.com", "indexww.com",
  "lijit.com", "lkqd.net", "loopme.me", "nexage.com", "onetag-sys.com",
  "outbrainimg.com", "presage.io", "pub.network", "rhythmone.com",
  "richaudience.com", "rtbhouse.com", "seedtag.com", "sonobi.com",
  "sovrn.com", "stickyadstv.com", "tremorhub.com", "unruly.co",
  "vidoomy.com", "yieldlab.net", "zemanta.com", "dtscout.com",
  "disable-devtool", "devtools-detector", "fuckadblock", "blockadblock",
  "admiral.com", "getadmiral.com", "inpagepush.com", "in-page-push",
  "propu.sh", "wpushsdk.com", "o333o.com", "cdn4ads.com", "adsupply.com",
  "exdynsrv.com", "syndication.realsrv.com", "a.magsrv.com", "s.magsrv.com",
  "go.onclasrv.com", "go.oclasrv.com", "go.nordvpn.net", "trk.",
  "tracking.", "clicks.", "pop.", "pops.", "ads.", "ad.", "adserver.",
  "banner.", "banners.", "promo.", "affiliate."
];

const BLOCKED_URL_PATTERNS = [
  /\/(ads|adserver|adsystem|adservice|advert|adverts|banner|banners|popunder|popups?|vast|vmap|vpaid|preroll|midroll|sponsor|clicktrack|outclick)\b/i,
  /[?&](ad_type|ad_tag|vast|vpaid|preroll|midroll|popunder|clickid|zoneid|affiliate_id|subid)=/i,
  /\b(popads|propeller|adsterra|exoclick|clickadu|monetag|adcash|admaven|hilltopads|galaksion|trafficjunky|juicyads|mgid|taboola|outbrain|doubleclick|googlesyndication)\b/i,
  /\/(pu|pop|inpage|push)\.min\.js/i,
  /\/(vast|vpaid|ima3|gpt|adsbygoogle)\.js/i
];

// Never block known video/CDN/player patterns even if a heuristic matches
const MEDIA_ALLOW_PATTERNS = [
  /\.(m3u8|mpd|mp4|mkv|webm|vtt|srt|ass|ts|m4s|m4v|m4a|aac|opus)(\?|$)/i,
  /(hls|dash|jwplayer|videojs|plyr|clappr|artplayer|shaka|subtitle|caption)/i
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

function getRootDomain(host) {
  const parts = host.split(".");
  if (parts.length <= 2) return host;
  return parts.slice(-2).join(".");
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
    if (d.endsWith(".")) {
      if (host.startsWith(d) || host.includes("." + d)) return true;
    } else if (host === d || host.endsWith("." + d)) {
      return true;
    }
  }
  for (let i = 0; i < BLOCKED_URL_PATTERNS.length; i++) {
    if (BLOCKED_URL_PATTERNS[i].test(url)) {
      return true;
    }
  }

  // Block suspicious third-party beacon/ping/tracking requests
  if (resourceType === "beacon" || resourceType === "ping") {
    if (mainPageHost && getRootDomain(host) !== getRootDomain(mainPageHost)) {
      return true;
    }
  }

  return false;
}

function classifyMediaUrl(url, contentType) {
  if (!url || !url.startsWith("http")) return null;
  const cleanUrl = url.split("?")[0].split("#")[0].toLowerCase();
  const ct = (contentType || "").toLowerCase();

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

  if (
    cleanUrl.endsWith(".m3u8") ||
    url.toLowerCase().includes(".m3u8?") ||
    url.toLowerCase().includes("m3u8") && ct.includes("text/plain") ||
    ct.includes("mpegurl")
  ) {
    return { kind: "stream", mimeType: "application/x-mpegURL", hint: inferQualityHint(url, "HLS") };
  }

  if (
    cleanUrl.endsWith(".mpd") ||
    url.toLowerCase().includes(".mpd?") ||
    ct.includes("dash+xml")
  ) {
    return { kind: "stream", mimeType: "application/dash+xml", hint: inferQualityHint(url, "DASH") };
  }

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

// 1. Block ad, tracker, popunder & VAST requests before they hit the network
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

// 2. Capture headers (Referer, Origin, User-Agent, Cookie) for native Media3 playback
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
    if (pendingHeaders.size > 250) {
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

// 3. Inspect response Content-Type (catches obfuscated video stream URLs!)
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

// 5. Listen for structured messages from content.js (search cards, episodes, servers, media)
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
    } else if (msg.type === "rescan_page") {
      sendToActiveTab({ type: "rescan_page" });
    }
  });
} catch (e) {}

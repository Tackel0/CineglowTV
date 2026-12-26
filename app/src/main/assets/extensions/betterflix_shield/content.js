"use strict";

(function () {
  let adblockEnabled = true;
  let blockPopups = true;

  try {
    browser.runtime.sendMessage({ type: "get_config" }).then((cfg) => {
      if (cfg) {
        adblockEnabled = cfg.adblockEnabled !== false;
        blockPopups = cfg.blockPopups !== false;
      }
    }).catch(() => {});
  } catch (e) {}

  // Block popup windows triggered by invisible click-hijack layers
  try {
    const origOpen = window.open;
    window.open = function (url, target, features) {
      if (blockPopups) {
        try {
          browser.runtime.sendMessage({ type: "popup_blocked", url: String(url || "") });
        } catch (e) {}
        return null;
      }
      return origOpen.apply(this, arguments);
    };
  } catch (e) {}

  // Inject cosmetic ad-hiding stylesheet
  function injectCosmeticCss() {
    if (!adblockEnabled) return;
    if (document.getElementById("betterflix-adblock-css")) return;
    const style = document.createElement("style");
    style.id = "betterflix-adblock-css";
    style.textContent = `
      ins.adsbygoogle,
      iframe[src*="doubleclick"],
      iframe[src*="googlesyndication"],
      iframe[src*="exoclick"],
      iframe[src*="popads"],
      iframe[src*="adsterra"],
      div[id*="google_ads"],
      div[class*="ad-banner"],
      div[class*="ad-overlay"],
      div[class*="popunder"],
      .adsbox, .ad-container, .banner-ad {
        display: none !important;
        visibility: hidden !important;
        pointer-events: none !important;
      }
    `;
    (document.head || document.documentElement).appendChild(style);
  }

  // Scan page DOM for <video> sources, <track> subtitles, and "Next Episode" links
  const reported = new Set();

  function scanNextEpisodeLinks() {
    const candidates = document.querySelectorAll("a[href]");
    const nextRegex = /\b(next\s*(ep|episode)|nächste\s*folge|folge\s*weiter|ep\.?\s*next)\b/i;
    for (const a of candidates) {
      const href = a.href;
      if (!href || !href.startsWith("http") || href === window.location.href) continue;
      const text = (a.innerText || a.textContent || "").trim();
      const aria = (a.getAttribute("aria-label") || a.getAttribute("title") || "").trim();
      const rel = (a.getAttribute("rel") || "").toLowerCase();
      const cls = String(a.className || "").toLowerCase();
      if (
        rel === "next" ||
        nextRegex.test(text) ||
        nextRegex.test(aria) ||
        cls.includes("next-ep") ||
        cls.includes("next_ep") ||
        cls.includes("next-episode")
      ) {
        const key = "next:" + href;
        if (!reported.has(key)) {
          reported.add(key);
          try {
            browser.runtime.sendMessage({
              type: "dom_next_episode",
              url: href,
              label: (text || aria || "Nächste Folge").slice(0, 60)
            });
          } catch (e) {}
        }
        break;
      }
    }
  }

  function scanMediaElements() {
    scanNextEpisodeLinks();
    const videos = document.querySelectorAll("video");
    for (const v of videos) {
      const src = v.currentSrc || v.src;
      if (src && src.startsWith("http") && !reported.has(src)) {
        reported.add(src);
        try {
          browser.runtime.sendMessage({ type: "dom_video", url: src, mimeType: "" });
        } catch (e) {}
      }
      const sources = v.querySelectorAll("source");
      for (const s of sources) {
        if (s.src && s.src.startsWith("http") && !reported.has(s.src)) {
          reported.add(s.src);
          try {
            browser.runtime.sendMessage({ type: "dom_video", url: s.src, mimeType: s.type || "" });
          } catch (e) {}
        }
      }
      const tracks = v.querySelectorAll("track");
      for (const t of tracks) {
        if (t.src && t.src.startsWith("http") && !reported.has("sub:" + t.src)) {
          reported.add("sub:" + t.src);
          try {
            browser.runtime.sendMessage({
              type: "dom_subtitle",
              url: t.src,
              label: t.label || t.srclang || "Untertitel",
              language: t.srclang || "und"
            });
          } catch (e) {}
        }
      }
    }

    // Remove transparent fullscreen click-jacking overlays (common on streaming pages)
    if (adblockEnabled) {
      const fixedEls = document.querySelectorAll("a[target='_blank'], div");
      for (const el of fixedEls) {
        const st = window.getComputedStyle(el);
        if (
          (st.position === "fixed" || st.position === "absolute") &&
          parseInt(st.zIndex, 10) >= 9999 &&
          parseFloat(st.opacity) <= 0.05 &&
          el.offsetWidth >= window.innerWidth * 0.6 &&
          el.offsetHeight >= window.innerHeight * 0.6 &&
          !el.querySelector("video")
        ) {
          el.remove();
        }
      }
    }
  }

  document.addEventListener("DOMContentLoaded", () => {
    injectCosmeticCss();
    scanMediaElements();
  });

  setInterval(scanMediaElements, 2500);
})();

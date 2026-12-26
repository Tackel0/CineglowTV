"use strict";

(function () {
  const isTopFrame = window === window.top;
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

  // 1. AGGRESSIVE POPUP & CLICK-HIJACK BLOCKER
  try {
    const origOpen = window.open;
    window.open = function (url) {
      if (blockPopups) {
        try { browser.runtime.sendMessage({ type: "popup_blocked", url: String(url || "") }); } catch (e) {}
        return null;
      }
      return origOpen.apply(this, arguments);
    };
  } catch (e) {}

  // Block synthetic <a target="_blank"> clicks pointing to off-origin ad domains
  document.addEventListener("click", (ev) => {
    if (!blockPopups) return;
    const anchor = ev.target && ev.target.closest ? ev.target.closest("a[target='_blank']") : null;
    if (anchor && anchor.href && anchor.href.startsWith("http")) {
      try {
        const destHost = new URL(anchor.href).hostname.toLowerCase();
        const curHost = window.location.hostname.toLowerCase();
        const destRoot = destHost.split(".").slice(-2).join(".");
        const curRoot = curHost.split(".").slice(-2).join(".");
        if (destRoot !== curRoot && !anchor.hasAttribute("data-betterflix-allow")) {
          // If it's a transparent overlay or ad-looking off-domain blank tab, block it
          const st = window.getComputedStyle(anchor);
          if (parseFloat(st.opacity) < 0.2 || st.position === "fixed" || parseInt(st.zIndex, 10) > 1000) {
            ev.preventDefault();
            ev.stopImmediatePropagation();
            browser.runtime.sendMessage({ type: "popup_blocked", url: anchor.href }).catch(() => {});
          }
        }
      } catch (e) {}
    }
  }, true);

  // 2. COSMETIC AD & OVERLAY KILLER (CSS + real-time MutationObserver)
  function injectCosmeticCss() {
    if (!adblockEnabled) return;
    if (document.getElementById("betterflix-adblock-css")) return;
    const style = document.createElement("style");
    style.id = "betterflix-adblock-css";
    style.textContent = `
      ins.adsbygoogle,
      iframe[src*="doubleclick"], iframe[src*="googlesyndication"],
      iframe[src*="exoclick"], iframe[src*="popads"], iframe[src*="adsterra"],
      iframe[src*="adcash"], iframe[src*="propeller"], iframe[src*="hilltop"],
      iframe[src*="tsyndicate"], iframe[src*="magsrv"], iframe[src*="mgid"],
      iframe[src*="taboola"], iframe[src*="outbrain"], iframe[src*="bidgear"],
      div[id*="google_ads"], div[id*="ad-banner"], div[id*="ad_banner"],
      div[class*="ad-banner"], div[class*="ad_banner"], div[class*="ad-overlay"],
      div[class*="popunder"], div[class*="ad-wrapper"], div[class*="ads-container"],
      div[class*="sticky-ad"], div[class*="floating-ad"],
      .adsbox, .ad-container, .banner-ad, .exo-ad, .mgbox, .ad-slot {
        display: none !important;
        visibility: hidden !important;
        width: 0 !important;
        height: 0 !important;
        pointer-events: none !important;
      }
    `;
    (document.head || document.documentElement).appendChild(style);
  }

  function removeClickHijackOverlays() {
    if (!adblockEnabled || !document.body) return;
    const els = document.querySelectorAll("div, a, section, aside");
    const vw = window.innerWidth || 1280;
    const vh = window.innerHeight || 720;
    for (const el of els) {
      if (el.hasAttribute("data-betterflix-safe")) continue;
      const st = window.getComputedStyle(el);
      const pos = st.position;
      if (pos !== "fixed" && pos !== "absolute") continue;
      const z = parseInt(st.zIndex, 10) || 0;
      const opacity = parseFloat(st.opacity);
      const bg = st.backgroundColor || "";
      const isTransparent = opacity <= 0.08 || bg === "rgba(0, 0, 0, 0)" || bg === "transparent";
      const huge = el.offsetWidth >= vw * 0.55 && el.offsetHeight >= vh * 0.55;
      if (z >= 999 && huge && isTransparent && !el.querySelector("video, input, form")) {
        el.remove();
        try { browser.runtime.sendMessage({ type: "popup_blocked" }); } catch (e) {}
      }
    }
  }

  // 3. GENERIC SITE SEARCH AUTOMATION (works on any streaming/video website)
  function performGenericSiteSearch(query) {
    if (!isTopFrame) return;
    const q = (query || "").trim();
    if (!q) return;

    // Step A: Find the most likely search input box on the page
    const inputSelectors = [
      "input[type='search']",
      "form[role='search'] input",
      "input[name='s' i]",
      "input[name='q' i]",
      "input[name*='search' i]",
      "input[name*='query' i]",
      "input[name*='keyword' i]",
      "input[id*='search' i]",
      "input[class*='search' i]",
      "input[placeholder*='search' i]",
      "input[placeholder*='suche' i]",
      "input[placeholder*='find' i]",
      "input[placeholder*='titel' i]",
      "input[placeholder*='film' i]",
      "input[placeholder*='serie' i]",
      "input[aria-label*='search' i]",
      "input[aria-label*='suche' i]"
    ];

    let searchInput = null;
    for (const sel of inputSelectors) {
      const candidates = document.querySelectorAll(sel);
      for (const c of candidates) {
        if (c.type === "hidden" || c.disabled) continue;
        searchInput = c;
        break;
      }
      if (searchInput) break;
    }

    // If search box is hidden behind a search icon toggle button, click the toggle first
    if (!searchInput) {
      const toggle = document.querySelector("button[class*='search' i], a[class*='search' i], [aria-label*='search' i], [aria-label*='suche' i]");
      if (toggle) {
        try { toggle.click(); } catch (e) {}
        for (const sel of inputSelectors) {
          const c = document.querySelector(sel);
          if (c && c.type !== "hidden") { searchInput = c; break; }
        }
      }
    }

    if (searchInput) {
      try {
        searchInput.focus();
        const nativeSetter = Object.getOwnPropertyDescriptor(window.HTMLInputElement.prototype, "value")?.set;
        if (nativeSetter) {
          nativeSetter.call(searchInput, q);
        } else {
          searchInput.value = q;
        }
        searchInput.dispatchEvent(new Event("input", { bubbles: true }));
        searchInput.dispatchEvent(new Event("change", { bubbles: true }));

        const form = searchInput.closest("form");
        if (form) {
          const submitBtn = form.querySelector("button[type='submit'], input[type='submit'], button");
          if (submitBtn) {
            submitBtn.click();
          } else {
            form.submit();
          }
        } else {
          // Trigger Enter key for SPA/React/Vue instant search inputs
          searchInput.dispatchEvent(new KeyboardEvent("keydown", { key: "Enter", code: "Enter", keyCode: 13, which: 13, bubbles: true }));
          searchInput.dispatchEvent(new KeyboardEvent("keyup", { key: "Enter", code: "Enter", keyCode: 13, which: 13, bubbles: true }));
        }
        browser.runtime.sendMessage({ type: "search_status", status: "submitted", query: q }).catch(() => {});
        // Re-scan results after SPA live search renders
        setTimeout(scanPageCatalog, 1200);
        setTimeout(scanPageCatalog, 2600);
        return;
      } catch (e) {}
    }

    // Step B: Fallback to standard ?s= / ?q= URL search on the current origin
    try {
      const origin = window.location.origin;
      window.location.href = `${origin}/?s=${encodeURIComponent(q)}`;
      browser.runtime.sendMessage({ type: "search_status", status: "fallback_url", query: q }).catch(() => {});
    } catch (e) {}
  }

  // 4. GENERIC PAGE ANALYZER: Extracts Cards (Search Results), Episodes, and Stream Server Buttons
  const serverElementMap = new Map();

  function cleanText(s) {
    return (s || "").replace(/\s+/g, " ").trim();
  }

  function resolveUrl(href) {
    try {
      return new URL(href, window.location.href).href;
    } catch (e) {
      return "";
    }
  }

  function scanPageCatalog() {
    if (!isTopFrame || !document.body) return;

    // A) Extract Media / Search Result Cards (links with posters or titles inside cards/articles)
    const cards = [];
    const seenCardUrls = new Set();
    const cardAnchors = document.querySelectorAll("a[href]");
    const skipNavWords = /^(home|start|login|sign in|register|dmca|contact|privacy|terms|faq|impressum|datenschutz|menu|genre|genres|top|news)$/i;

    for (const a of cardAnchors) {
      const href = resolveUrl(a.getAttribute("href") || "");
      if (!href || !href.startsWith("http") || href === window.location.href || seenCardUrls.has(href)) continue;
      if (href.includes("javascript:") || href.endsWith("#")) continue;

      const img = a.querySelector("img") || (a.parentElement ? a.parentElement.querySelector("img") : null);
      const titleCandidate =
        cleanText(a.getAttribute("title")) ||
        cleanText(a.querySelector("h1, h2, h3, h4, .title, .name, [class*='title']")?.textContent) ||
        cleanText(img?.getAttribute("alt")) ||
        cleanText(a.textContent);

      if (!titleCandidate || titleCandidate.length < 2 || titleCandidate.length > 110) continue;
      if (skipNavWords.test(titleCandidate)) continue;

      const imgSrc = img ? (img.currentSrc || img.getAttribute("data-src") || img.getAttribute("data-original") || img.getAttribute("src") || "") : "";
      const hasPoster = !!imgSrc && !imgSrc.startsWith("data:image/svg");
      const inMediaContainer = !!a.closest("article, .card, .item, .movie, .series, .film, .result, .search-results, [class*='card'], [class*='item'], [class*='poster'], [class*='result'], [class*='film'], [class*='movie'], [class*='show'], [class*='grid']");

      if (hasPoster || inMediaContainer) {
        seenCardUrls.add(href);
        cards.push({
          title: titleCandidate,
          url: href,
          imageUrl: hasPoster ? resolveUrl(imgSrc) : "",
          subtitle: ""
        });
        if (cards.length >= 48) break;
      }
    }

    // B) Extract Episode & Season Links (e.g. S01E01, Folge 1, Episode 2, Staffel 1)
    const episodes = [];
    const seenEpUrls = new Set();
    const epRegex = /\b(s\d{1,2}\s*e\d{1,3}|\d{1,2}x\d{1,3}|folge\s*\d+|episode\s*\d+|ep\.?\s*\d+|staffel\s*\d+|season\s*\d+)\b/i;

    for (const a of cardAnchors) {
      const href = resolveUrl(a.getAttribute("href") || "");
      if (!href || !href.startsWith("http") || seenEpUrls.has(href)) continue;
      const text = cleanText(a.textContent || a.getAttribute("title") || "");
      const cls = String(a.className || "").toLowerCase();
      if (epRegex.test(text) || epRegex.test(href) || cls.includes("episode") || cls.includes("ep-item")) {
        const label = text || href.split("/").filter(Boolean).pop() || "Folge";
        if (label.length > 80) continue;
        seenEpUrls.add(href);
        const sxe = (label + " " + href).match(/s(\d{1,2})[\s._-]*e(\d{1,3})/i) || (label + " " + href).match(/(\d{1,2})x(\d{1,3})/i);
        const epOnly = (label + " " + href).match(/(?:folge|episode|ep\.?)\s*[-_]?(\d{1,3})/i);
        episodes.push({
          label: label,
          url: href,
          season: sxe ? parseInt(sxe[1], 10) : null,
          episode: sxe ? parseInt(sxe[2], 10) : (epOnly ? parseInt(epOnly[1], 10) : null),
          isActive: cls.includes("active") || cls.includes("current") || href === window.location.href
        });
        if (episodes.length >= 120) break;
      }
    }

    // C) Extract Streaming Sources / Player Server / Mirror Buttons on the current page
    const servers = [];
    serverElementMap.clear();
    const seenServerKeys = new Set();
    const serverSelector = [
      "[class*='server' i] a, [class*='server' i] button, [class*='server' i] li",
      "[class*='hoster' i] a, [class*='hoster' i] button, [class*='hoster' i] li",
      "[class*='mirror' i] a, [class*='mirror' i] button, [class*='mirror' i] li",
      "[class*='source' i] a, [class*='source' i] button, [class*='source' i] li",
      "[class*='player' i] button, [class*='player' i] li[data-link], [class*='player' i] a[data-url]",
      "[data-embed], [data-link], [data-server], [data-stream], [data-src], [data-video]",
      "iframe[src]"
    ].join(", ");

    const rawServerNodes = document.querySelectorAll(serverSelector);
    let idx = 0;
    for (const el of rawServerNodes) {
      if (el.tagName === "IFRAME") {
        const src = resolveUrl(el.getAttribute("src") || "");
        if (!src || !src.startsWith("http")) continue;
        // Skip ad iframes
        if (/doubleclick|googlesyndication|exoclick|popads|adsterra|facebook|twitter/i.test(src)) continue;
        const host = (() => { try { return new URL(src).hostname.replace(/^www\./, ""); } catch (e) { return "Player"; } })();
        const key = "iframe:" + src;
        if (seenServerKeys.has(key)) continue;
        seenServerKeys.add(key);
        const id = "srv_" + (++idx);
        serverElementMap.set(id, el);
        servers.push({
          id,
          label: `Player (${host})`,
          languageHint: "",
          targetUrl: src,
          isActive: true
        });
        continue;
      }

      const label = cleanText(el.textContent || el.getAttribute("title") || el.getAttribute("data-name") || el.getAttribute("data-server") || "");
      const targetUrl = resolveUrl(
        el.getAttribute("data-embed") ||
        el.getAttribute("data-link") ||
        el.getAttribute("data-url") ||
        el.getAttribute("data-src") ||
        el.getAttribute("data-video") ||
        el.getAttribute("href") || ""
      );
      if (!label && !targetUrl) continue;
      if (label.length > 55) continue;
      if (/^(home|login|register|search|suche|menu|close|share|download)$/i.test(label)) continue;

      const key = (label + "|" + targetUrl).toLowerCase();
      if (seenServerKeys.has(key)) continue;
      seenServerKeys.add(key);

      const id = "srv_" + (++idx);
      serverElementMap.set(id, el);
      const cls = String(el.className || "").toLowerCase();
      const langHint = detectLangHint(label + " " + cls + " " + (el.getAttribute("data-lang") || ""));
      servers.push({
        id,
        label: label || `Quelle ${idx}`,
        languageHint: langHint,
        targetUrl: targetUrl,
        isActive: cls.includes("active") || cls.includes("selected")
      });
      if (servers.length >= 30) break;
    }

    browser.runtime.sendMessage({
      type: "page_catalog",
      pageUrl: window.location.href,
      pageTitle: document.title || "",
      cards,
      episodes,
      servers
    }).catch(() => {});
  }

  function detectLangHint(text) {
    const t = text.toLowerCase();
    if (/\b(deutsch|german|ger|de)\b/.test(t)) return "DE";
    if (/\b(english|englisch|eng|en)\b/.test(t)) return "EN";
    if (/\b(ger[\s_-]*sub|deutsch[\s_-]*sub)\b/.test(t)) return "GerSub";
    if (/\b(eng[\s_-]*sub)\b/.test(t)) return "EngSub";
    return "";
  }

  function clickServerById(serverId) {
    if (!isTopFrame) return;
    const el = serverElementMap.get(serverId);
    if (!el) return;
    try {
      el.setAttribute("data-betterflix-allow", "1");
      if (el.tagName === "IFRAME") {
        // Already loaded iframe; trigger rescan
        scanMediaElements();
      } else {
        el.click();
        setTimeout(scanMediaElements, 1200);
      }
    } catch (e) {}
  }

  // Sequentially triggers each discovered server option (up to 6) so webRequest sniffs all stream URLs!
  function scanAllServers() {
    if (!isTopFrame) return;
    const entries = Array.from(serverElementMap.entries())
      .filter(([, el]) => el.tagName !== "IFRAME")
      .slice(0, 6);
    entries.forEach(([, el], idx) => {
      setTimeout(() => {
        try {
          el.setAttribute("data-betterflix-allow", "1");
          el.click();
          scanMediaElements();
        } catch (e) {}
      }, idx * 1400);
    });
  }

  // 5. MEDIA, SUBTITLE & NEXT-EPISODE DOM SCANNER
  const reported = new Set();

  function scanNextEpisodeLinks() {
    if (!isTopFrame) return;
    const candidates = document.querySelectorAll("a[href]");
    const nextRegex = /\b(next\s*(ep|episode)|nächste\s*folge|folge\s*weiter|ep\.?\s*next)\b/i;
    for (const a of candidates) {
      const href = a.href;
      if (!href || !href.startsWith("http") || href === window.location.href) continue;
      const text = cleanText(a.innerText || a.textContent || "");
      const aria = cleanText(a.getAttribute("aria-label") || a.getAttribute("title") || "");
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
          browser.runtime.sendMessage({
            type: "dom_next_episode",
            url: href,
            label: (text || aria || "Nächste Folge").slice(0, 60)
          }).catch(() => {});
        }
        break;
      }
    }
  }

  function scanMediaElements() {
    scanNextEpisodeLinks();
    removeClickHijackOverlays();

    const videos = document.querySelectorAll("video");
    for (const v of videos) {
      const src = v.currentSrc || v.src;
      if (src && src.startsWith("http") && !reported.has(src)) {
        reported.add(src);
        browser.runtime.sendMessage({ type: "dom_video", url: src, mimeType: "" }).catch(() => {});
      }
      const sources = v.querySelectorAll("source");
      for (const s of sources) {
        if (s.src && s.src.startsWith("http") && !reported.has(s.src)) {
          reported.add(s.src);
          browser.runtime.sendMessage({ type: "dom_video", url: s.src, mimeType: s.type || "" }).catch(() => {});
        }
      }
      const tracks = v.querySelectorAll("track");
      for (const t of tracks) {
        if (t.src && t.src.startsWith("http") && !reported.has("sub:" + t.src)) {
          reported.add("sub:" + t.src);
          browser.runtime.sendMessage({
            type: "dom_subtitle",
            url: t.src,
            label: t.label || t.srclang || "Untertitel",
            language: t.srclang || "und"
          }).catch(() => {});
        }
      }
    }
  }

  // Listen for commands forwarded from Kotlin via background.js
  browser.runtime.onMessage.addListener((msg) => {
    if (!msg || typeof msg !== "object") return;
    if (msg.type === "perform_site_search") {
      performGenericSiteSearch(msg.query);
    } else if (msg.type === "click_server_option") {
      clickServerById(msg.serverId);
    } else if (msg.type === "scan_all_servers") {
      scanAllServers();
    } else if (msg.type === "rescan_page") {
      scanPageCatalog();
      scanMediaElements();
    }
  });

  document.addEventListener("DOMContentLoaded", () => {
    injectCosmeticCss();
    removeClickHijackOverlays();
    scanMediaElements();
    scanPageCatalog();
    setTimeout(scanPageCatalog, 1500);

    // Real-time MutationObserver to wipe newly injected popunder overlays immediately
    if (document.body) {
      const mo = new MutationObserver(() => {
        removeClickHijackOverlays();
      });
      mo.observe(document.body, { childList: true, subtree: true });
    }
  });

  setInterval(() => {
    scanMediaElements();
    if (isTopFrame) scanPageCatalog();
  }, 3000);
})();

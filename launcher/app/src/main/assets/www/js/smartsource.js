const SmartSource = /* @__PURE__ */ (() => {
  const CONFIG = {
    vidfast: {
      enabled: true,
      name: "VidFast",
      base: "https://vidfast.vc"
    },
    aniembed: {
      enabled: true,
      name: "AniEmbed",
      base: "https://aniembed.se"
    },
    nxsha: {
      enabled: true,
      name: "Nxsha",
      base: "https://nxsha.space"
    },
    nexstream: {
      enabled: false,
      name: "NexStream",
      base: "https://api.codespecters.com",
      apiKey: "DEMO_36e7a515"
    }
  };
  function buildSources(media) {
    const sources = [];
    if (CONFIG.vidfast.enabled && media.imdbId) {
      if (media.type === "movie") {
        sources.push({
          id: "vidfast",
          name: "VidFast",
          url: `${CONFIG.vidfast.base}/movie/${encodeURIComponent(media.imdbId)}`
        });
      }
      if (media.type === "tv" && Number.isInteger(media.season) && Number.isInteger(media.episode)) {
        sources.push({
          id: "vidfast",
          name: "VidFast",
          url: `${CONFIG.vidfast.base}/tv/${encodeURIComponent(media.imdbId)}/${media.season}/${media.episode}`
        });
      }
    }
    if (CONFIG.aniembed.enabled && media.type === "anime") {
      if (media.anilistId && media.episode) {
        const url = new URL(
          `${CONFIG.aniembed.base}/e/${encodeURIComponent(media.anilistId)}/${encodeURIComponent(media.episode)}`
        );
        url.searchParams.set("lang", media.lang === "dub" ? "dub" : "sub");
        url.searchParams.set("autoplay", media.autoplay === 0 || media.autoplay === false ? "0" : "1");
        if (media.t > 0) url.searchParams.set("t", String(Math.floor(media.t)));
        if (media.hasPrev !== void 0) url.searchParams.set("hasPrev", media.hasPrev ? "1" : "0");
        if (media.hasNext !== void 0) url.searchParams.set("hasNext", media.hasNext ? "1" : "0");
        sources.push({ id: "aniembed", name: "AniEmbed", url: url.toString() });
      } else if (media.episodeId) {
        const seasonPath = media.season ? `/${encodeURIComponent(media.season)}` : "";
        sources.push({
          id: "aniembed",
          name: "AniEmbed",
          url: `${CONFIG.aniembed.base}/e/${encodeURIComponent(media.episodeId)}${seasonPath}`
        });
      }
    }
    if (CONFIG.nxsha.enabled && media.tmdbId) {
      let path = null;
      if (media.type === "movie") path = `/embed/movie/${encodeURIComponent(media.tmdbId)}`;
      if (media.type === "tv" && Number.isInteger(media.season) && Number.isInteger(media.episode)) {
        path = `/embed/tv/${encodeURIComponent(media.tmdbId)}/${media.season}/${media.episode}`;
      }
      if (path) {
        const url = new URL(CONFIG.nxsha.base + path);
        url.searchParams.set("lang", media.nxLang === "fr" ? "fr" : "en");
        if (media.nxSub === "en" || media.nxSub === "fr") url.searchParams.set("sub", media.nxSub);
        url.searchParams.set("autoplay", "true");
        url.searchParams.set("color", "pink");
        url.searchParams.set("disable_app_ad", "true");
        url.searchParams.set("disable_dl_button", "true");
        sources.push({ id: "nxsha", name: "Nxsha (English / Fran\xE7ais)", url: url.toString() });
      }
    }
    if (CONFIG.nexstream.enabled && media.type === "movie" && media.tmdbId) {
      const url = new URL(
        `${CONFIG.nexstream.base}/embed/movie/${encodeURIComponent(media.tmdbId)}`
      );
      url.searchParams.set("apikey", CONFIG.nexstream.apiKey);
      sources.push({
        id: "nexstream",
        name: "NexStream",
        url: url.toString()
      });
    }
    if (media.alt) {
      for (const s of buildSources(Object.assign({ nxLang: media.nxLang, nxSub: media.nxSub }, media.alt))) {
        if (!sources.some((x) => x.id === s.id)) sources.push(s);
      }
    }
    return sources;
  }
  function play(media, options = {}) {
    const frame = document.getElementById("smartsource-frame");
    const selector = document.getElementById("smartsource-select");
    const status = document.getElementById("smartsource-status");
    if (!frame || !selector) {
      throw new Error("SmartSource player elements were not found.");
    }
    const sources = buildSources(media);
    selector.innerHTML = "";
    if (!sources.length) {
      frame.removeAttribute("src");
      if (status) status.textContent = "No compatible provider or required ID is available.";
      return;
    }
    for (const source of sources) {
      const option = document.createElement("option");
      option.value = source.id;
      option.textContent = source.name;
      selector.appendChild(option);
    }
    function selectSource(id) {
      const source = sources.find((item) => item.id === id);
      if (!source) return;
      selector.value = source.id;
      frame.src = source.url;
      if (status) {
        status.textContent = `Opening ${source.name}\u2026`;
      }
    }
    selector.onchange = () => selectSource(selector.value);
    const preferred = options.preferredProvider;
    const initial = sources.find((s) => s.id === preferred) || sources[0];
    selectSource(initial.id);
    return {
      sources,
      select: selectSource
    };
  }
  return { buildSources, play };
})();
window.ALVEONSmartSource = SmartSource;

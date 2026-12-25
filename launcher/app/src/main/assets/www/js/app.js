(() => {
  "use strict";
  const BASE = (window.ALVEON && window.ALVEON.API_BASE || "").replace(/\/+$/, "");
  const ST = window.ALVEON && window.ALVEON.STATIC && window.ALVEON_STATIC || null;
  const $ = (s, r = document) => r.querySelector(s);
  const $$ = (s, r = document) => Array.from(r.querySelectorAll(s));
  const esc = (s) => String(s == null ? "" : s).replace(/[&<>"']/g, (c) => ({ "&": "&amp;", "<": "&lt;", ">": "&gt;", '"': "&quot;", "'": "&#39;" })[c]);
  const store = {
    get(k) {
      try {
        return localStorage.getItem(k);
      } catch (e) {
        return null;
      }
    },
    set(k, v) {
      try {
        localStorage.setItem(k, v);
      } catch (e) {
      }
    },
    del(k) {
      try {
        localStorage.removeItem(k);
      } catch (e) {
      }
    }
  };
  const debounce = (fn, ms) => {
    let t;
    return (...a) => {
      clearTimeout(t);
      t = setTimeout(() => fn(...a), ms);
    };
  };
  const S = {
    token: store.get("alveon_token") || "",
    profile: store.get("alveon_profile") || "",
    profiles: [],
    items: [],
    byId: /* @__PURE__ */ new Map(),
    state: { progress: {}, favorites: [], watched: {} },
    seasonsCache: /* @__PURE__ */ new Map(),
    device: "laptop",
    tab: "home",
    pin: "",
    busy: false
  };
  function detectDevice() {
    if (window.AndroidTV) return "tv";
    const forced = store.get("alveon_device");
    if (forced === "phone" || forced === "laptop") return forced;
    const coarse = window.matchMedia && matchMedia("(pointer: coarse)").matches;
    const small = Math.min(innerWidth, innerHeight) < 700 || innerWidth < 760;
    if (small || coarse && Math.min(innerWidth, innerHeight) < 820) return "phone";
    return "laptop";
  }
  function applyDevice() {
    S.device = detectDevice();
    document.body.dataset.device = S.device;
  }
  addEventListener("resize", debounce(() => {
    const old = S.device;
    applyDevice();
    if (old !== S.device && !$("#player").classList.contains("hidden") === false) render();
  }, 200));
  class ApiError extends Error {
    constructor(msg, status) {
      super(msg);
      this.status = status;
    }
  }
  async function api(path, opts = {}) {
    if (ST) return ST.handle(path, opts);
    const headers = { "Content-Type": "application/json" };
    if (S.token) headers.Authorization = "Bearer " + S.token;
    let r;
    try {
      r = await fetch(BASE + path, { method: opts.method || "GET", headers, body: opts.body ? JSON.stringify(opts.body) : void 0, keepalive: !!opts.keepalive });
    } catch (e) {
      throw new ApiError("Cannot reach the server", 0);
    }
    let data = null;
    try {
      data = await r.json();
    } catch (e) {
    }
    if (!r.ok) {
      if (r.status === 401 && S.token && path !== "/api/unlock") {
        lockDevice(true);
      }
      throw new ApiError(data && data.error || "Error " + r.status, r.status);
    }
    return data;
  }
  const mediaUrl = (p) => ST ? ST.media(p) : BASE + "/s/" + S.token + p;
  const posterUrl = (it, w = 360) => mediaUrl("/img/" + it.id + "?type=Primary&w=" + w);
  function toast(msg, ms = 2800) {
    const box = $("#toasts");
    const t = document.createElement("div");
    t.className = "toast";
    t.style.setProperty("--d", ms + "ms");
    t.innerHTML = '<span class="tm"></span><button class="tx" aria-label="Close">&times;</button><i class="tt"></i>';
    $(".tm", t).textContent = msg;
    const close = () => {
      if (t.classList.contains("out")) return;
      t.classList.add("out");
      setTimeout(() => t.remove(), 350);
    };
    $(".tx", t).addEventListener("click", close);
    box.appendChild(t);
    const all = $$(".toast:not(.out)", box);
    if (all.length > 3) all[0].querySelector(".tx").click();
    setTimeout(close, ms);
  }
  const app = $("#app");
  const ICON = {
    home: '<svg class="icon" viewBox="0 0 24 24"><path d="M12 3 2 12h3v8h5v-5h4v5h5v-8h3z"/></svg>',
    search: '<svg class="icon" viewBox="0 0 24 24"><path d="M10 2a8 8 0 1 0 4.9 14.3l5.4 5.4 1.4-1.4-5.4-5.4A8 8 0 0 0 10 2zm0 2a6 6 0 1 1 0 12 6 6 0 0 1 0-12z"/></svg>',
    user: '<svg class="icon" viewBox="0 0 24 24"><path d="M12 12a5 5 0 1 0 0-10 5 5 0 0 0 0 10zm0 2c-4.4 0-8 2.2-8 5v3h16v-3c0-2.8-3.6-5-8-5z"/></svg>',
    play: '<svg class="icon" viewBox="0 0 24 24"><path d="M7 4v16l14-8z"/></svg>',
    plus: '<svg class="icon" viewBox="0 0 24 24"><path d="M11 4h2v7h7v2h-7v7h-2v-7H4v-2h7z"/></svg>',
    check: '<svg class="icon" viewBox="0 0 24 24"><path d="m9 16.2-3.5-3.5L4 14.2l5 5 11-11-1.5-1.5z"/></svg>',
    list: '<svg class="icon" viewBox="0 0 24 24"><path d="M4 6h16v2H4zm0 5h16v2H4zm0 5h10v2H4z"/></svg>'
  };
  function focusFirst(scope) {
    if (S.device !== "tv") return;
    const el = $("[data-autofocus]", scope || document) || $("[data-nav]", scope || app);
    if (el) el.focus({ preventScroll: true });
  }
  function showGate(msg) {
    S.pin = "";
    document.title = "ALV\xE9ON";
    app.innerHTML = `
    <div class="center-screen" id="gate">
      <div class="aurora" aria-hidden="true"><i></i><i></i><i></i></div>
      <div class="brand"><img src="img/logo.png" alt=""><h1>ALV\xC9ON</h1></div>
      <p class="sub">Enter your code</p>
      <div class="dots" id="dots"><i></i><i></i><i></i><i></i></div>
      <p class="msg" id="gmsg">${esc(msg || "")}</p>
      <div class="keypad">
        ${[1, 2, 3, 4, 5, 6, 7, 8, 9].map((n) => `<button class="key" data-nav data-key="${n}">${n}</button>`).join("")}
        <button class="key ghost" data-nav data-key="clear" aria-label="Clear">C</button>
        <button class="key" data-nav data-key="0" ${S.device === "tv" ? "data-autofocus" : ""}>0</button>
        <button class="key ghost" data-nav data-key="del" aria-label="Delete">&#9003;</button>
      </div>
    </div>`;
    $$("#gate .key").forEach((b) => b.addEventListener("click", () => gateKey(b.dataset.key)));
    focusFirst(app);
  }
  function updateDots() {
    $$("#dots i").forEach((d, i) => d.classList.toggle("on", i < S.pin.length));
  }
  function gateKey(k) {
    if (S.busy) return;
    if (k === "del") S.pin = S.pin.slice(0, -1);
    else if (k === "clear") S.pin = "";
    else if (/^\d$/.test(k) && S.pin.length < 4) S.pin += k;
    updateDots();
    if (S.pin.length === 4) submitPin();
  }
  async function submitPin() {
    S.busy = true;
    const msg = $("#gmsg");
    try {
      const label = (S.device + " - " + (navigator.platform || "")).slice(0, 60);
      const r = await api("/api/unlock", { method: "POST", body: { code: S.pin, label } });
      S.token = r.token;
      store.set("alveon_token", r.token);
      const g = $("#gate");
      if (g) {
        g.classList.add("unlocked");
        $$("#dots i").forEach((d) => d.classList.add("on"));
        await new Promise((res) => setTimeout(res, 750));
      }
      S.busy = false;
      await boot();
    } catch (e) {
      S.busy = false;
      const dots = $("#dots");
      if (dots) {
        dots.classList.remove("shake");
        void dots.offsetWidth;
        dots.classList.add("shake");
      }
      if (msg) msg.textContent = e.status === 0 ? "Cannot reach the server." : e.message;
      S.pin = "";
      setTimeout(updateDots, 350);
    }
  }
  function lockDevice(silent) {
    S.token = "";
    store.del("alveon_token");
    closePlayer(true);
    showGate(silent ? "Please enter your code again." : "");
  }
  function showProfiles() {
    if (window.AndroidTV) {
      pickProfile("alphie");
      return;
    }
    document.title = "ALV\xE9ON";
    const pencil = '<svg viewBox="0 0 24 24" width="18" height="18" fill="currentColor" aria-hidden="true"><path d="M3 17.25V21h3.75L17.8 9.94l-3.75-3.75L3 17.25zm17.7-10.2a1 1 0 0 0 0-1.41l-2.34-2.34a1 1 0 0 0-1.41 0l-1.83 1.83 3.75 3.75 1.83-1.83z"/></svg>';
    app.innerHTML = `
    <div class="center-screen" id="who">
      <div class="aurora" aria-hidden="true"><i></i><i></i><i></i></div>
      <div class="brand"><img src="img/logo.png" alt=""></div>
      <h1 class="who-title">Who's watching?</h1>
      <div class="who-wrap">
        ${S.profiles.map((p, i) => `
          <div class="who-card">
            <button class="who" data-nav data-pick="${esc(p.id)}" ${i === 0 ? "data-autofocus" : ""} aria-label="${esc(p.name)}">
              <span class="frame"><img src="${mediaUrl("/avatar/" + p.id)}" alt=""></span>
              <span class="name">${esc(p.name)}</span>
              ${p.character ? `<span class="who-cap">${esc(p.character)}</span>` : ""}
            </button>
            ${ST ? `<button class="who-edit" data-nav data-edit="${esc(p.id)}" aria-label="Change picture for ${esc(p.name)}">${pencil}</button>` : ""}
          </div>`).join("")}
      </div>
    </div>`;
    $$("#who .who").forEach((b) => {
      b.addEventListener("click", () => pickProfile(b.dataset.pick));
      b.addEventListener("pointermove", (e) => {
        if (e.pointerType === "touch") return;
        const r = b.getBoundingClientRect();
        b.style.setProperty("--ry", ((e.clientX - r.left) / r.width - 0.5) * 14 + "deg");
        b.style.setProperty("--rx", -((e.clientY - r.top) / r.height - 0.5) * 14 + "deg");
      });
      b.addEventListener("pointerleave", () => {
        b.style.setProperty("--rx", "0deg");
        b.style.setProperty("--ry", "0deg");
      });
    });
    $$("#who [data-edit]").forEach((b) => b.addEventListener("click", () => ST.openPicker(b.dataset.edit)));
    focusFirst(app);
  }
  async function pickProfile(id) {
    S.profile = id;
    store.set("alveon_profile", id);
    const w = $("#who");
    if (w) {
      w.classList.add("leaving");
      $$(".who", w).forEach((b) => b.classList.toggle("chosen", b.dataset.pick === id));
      await new Promise((r) => setTimeout(r, 520));
    }
    await enterProfile();
  }
  async function enterProfile() {
    app.innerHTML = '<div class="center-screen"><div class="brand"><img src="img/logo.png" alt=""></div><p class="sub">Loading your library...</p></div>';
    try {
      const [lib, st] = await Promise.all([api("/api/library"), api("/api/state?profile=" + encodeURIComponent(S.profile))]);
      S.items = lib.items || [];
      S.byId = new Map(S.items.map((i) => [i.id, i]));
      S.state = Object.assign({ progress: {}, favorites: [], watched: {} }, st);
      if (ST && !window.AndroidTV) {
        try {
          S.peer = await api("/api/peer?profile=" + encodeURIComponent(S.profile));
        } catch (e) {
          S.peer = null;
        }
      }
    } catch (e) {
      if (e.status === 401) return;
      app.innerHTML = `<div class="center-screen"><div class="brand"><img src="img/logo.png" alt=""></div>
      <p class="sub">${esc(e.message)}</p>
      <p class="sub">${ST ? "Check your internet connection and the TMDb key." : "Is Jellyfin running on the laptop?"}</p>
      <button class="btn" id="retry" data-nav data-autofocus>Try again</button></div>`;
      $("#retry").addEventListener("click", enterProfile);
      focusFirst(app);
      return;
    }
    if (!location.hash || location.hash.startsWith("#/watch")) history.replaceState(null, "", "#/");
    if (window.JF) jfLoad();
    render();
  }
  const profileObj = () => S.profiles.find((p) => p.id === S.profile) || { name: "" };
  const isFav = (id) => S.state.favorites.includes(id);
  const fmtRuntime = (m) => m ? m >= 60 ? Math.floor(m / 60) + "h " + (m % 60 ? m % 60 + "m" : "") : m + "m" : "";
  const norm = (s) => String(s || "").toLowerCase().normalize("NFD").replace(/[̀-ͯ]/g, "").replace(/[^a-z0-9 ]/g, " ").replace(/\s+/g, " ").trim();
  function continueEntries() {
    const list = Object.entries(S.state.progress).map(([id, p]) => Object.assign({ id }, p)).sort((a, b) => (b.t || 0) - (a.t || 0));
    const seen = /* @__PURE__ */ new Set(), out = [];
    for (const p of list) {
      const itemId = p.series || p.id;
      if (seen.has(itemId)) continue;
      const it = S.byId.get(itemId);
      if (!it) continue;
      seen.add(itemId);
      out.push({ item: it, episodeId: p.series ? p.id : null, pos: p.pos, dur: p.dur, label: p.label || "" });
    }
    return out;
  }
  function cardHTML(it, extra = {}) {
    const pct = extra.pct != null ? Math.max(2, Math.min(100, extra.pct)) : null;
    const watched = S.state.watched && S.state.watched[it.id];
    const attrs = extra.resume ? `data-resume="${esc(extra.resume)}" data-series="${esc(extra.series || "")}"` : `data-open="${esc(it.id)}"`;
    return `<button class="card" data-nav ${attrs} aria-label="${esc(it.title)}">
    <div class="poster">
      <div class="ph">${esc(it.title)}</div>
      ${it.poster ? `<img loading="lazy" src="${posterUrl(it)}" alt="" onload="this.classList.add('ok')" onerror="this.remove()">` : ""}
      ${watched && it.type === "movie" ? `<span class="tick">${ICON.check}</span>` : ""}
    </div>
    ${pct != null ? `<div class="bar"><i style="width:${pct}%"></i></div>` : ""}
    <div class="cap">${esc(it.title)}${extra.sub ? `<small>${esc(extra.sub)}</small>` : it.year ? `<small>${esc(it.year)}</small>` : ""}</div>
  </button>`;
  }
  function rowHTML(title, cards) {
    if (!cards.length) return "";
    return `<section class="row"><h3>${esc(title)}</h3><div class="rail">${cards.join("")}</div></section>`;
  }
  function parseRoute() {
    const h = location.hash.replace(/^#\/?/, "");
    const [pathPart, query] = h.split("?");
    const parts = pathPart.split("/").filter(Boolean);
    const q = new URLSearchParams(query || "");
    return { name: parts[0] || "home", id: parts[1] || "", q };
  }
  addEventListener("hashchange", () => {
    if (S.token && S.profile && S.items) routeChanged();
  });
  function go(hash) {
    location.hash = hash;
  }
  function routeChanged() {
    const r = parseRoute();
    if (r.name === "watch") {
      if (!S.token || !S.profile) return;
      openPlayer(r.id, r.q.get("s") || "");
      return;
    }
    closePlayer(true);
    if (document.startViewTransition && !matchMedia("(prefers-reduced-motion: reduce)").matches && $("main")) document.startViewTransition(() => render());
    else render();
  }
  function render() {
    if (!S.token) return showGate();
    if (!S.profile) return showProfiles();
    const r = parseRoute();
    if (r.name === "watch") {
      openPlayer(r.id, r.q.get("s") || "");
      return;
    }
    closePlayer(true);
    if (r.name === "item") return renderItem(r.id);
    if (r.name === "search") return renderSearch();
    if (r.name === "movies" || r.name === "series" || r.name === "anime" || r.name === "list") return renderHome(r.name);
    if (r.name === "history" && ST) return renderHistory();
    if (r.name === "jf" && window.JF) return renderJf(r.id);
    renderHome("home");
  }
  const SVG = {
    clap: '<svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.8" stroke-linecap="round" stroke-linejoin="round"><path d="M4 11h16v9H4zM4 11 3 6.5l16.5-3L20.5 8M7.5 5l2.5 3.5M12.5 4l2.5 3.5"/></svg>',
    sun: '<svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.8" stroke-linecap="round"><circle cx="12" cy="12" r="4"/><path d="M12 2v2M12 20v2M2 12h2M20 12h2M4.9 4.9l1.4 1.4M17.7 17.7l1.4 1.4M4.9 19.1l1.4-1.4M17.7 6.3l1.4-1.4"/></svg>',
    search: '<svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.8" stroke-linecap="round"><circle cx="11" cy="11" r="7"/><path d="m20 20-3.5-3.5"/></svg>',
    home: '<svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.8" stroke-linejoin="round"><path d="M3 11 12 3l9 8v9a1 1 0 0 1-1 1h-5v-6H9v6H4a1 1 0 0 1-1-1z"/></svg>',
    film: '<svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.8" stroke-linecap="round"><rect x="3" y="4" width="18" height="16" rx="2"/><path d="M8 4v16M16 4v16M3 9h5M3 15h5M16 9h5M16 15h5"/></svg>',
    tv: '<svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.8" stroke-linecap="round" stroke-linejoin="round"><rect x="3" y="7" width="18" height="13" rx="2"/><path d="m8 3 4 4 4-4"/></svg>',
    grid: '<svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.8"><rect x="4" y="4" width="6.5" height="6.5" rx="1.5"/><rect x="13.5" y="4" width="6.5" height="6.5" rx="1.5"/><rect x="4" y="13.5" width="6.5" height="6.5" rx="1.5"/><rect x="13.5" y="13.5" width="6.5" height="6.5" rx="1.5"/></svg>',
    mark: '<svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.8" stroke-linejoin="round"><path d="M6 3h12v18l-6-4.5L6 21z"/></svg>',
    info: '<svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.8" stroke-linecap="round"><circle cx="12" cy="12" r="9"/><path d="M12 11v6M12 7.5v.5"/></svg>',
    left: '<svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2.2" stroke-linecap="round" stroke-linejoin="round"><path d="m15 5-7 7 7 7"/></svg>',
    right: '<svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2.2" stroke-linecap="round" stroke-linejoin="round"><path d="m9 5 7 7-7 7"/></svg>',
    plus: '<svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2.2" stroke-linecap="round"><path d="M12 5v14M5 12h14"/></svg>',
    play: '<svg viewBox="0 0 24 24" fill="currentColor"><path d="M7 4v16l14-8z"/></svg>',
    star: '<svg viewBox="0 0 24 24" fill="currentColor"><path d="m12 2.5 2.9 6 6.6.9-4.8 4.6 1.2 6.5L12 17.4 6.1 20.5l1.2-6.5L2.5 9.4l6.6-.9z"/></svg>'
  };
  function headerHTML(active) {
    const p = profileObj();
    const on = (k) => active === k ? "on" : "";
    return `
  <header class="pilltop">
    <a class="pl-logo" href="#/" data-nav aria-label="Home">${SVG.clap}</a>
    <span class="pl-sp"></span>
    <button class="pl-btn" data-nav data-go="#/search" aria-label="Search">${SVG.search}</button>
    <button class="pl-btn" data-nav data-theme-toggle aria-label="Light or dark">${SVG.sun}</button>
    <button class="pl-avatar" data-nav data-menu aria-label="Profile menu"><img src="${mediaUrl("/avatar/" + S.profile)}" alt="${esc(p.name)}"></button>
  </header>
  <nav class="pillnav" aria-label="Main">
    <button data-nav data-go="#/" class="${on("home")}" aria-label="Home">${SVG.home}</button>
    <button data-nav data-go="#/movies" class="${on("movies")}" aria-label="Movies">${SVG.film}</button>
    <button data-nav data-go="#/series" class="${on("series")}" aria-label="TV shows">${SVG.tv}</button>
    <button data-nav data-go="#/search" class="${on("search")}" aria-label="Search">${SVG.search}</button>
    <button data-nav data-more class="${["anime", "list", "history", "jf"].includes(active) ? "on" : ""}" aria-label="More">${SVG.grid}</button>
  </nav>`;
  }
  function wire(scope) {
    $$("[data-go]", scope).forEach((b) => b.addEventListener("click", () => go(b.dataset.go)));
    $$("[data-open]", scope).forEach((b) => b.addEventListener("click", () => go("#/item/" + b.dataset.open)));
    $$("[data-resume]", scope).forEach((b) => b.addEventListener("click", () => go("#/watch/" + b.dataset.resume + (b.dataset.series ? "?s=" + b.dataset.series : ""))));
    $$("[data-menu]", scope).forEach((b) => b.addEventListener("click", openMenu));
  }
  function heroItem() {
    const c = continueEntries()[0];
    if (c) return { item: c.item, resume: c };
    const withBd = S.items.filter((i) => i.backdrop);
    const pool = withBd.length ? withBd : S.items;
    if (!pool.length) return null;
    const day = Math.floor(Date.now() / 864e5);
    return { item: pool[day % pool.length] };
  }
  function renderHome(tab) {
    S.tab = tab;
    document.title = "ALV\xE9ON";
    const movies = S.items.filter((i) => i.type === "movie" && !i.anime);
    const series = S.items.filter((i) => i.type === "series" && !i.anime);
    const anime = S.items.filter((i) => i.anime);
    let body = "";
    if (tab === "home") {
      body += heroHTML();
      body += jfRowHTML();
      const cont = continueEntries();
      body += rowHTML("Continue watching", cont.map((c) => cardHTML(c.item, {
        pct: c.dur ? c.pos / c.dur * 100 : 5,
        resume: c.episodeId || c.item.id,
        series: c.episodeId ? c.item.id : "",
        sub: c.label || void 0
      })));
      const favs = S.state.favorites.map((id) => S.byId.get(id)).filter(Boolean);
      body += rowHTML("My list", favs.map((i) => cardHTML(i)));
      if (ST && S.peer && S.peer.ids.length) body += rowHTML("What " + S.peer.name + " watched", S.peer.ids.map((id) => S.byId.get(id)).filter(Boolean).map((i) => cardHTML(i)));
      body += rankRowHTML("Top 10", topTen());
      body += rankRowHTML("Trending today", trendingToday());
      ["coll", "top", "genre"].forEach((k) => {
        body += `<section class="sec slsec" data-sec="${k}">${sectionHTML(k)}</section>`;
      });
      const recent = S.items.slice().sort((a, b) => String(b.added || "").localeCompare(String(a.added || ""))).slice(0, 20);
      body += rowHTML("Recently added", recent.map((i) => cardHTML(i)));
      if (ST) body += rowHTML("Anime", anime.filter((i) => i.type === "series").slice(0, 40).map((i) => cardHTML(i)));
      if (ST) body += rowHTML("Anime movies", anime.filter((i) => i.type === "movie").slice(0, 40).map((i) => cardHTML(i)));
    } else {
      body += '<div class="noheader-pad"></div>';
      if (tab === "anime") {
        const f = S.animeFilter || "all";
        body += `<div class="chips" style="padding:0 var(--pad) 14px;display:flex;gap:8px">${["all", "series", "movie"].map((k) => `<button class="btn ${f === k ? "on" : "glass"}" data-nav data-afilter="${k}">${k === "all" ? "All anime" : k === "series" ? "Series" : "Movies"}</button>`).join("")}</div>`;
      }
      let list = tab === "movies" ? movies : tab === "series" ? series : tab === "anime" ? anime.filter((i) => (S.animeFilter || "all") === "all" || i.type === S.animeFilter) : S.state.favorites.map((id) => S.byId.get(id)).filter(Boolean);
      if (S.gridTab !== tab) {
        S.gridTab = tab;
        S.gridPages = 1;
      }
      const capN = S.device === "tv" ? 72 * (S.gridPages || 1) : Infinity;
      const shown = list.slice(0, capN);
      body += `<div class="grid">${shown.map((i) => cardHTML(i)).join("")}</div>`;
      if (list.length > shown.length) body += `<div class="morewrap"><button class="btn glass" data-nav id="grid-more">Show more (${list.length - shown.length} left)</button></div>`;
      if (!list.length) body += `<p class="empty">${tab === "list" ? 'Your list is empty. Open a title and press "My list".' : "Nothing here yet."}</p>`;
    }
    if (!S.items.length) body += '<p class="empty" style="padding-top:120px">Your library is empty. Add your movie folders in Jellyfin and scan the libraries.</p>';
    app.innerHTML = `${headerHTML(tab)}<main class="page">${body}</main>`;
    wire(app);
    jfWire(app);
    if (tab === "home") homeWire(app);
    const gm = $("#grid-more", app);
    if (gm) gm.addEventListener("click", () => {
      const y = window.scrollY;
      S.gridPages = (S.gridPages || 1) + 1;
      renderHome(tab);
      window.scrollTo(0, y);
    });
    if (ST && !window.AndroidTV && tab === "home") api("/api/peer?profile=" + encodeURIComponent(S.profile)).then((pr) => {
      if (JSON.stringify(pr) !== JSON.stringify(S.peer)) {
        S.peer = pr;
        if (S.tab === "home" && window.scrollY < 40) renderHome("home");
      }
    }).catch(() => {
    });
    $$("[data-afilter]", app).forEach((b) => b.addEventListener("click", () => {
      S.animeFilter = b.dataset.afilter;
      renderHome("anime");
    }));
    if (S.device === "tv") focusFirst(app);
  }
  async function getSeasons(id) {
    if (S.seasonsCache.has(id)) return S.seasonsCache.get(id);
    const r = await api("/api/series/" + id);
    S.seasonsCache.set(id, r.seasons || []);
    return r.seasons || [];
  }
  function nextUpFor(seriesId, seasons) {
    const flat = seasons.flatMap((s) => s.episodes.map((e) => Object.assign({ season: s.num }, e)));
    if (!flat.length) return null;
    const inProg = flat.filter((e) => S.state.progress[e.id]).sort((a, b) => (S.state.progress[b.id].t || 0) - (S.state.progress[a.id].t || 0))[0];
    if (inProg) return { ep: inProg, resume: true };
    const watched = flat.filter((e) => S.state.watched[e.id]);
    if (watched.length) {
      const lastIdx = Math.max(...watched.map((e) => flat.indexOf(e)));
      if (flat[lastIdx + 1]) return { ep: flat[lastIdx + 1], resume: false };
    }
    return { ep: flat[0], resume: false };
  }
  const epLabel = (e, season) => "S" + season + " E" + e.num + (e.title ? " - " + e.title : "");
  async function renderItem(id) {
    const it = S.byId.get(id);
    if (!it) {
      go("#/");
      return;
    }
    document.title = it.title + " - ALV\xE9ON";
    const bd = it.backdrop ? mediaUrl("/img/" + it.id + "?type=Backdrop&w=1280") : it.poster ? posterUrl(it, 600) : "";
    const meta = [it.year, it.rating ? "&#9733; " + it.rating : "", it.type === "movie" ? fmtRuntime(it.runtime) : "Series", it.rated].filter(Boolean);
    const prog = S.state.progress[it.id];
    app.innerHTML = `${headerHTML("")}
    <main class="detail"><div class="bgimg" style="background-image:url('${bd}')"></div>
      <div class="body">
        <h1>${esc(it.title)}</h1>
        <div class="meta">${meta.map((m, i) => i === 3 ? `<span class="pill">${esc(m)}</span>` : `<span>${m}</span>`).join("")}</div>
        <div class="chips">${(it.genres || []).map((g) => `<span class="chip">${esc(g)}</span>`).join("")}</div>
        <p class="overview">${esc(it.overview)}</p>
        <div class="actions" id="d-actions" style="display:flex;gap:12px;flex-wrap:wrap">
          ${it.type === "movie" ? `<button class="btn" data-nav data-autofocus data-resume="${esc(it.id)}">${ICON.play} ${prog ? "Resume" : "Play"}</button>` : '<button class="btn" id="d-play" data-nav data-autofocus>' + ICON.play + " Play</button>"}
          <button class="btn glass fav ${isFav(it.id) ? "on" : ""}" id="d-fav" data-nav><span class="sw">${ICON.plus.replace('class="icon"', 'class="icon sa"')}${ICON.check.replace('class="icon"', 'class="icon sb"')}</span><span class="lbl"><i>My list</i><i>In my list</i></span></button>
          ${ST && it.type === "movie" ? `<button class="btn ghost" data-nav id="d-watch">${S.state.watched[it.id] ? "Watched &#10003;" : "Mark watched"}</button>` : ""}
          <button class="btn ghost" data-nav id="d-back">Back</button>
        </div>
        <div id="d-eps"></div>
      </div></main>`;
    wire(app);
    $("#d-back").addEventListener("click", () => history.length > 1 ? history.back() : go("#/"));
    $("#d-fav").addEventListener("click", () => toggleFav(it.id, $("#d-fav")));
    const dw = $("#d-watch");
    if (dw) dw.addEventListener("click", () => {
      const on = !S.state.watched[it.id];
      if (on) S.state.watched[it.id] = Date.now();
      else delete S.state.watched[it.id];
      ST.saveState();
      dw.innerHTML = on ? "Watched &#10003;" : "Mark watched";
      toast(on ? "Marked as watched" : "Marked as not watched");
    });
    if (it.type === "series") {
      const box = $("#d-eps");
      box.innerHTML = '<p class="sub" style="color:var(--mut)">Loading episodes...</p>';
      let seasons;
      try {
        seasons = await getSeasons(it.id);
      } catch (e) {
        box.innerHTML = `<p class="empty" style="padding:0">${esc(e.message)}</p>`;
        return;
      }
      if (parseRoute().id !== id) return;
      const nu = nextUpFor(it.id, seasons);
      const playBtn = $("#d-play");
      if (nu && playBtn) {
        playBtn.innerHTML = ICON.play + " " + (nu.resume ? "Resume " : "Play ") + "S" + nu.ep.season + " E" + nu.ep.num;
        playBtn.addEventListener("click", () => go("#/watch/" + nu.ep.id + "?s=" + it.id));
      } else if (playBtn) playBtn.remove();
      let cur = nu ? nu.ep.season : seasons[0] && seasons[0].num;
      const draw = () => {
        const s = seasons.find((x) => x.num === cur) || seasons[0];
        if (!s) {
          box.innerHTML = '<p class="empty" style="padding:0">No episodes found.</p>';
          return;
        }
        box.innerHTML = `
        <div class="seasonbar">
          <label class="seasel"><select id="d-season" aria-label="Season">${seasons.map((x) => `<option value="${x.num}" ${x.num === s.num ? "selected" : ""}>${esc(x.name)}</option>`).join("")}</select></label>
          <span class="epcount">${s.episodes.length} episodes</span>
        </div>
        <div class="eps">${s.episodes.map((e) => {
          const p = S.state.progress[e.id];
          const pct = p && p.dur ? p.pos / p.dur * 100 : S.state.watched[e.id] ? 100 : 0;
          return `<button class="ep" data-nav data-ep="${esc(e.id)}">
      <span class="th">${e.thumb ? `<img loading="lazy" src="${mediaUrl("/img/" + e.id + "?type=Primary&w=320")}" alt="" onerror="this.remove()">` : `<em>${e.num}</em>`}<span class="pi">${ICON.play}</span>${e.runtime ? `<span class="dur">${e.runtime}m</span>` : ""}${pct ? `<span class="bar"><i style="width:${pct}%"></i></span>` : ""}</span>
      <span class="t"><small>E${e.num}</small><b>${esc(e.title)}</b><span>${esc(e.overview || "")}</span></span></button>`;
        }).join("")}</div>`;
        const sel = $("#d-season", box);
        if (sel) sel.addEventListener("change", () => {
          cur = Number(sel.value);
          draw();
        });
        $$("[data-ep]", box).forEach((b) => b.addEventListener("click", () => go("#/watch/" + b.dataset.ep + "?s=" + it.id)));
      };
      draw();
    }
  }
  async function toggleFav(id, btn) {
    const on = !isFav(id);
    S.state.favorites = on ? [id].concat(S.state.favorites.filter((x) => x !== id)) : S.state.favorites.filter((x) => x !== id);
    if (btn) btn.classList.toggle("on", on);
    toast(on ? "Added to your list" : "Removed from your list");
    try {
      await api("/api/favorite", { method: "POST", body: { profile: S.profile, id, on } });
    } catch (e) {
      toast("Could not save your list");
    }
  }
  function ago(t) {
    if (!t) return "Earlier";
    const m = Math.max(1, Math.round((Date.now() - t) / 6e4));
    if (m < 60) return m + " min ago";
    const h = Math.round(m / 60);
    if (h < 24) return h + (h === 1 ? " hour ago" : " hours ago");
    const d = Math.round(h / 24);
    return d < 30 ? d + (d === 1 ? " day ago" : " days ago") : new Date(t).toLocaleDateString();
  }
  async function renderHistory() {
    S.tab = "history";
    document.title = "History - ALV\xE9ON";
    app.innerHTML = `${headerHTML("history")}<main class="page"><div class="noheader-pad"></div><p class="empty" style="padding:0 var(--pad)">Loading history...</p></main>`;
    wire(app);
    let h;
    try {
      h = await api("/api/history?profile=" + encodeURIComponent(S.profile));
    } catch (e) {
      $(".empty", app).textContent = e.message;
      return;
    }
    if (S.tab !== "history") return;
    const sides = [h.peer, h.me];
    let cur = S.histTab || 0;
    const draw = () => {
      const side = sides[cur], rows = side.rows;
      $("main", app).innerHTML = `<div class="noheader-pad"></div>
      <div class="chips" style="padding:0 var(--pad) 14px;display:flex;gap:8px">${sides.map((x, i) => `<button class="btn ${i === cur ? "on" : "glass"}" data-nav data-htab="${i}">${i === 0 ? esc(x.name) + "'s history" : "My history"}</button>`).join("")}</div>
      <div class="hist">${rows.length ? rows.map((r) => {
        const it = S.byId.get(r.id);
        if (!it) return "";
        return `<button class="hrow" data-nav data-open="${esc(r.id)}"><img src="${mediaUrl("/img/" + r.id + "?type=Primary&w=200")}" alt="" onerror="this.style.visibility='hidden'"><span class="t"><b>${esc(it.title)}</b><small>${[r.label, r.done ? "Watched" : "Started", ago(r.t)].filter(Boolean).join(" \xB7 ")}</small></span></button>`;
      }).join("") : `<p class="empty">${esc(side.name)} hasn't watched anything yet.</p>`}</div>`;
      wire(app);
      $$("[data-htab]", app).forEach((b) => b.addEventListener("click", () => {
        cur = S.histTab = Number(b.dataset.htab);
        draw();
      }));
    };
    draw();
  }
  function jfState() {
    return S.jf || (S.jf = { items: [], loaded: false, loading: false, scanning: false, error: "", server: "", token: "" });
  }
  function jfImg(id, h) {
    const j = jfState();
    return `${j.server}/Items/${id}/Images/Primary?maxHeight=${h}&quality=90&api_key=${j.token}`;
  }
  function jfCardHTML(it) {
    const sub = [it.ProductionYear, it.Type === "Series" ? "Series" : ""].filter(Boolean).join(" \xB7 ");
    return `<button class="card" data-nav data-jf="${esc(it.Id)}" aria-label="${esc(it.Name)}">
    <div class="poster"><div class="ph">${esc(it.Name)}</div>${it.ImageTags && it.ImageTags.Primary ? `<img loading="lazy" src="${jfImg(it.Id, 450)}" alt="" onload="this.classList.add('ok')" onerror="this.remove()">` : ""}</div>
    <div class="cap">${esc(it.Name)}${sub ? `<small>${esc(sub)}</small>` : ""}</div></button>`;
  }
  function jfRowHTML() {
    if (!window.JF) return "";
    const j = jfState(), st = JF.status();
    const textCard = (id, icon, title, sub, button) => `<${button ? "button" : "div"} class="card jfc" ${button ? `data-nav id="${id}"` : ""}><div class="poster"><div class="ph jfph">${icon}</div></div><div class="cap">${esc(title)}<small>${esc(sub)}</small></div></${button ? "button" : "div"}>`;
    let cards;
    if (!st.configured) cards = [textCard("jf-setup", "&#9881;", "Set up Jellyfin", "Enter your password", true)];
    else {
      cards = [textCard("jf-reload", "&#8635;", "Reload Jellyfin", j.scanning ? "Scanning..." : "Find new files", true)];
      if (j.error) cards.push(textCard("jf-retry", "!", "Could not connect", j.error.slice(0, 60), true));
      else if (!j.loaded) cards.push(textCard("", "...", "Loading Jellyfin", st.server, false));
      else if (!j.items.length) cards.push(textCard("", "0", "Nothing found", "Add files, then Reload", false));
      else j.items.forEach((it) => cards.push(jfCardHTML(it)));
    }
    return `<section class="row jf"><h3>Jellyfin <small>${esc(st.server)}</small></h3><div class="rail">${cards.join("")}</div></section>`;
  }
  function jfWire(scope) {
    if (!window.JF) return;
    const on = (sel, fn) => {
      const b = $(sel, scope);
      if (b) b.addEventListener("click", fn);
    };
    on("#jf-reload", jfReload);
    on("#jf-setup", jfSettings);
    on("#jf-retry", () => jfLoad());
    $$("[data-jf]", scope).forEach((b) => b.addEventListener("click", () => go("#/jf/" + b.dataset.jf)));
  }
  function jfUpdateRow() {
    const old = $(".row.jf", app);
    if (!old || S.tab !== "home") return;
    const tmp = document.createElement("div");
    tmp.innerHTML = jfRowHTML();
    const neu = tmp.firstElementChild;
    const rail = $(".rail", old), keep = rail ? rail.scrollLeft : 0, had = old.contains(document.activeElement);
    old.replaceWith(neu);
    $(".rail", neu).scrollLeft = keep;
    jfWire(neu);
    if (had) {
      const b = $("#jf-reload", neu) || $(".card", neu);
      if (b) b.focus();
    }
  }
  async function jfLoad(quiet) {
    const j = jfState();
    if (!JF.status().configured) {
      jfUpdateRow();
      return;
    }
    if (!quiet) {
      j.error = "";
      j.loading = true;
    }
    try {
      const r = await JF.items();
      j.items = r.items || [];
      j.server = r.server;
      j.token = r.token;
      j.loaded = true;
      j.error = "";
    } catch (e) {
      if (!quiet) {
        j.error = e.message;
      }
    }
    j.loading = false;
    jfUpdateRow();
  }
  async function jfReload() {
    const j = jfState();
    if (j.scanning) return;
    j.scanning = true;
    jfUpdateRow();
    toast("Asking Jellyfin to look for new files...");
    try {
      await JF.refresh();
    } catch (e) {
      j.scanning = false;
      jfUpdateRow();
      toast(e.message, 5e3);
      return;
    }
    for (const wait of [5e3, 1e4, 15e3]) {
      await new Promise((r) => setTimeout(r, wait));
      await jfLoad(true);
    }
    j.scanning = false;
    jfUpdateRow();
    toast("Jellyfin is up to date (" + j.items.length + " titles)");
  }
  function jfSettings() {
    const st = JF.status(), sh = $("#sheet");
    sh.innerHTML = `<div class="panel add" role="dialog" aria-label="Jellyfin settings"><h4>Jellyfin settings</h4>
    <form id="jf-form" autocomplete="off">
      <label>Server address<input id="jf-s" value="${esc(st.server)}" placeholder="http://192.168.1.55:8096"></label>
      <label>Username<input id="jf-u" value="${esc(st.user)}"></label>
      <label>Password<input id="jf-p" type="password" placeholder="${st.configured ? "leave empty to keep the saved one" : ""}"></label>
      <button class="btn" type="submit" data-nav>Save and connect</button>
      <button class="btn ghost" type="button" data-nav id="jf-x">Close</button>
    </form></div>`;
    sh.classList.remove("hidden", "closing");
    const close = () => {
      sh.classList.add("hidden");
      sh.innerHTML = "";
    };
    sh.onclick = (e) => {
      if (e.target === sh) close();
    };
    $("#jf-x").onclick = close;
    $("#jf-form").onsubmit = (e) => {
      e.preventDefault();
      JF.save($("#jf-s").value, $("#jf-u").value, $("#jf-p").value);
      close();
      jfState().loaded = false;
      toast("Connecting to Jellyfin...");
      jfLoad();
    };
    const f = $("#jf-p");
    if (f) f.focus();
  }
  async function renderJf(id) {
    S.tab = "jf";
    document.title = "Jellyfin - ALV\xE9ON";
    const j = jfState();
    let it = j.items.find((x) => x.Id === id);
    if (!it) {
      await jfLoad();
      it = j.items.find((x) => x.Id === id);
    }
    if (!it) {
      go("#/");
      return;
    }
    const poster = it.ImageTags && it.ImageTags.Primary ? `<img class="jfp" src="${jfImg(it.Id, 600)}" alt="">` : "";
    const resume = (x) => Math.round((x.UserData && x.UserData.PlaybackPositionTicks || 0) / 1e4);
    const mins = it.RunTimeTicks ? Math.round(it.RunTimeTicks / 6e8) + " min" : "";
    const meta = [it.ProductionYear, it.CommunityRating ? "&#9733; " + Math.round(it.CommunityRating * 10) / 10 : "", it.Type === "Movie" ? mins : "Series"].filter(Boolean);
    app.innerHTML = `${headerHTML("home")}<main class="page jfd"><div class="noheader-pad"></div>
    <div class="jfbox">${poster}<div class="jft"><h2>${esc(it.Name)}</h2><div class="meta">${meta.map((m) => `<span>${m}</span>`).join("")}</div>
      <p>${esc(it.Overview || "")}</p>
      <div class="actions">${it.Type === "Movie" ? `<button class="btn" data-nav data-autofocus id="jf-play">${ICON.play} ${resume(it) ? "Resume" : "Play"}</button>` : ""}<button class="btn glass" data-nav data-go="#/">Back</button></div></div></div>
    <div id="jf-eps"></div></main>`;
    wire(app);
    const pb = $("#jf-play");
    if (pb) pb.addEventListener("click", () => JF.play(it.Id, it.Name, resume(it)));
    if (it.Type !== "Series") return;
    const box = $("#jf-eps");
    box.innerHTML = '<p class="empty">Loading episodes...</p>';
    let eps;
    try {
      eps = (await JF.episodes(it.Id)).items || [];
    } catch (e) {
      box.innerHTML = `<p class="empty">${esc(e.message)}</p>`;
      return;
    }
    if (!eps.length) {
      box.innerHTML = '<p class="empty">No episodes found.</p>';
      return;
    }
    const seasons = {};
    eps.forEach((e) => {
      const n = e.ParentIndexNumber == null ? 0 : e.ParentIndexNumber;
      (seasons[n] = seasons[n] || []).push(e);
    });
    const nums = Object.keys(seasons).map(Number).sort((a, b) => a - b);
    let cur = nums[0];
    const draw = () => {
      const list = seasons[cur];
      box.innerHTML = `<div class="seasonbar"><label class="seasel"><select id="jf-season" aria-label="Season">${nums.map((n) => `<option value="${n}" ${n === cur ? "selected" : ""}>${n === 0 ? "Specials" : "Season " + n}</option>`).join("")}</select></label><span class="epcount">${list.length} episodes</span></div>
      <div class="eps">${list.map((e) => `<button class="ep" data-nav data-jfep="${esc(e.Id)}"><span class="th">${e.ImageTags && e.ImageTags.Primary ? `<img loading="lazy" src="${jfImg(e.Id, 320)}" alt="" onerror="this.remove()">` : `<em>${e.IndexNumber || ""}</em>`}<span class="pi">${ICON.play}</span>${e.RunTimeTicks ? `<span class="dur">${Math.round(e.RunTimeTicks / 6e8)}m</span>` : ""}</span><span class="t"><small>E${e.IndexNumber || ""}</small><b>${esc(e.Name)}</b><span>${esc(e.Overview || "")}</span></span></button>`).join("")}</div>`;
      $("#jf-season", box).addEventListener("change", (ev) => {
        cur = Number(ev.target.value);
        draw();
      });
      $$("[data-jfep]", box).forEach((b) => b.addEventListener("click", () => {
        const e = list.find((x) => x.Id === b.dataset.jfep);
        JF.play(e.Id, `${it.Name} S${e.ParentIndexNumber || 0} E${e.IndexNumber || 0}`, resume(e));
      }));
    };
    draw();
  }
  const COLLS = [
    { id: "netflix", name: "Netflix", test: (i) => /^Netflix/.test(i.sec || "") },
    { id: "disney", name: "Disney+", test: (i) => /Disney\+/.test(i.sec || "") },
    { id: "prime", name: "Prime Video", test: (i) => /Prime/.test(i.sec || "") },
    { id: "hbo", name: "HBO Max", test: (i) => /HBO/.test(i.sec || "") },
    { id: "marvel", name: "Marvel", test: (i) => /Marvel|MCU/i.test(i.sec || "") },
    { id: "anime", name: "Anime", test: (i) => !!i.anime }
  ];
  const stars = (r) => {
    const n = Math.max(0, Math.min(5, Math.round((r || 0) / 2)));
    return '<span class="stars">' + SVG.star.repeat(n) + '<span class="off">' + SVG.star.repeat(5 - n) + "</span></span>";
  };
  const kind = (i) => i.type === "movie" ? "Movie" : "TV Show";
  const bdUrl = (i) => i.backdrop ? mediaUrl("/img/" + i.id + "?type=Backdrop&w=1280") : i.poster ? posterUrl(i, 600) : "";
  const secHead = (t) => `<h2 class="sec-h">${esc(t.toUpperCase())}</h2>`;
  function heroPool() {
    const ok = (i) => i.backdrop && i.overview && !i.custom;
    let l = S.items.filter((i) => ok(i) && i.rating >= 6.5 && Number(i.year) >= 2023).sort((a, b) => b.rating - a.rating).slice(0, 8);
    if (l.length < 3) l = S.items.filter(ok).sort((a, b) => b.rating - a.rating).slice(0, 8);
    return l;
  }
  function heroHTML() {
    const pool = heroPool();
    if (!pool.length) return '<div class="noheader-pad"></div>';
    return `<section class="hero2" data-hero>${pool.map((it, i) => {
      const play = it.type === "movie" ? `data-resume="${esc(it.id)}" data-series=""` : `data-open="${esc(it.id)}"`;
      return `<article class="hs ${i === 0 ? "on" : ""}"><img class="hbg" src="${bdUrl(it)}" alt="" onerror="this.remove()"><div class="hshade"></div>
      <div class="hbody"><h2 class="htitle">${esc(it.title)}</h2>
        <div class="hrate">${stars(it.rating)}<span class="match">${Math.round((it.rating || 0) * 10)}% Match</span><span>${esc(it.year)}</span></div>
        <div class="hchips">${(it.genres || []).slice(0, 2).map((g) => `<span class="chip3">${esc(g)}</span>`).join("")}</div>
        <p class="hdesc">${esc(it.overview)}</p>
        <div class="hact"><button class="playbig" data-nav ${i === 0 ? "data-autofocus" : ""} ${play}>${SVG.play}<span>Play</span></button>
          <button class="round2 ${isFav(it.id) ? "on" : ""}" data-nav data-hfav="${esc(it.id)}" aria-label="My list">${SVG.mark}</button>
          <button class="round2" data-nav data-open="${esc(it.id)}" aria-label="More info">${SVG.info}</button></div></div></article>`;
    }).join("")}
    <button class="harr prev" data-nav data-hprev aria-label="Previous">${SVG.left}</button><button class="harr next" data-nav data-hnext aria-label="Next">${SVG.right}</button>
    <div class="hdots">${pool.map((_, i) => `<i class="${i === 0 ? "on" : ""}"></i>`).join("")}</div></section>`;
  }
  function topTen() {
    return S.items.filter((i) => i.poster && i.rating >= 6.5 && Number(i.year) >= 2024 && !i.custom).sort((a, b) => b.rating - a.rating).slice(0, 10);
  }
  function trendingToday() {
    const d = /* @__PURE__ */ new Date();
    let seed = d.getFullYear() * 400 + d.getMonth() * 31 + d.getDate();
    const rnd = () => {
      seed = (seed * 1664525 + 1013904223) % 4294967296;
      return seed / 4294967296;
    };
    const pool = S.items.filter((i) => i.poster && i.rating >= 7 && Number(i.year) >= 2015 && !i.custom);
    for (let i = pool.length - 1; i > 0; i--) {
      const j = Math.floor(rnd() * (i + 1));
      [pool[i], pool[j]] = [pool[j], pool[i]];
    }
    return pool.slice(0, 10);
  }
  function rankCardHTML(it, n) {
    return `<button class="card rank" data-nav data-open="${esc(it.id)}" aria-label="${esc(it.title)}">
    <div class="poster"><div class="ph">${esc(it.title)}</div><img loading="lazy" src="${posterUrl(it, 360)}" alt="" onload="this.classList.add('ok')" onerror="this.remove()"><span class="rk"><small>TOP</small><b>${String(n).padStart(2, "0")}</b></span></div>
    <div class="cap rcap">${esc(it.title)}<small class="rm">${SVG.star}${it.rating || "-"}<i>&middot;</i>${esc(it.year)}<i>&middot;</i>${kind(it)}</small></div></button>`;
  }
  function rankRowHTML(title, list) {
    if (!list.length) return "";
    return `<section class="sec">${secHead(title)}<div class="rail rankrail">${list.map((it, i) => rankCardHTML(it, i + 1)).join("")}</div></section>`;
  }
  const uiState = () => S.ui || (S.ui = { coll: { tile: "netflix", type: "movie", idx: 0 }, top: { type: "movie", idx: 0 }, genre: { type: "movie", g: "", idx: 0 } });
  function genreNames() {
    const c = {};
    S.items.forEach((i) => (i.genres || []).forEach((g) => {
      c[g] = (c[g] || 0) + 1;
    }));
    return Object.entries(c).filter(([, n]) => n >= 5).sort((a, b) => b[1] - a[1]).slice(0, 12).map(([g]) => g);
  }
  function secList(key) {
    const u = uiState()[key];
    let l = S.items.filter((i) => i.type === u.type && (i.backdrop || i.poster) && !i.custom);
    if (key === "coll") {
      const c = COLLS.find((x) => x.id === u.tile) || COLLS[0];
      l = l.filter(c.test);
    }
    if (key === "top") l = l.filter((i) => i.rating >= 7.5);
    if (key === "genre") {
      if (!u.g) u.g = genreNames()[0] || "";
      l = l.filter((i) => (i.genres || []).includes(u.g));
    }
    return l.sort((a, b) => (b.rating || 0) - (a.rating || 0)).slice(0, 40);
  }
  function slideHTML(it, idx, n) {
    const bd = bdUrl(it);
    return `<div class="slide"><div class="slmedia"><button class="slbg" data-nav data-open="${esc(it.id)}" aria-label="${esc(it.title)}">${bd ? `<img src="${bd}" alt="" onerror="this.remove()">` : ""}</button>
      <button class="slplay" data-nav data-splay="${esc(it.id)}" aria-label="Play">${SVG.play}</button>
      <button class="sladd ${isFav(it.id) ? "on" : ""}" data-nav data-sfav="${esc(it.id)}" aria-label="My list">${SVG.plus}</button>
      ${n > 1 ? `<button class="slnav prev" data-nav data-slprev aria-label="Previous">${SVG.left}</button><button class="slnav next" data-nav data-slnext aria-label="Next">${SVG.right}</button>` : ""}</div>
    <div class="sltitle">${esc(it.title)}</div>
    <div class="slmeta"><span class="chip3">${kind(it).toUpperCase()}</span><span>${esc(it.year)}</span><span class="slrate">${SVG.star}${it.rating || "-"}</span></div></div>`;
  }
  function sectionHTML(key) {
    const u = uiState()[key];
    const heads = { coll: "Streaming collections", top: "Top rated", genre: "Browse by genre" };
    let extra = "";
    if (key === "coll") extra = `<div class="tiles">${COLLS.map((c) => `<button class="tile ${u.tile === c.id ? "on" : ""}" data-nav data-tile="${c.id}">${c.name}</button>`).join("")}</div>`;
    if (key === "genre") {
      if (!u.g) u.g = genreNames()[0] || "";
      extra = `<div class="gpills">${genreNames().map((g) => `<button class="gp ${u.g === g ? "on" : ""}" data-nav data-g="${esc(g)}">${esc(g)}</button>`).join("")}</div>`;
    }
    const list = secList(key), idx = Math.min(u.idx, Math.max(0, list.length - 1)), it = list[idx];
    const title = key === "coll" ? (COLLS.find((c) => c.id === u.tile) || COLLS[0]).name : key === "top" ? "Top rated" : u.g;
    return `${secHead(heads[key])}
    <div class="secbar"><div class="seg2"><button data-nav data-segtype="movie" class="${u.type === "movie" ? "on" : ""}">Movies</button><button data-nav data-segtype="series" class="${u.type === "series" ? "on" : ""}">TV Shows</button></div>
      <button class="allbtn" data-nav data-go="#/${u.type === "movie" ? "movies" : "series"}">${key === "coll" ? "All titles" : "Browse all"} ${SVG.right}</button></div>
    ${extra}
    <div class="slhead"><h3>${esc(title)}</h3><span class="chip2">${u.type === "movie" ? "Movies" : "TV Shows"}</span></div>
    ${it ? slideHTML(it, idx, list.length) : '<p class="empty" style="padding:10px 0">Nothing here yet.</p>'}`;
  }
  function bindSec(sec) {
    const key = sec.dataset.sec, u = uiState()[key];
    const redraw = () => {
      sec.innerHTML = sectionHTML(key);
      wire(sec);
      bindSec(sec);
    };
    const on = (sel, fn) => $$(sel, sec).forEach((b) => b.addEventListener("click", () => fn(b)));
    on("[data-segtype]", (b) => {
      u.type = b.dataset.segtype;
      u.idx = 0;
      redraw();
    });
    on("[data-tile]", (b) => {
      u.tile = b.dataset.tile;
      u.idx = 0;
      redraw();
    });
    on("[data-g]", (b) => {
      u.g = b.dataset.g;
      u.idx = 0;
      redraw();
    });
    const step = (d) => {
      const n = secList(key).length || 1;
      u.idx = (u.idx + d + n) % n;
      redraw();
    };
    on("[data-slprev]", () => step(-1));
    on("[data-slnext]", () => step(1));
    on("[data-sfav]", (b) => toggleFav(b.dataset.sfav, b));
    on("[data-splay]", (b) => {
      const it = S.byId.get(b.dataset.splay);
      go(it && it.type === "movie" ? "#/watch/" + it.id : "#/item/" + b.dataset.splay);
    });
  }
  function homeWire(scope) {
    $$("[data-sec]", scope).forEach(bindSec);
    clearInterval(S.heroTimer);
    const h = $("[data-hero]", scope);
    if (!h) return;
    const slides = $$(".hs", h), dots = $$(".hdots i", h);
    let cur = 0;
    const show = (n) => {
      cur = (n + slides.length) % slides.length;
      slides.forEach((x, i) => x.classList.toggle("on", i === cur));
      dots.forEach((d, i) => d.classList.toggle("on", i === cur));
    };
    $("[data-hprev]", h).addEventListener("click", () => show(cur - 1));
    $("[data-hnext]", h).addEventListener("click", () => show(cur + 1));
    dots.forEach((d, i) => d.addEventListener("click", () => show(i)));
    $$("[data-hfav]", h).forEach((b) => b.addEventListener("click", () => toggleFav(b.dataset.hfav, b)));
    S.heroTimer = setInterval(() => {
      if (S.tab !== "home" || document.hidden || !document.body.contains(h)) {
        clearInterval(S.heroTimer);
        return;
      }
      show(cur + 1);
    }, 8e3);
  }
  function openMore() {
    const sh = $("#sheet");
    const item = (hash, label, icon) => `<button class="btn glass moreit" data-nav data-go2="${hash}">${icon}<span>${label}</span></button>`;
    sh.innerHTML = `<div class="panel" role="dialog" aria-label="More"><h4>More</h4><div class="moregrid">
    ${ST ? item("#/anime", "Anime", SVG.tv) : ""}${item("#/list", "My list", SVG.mark)}${ST && !window.AndroidTV ? item("#/history", "History", SVG.info) : ""}
    <button class="btn glass moreit" data-nav id="more-menu">${SVG.clap}<span>Profile and settings</span></button></div>
    <button class="btn ghost" data-nav id="more-x">Close</button></div>`;
    sh.classList.remove("hidden", "closing");
    const close = () => {
      sh.classList.add("hidden");
      sh.innerHTML = "";
    };
    sh.onclick = (e) => {
      if (e.target === sh) close();
    };
    $("#more-x").onclick = close;
    $$("[data-go2]", sh).forEach((b) => b.addEventListener("click", () => {
      close();
      go(b.dataset.go2);
    }));
    $("#more-menu").onclick = () => {
      close();
      openMenu();
    };
  }
  function applyTheme() {
    document.documentElement.dataset.theme = store.get("alveon_theme") || "dark";
  }
  document.addEventListener("click", (e) => {
    if (e.target.closest("[data-theme-toggle]")) {
      store.set("alveon_theme", (store.get("alveon_theme") || "dark") === "light" ? "dark" : "light");
      applyTheme();
      return;
    }
    if (e.target.closest("[data-more]")) openMore();
  });
  applyTheme();
  function renderSearch() {
    S.tab = "search";
    document.title = "Search - ALV\xE9ON";
    app.innerHTML = `${headerHTML("search")}
    <main class="page"><div class="searchbar"><input id="q" type="search" placeholder="Search movies and series" autocomplete="off" data-nav data-autofocus></div>
    <div id="res" class="grid"></div></main>`;
    wire(app);
    const input = $("#q"), res = $("#res");
    const run = () => {
      const q = norm(input.value);
      if (!q) {
        res.innerHTML = '<p class="empty" style="grid-column:1/-1;padding:0">Type a title.</p>';
        return;
      }
      const words = q.split(" ");
      const hits = S.items.filter((i) => {
        const t = norm(i.title);
        return words.every((w) => t.includes(w));
      });
      res.innerHTML = hits.length ? hits.map((i) => cardHTML(i)).join("") : `<p class="empty" style="grid-column:1/-1;padding:0">No results.${ST ? ' <button class="chip" data-nav id="s-add">Add it</button>' : ""}</p>`;
      const sa = $("#s-add");
      if (sa) sa.onclick = () => ST.openAdd(input.value);
      wire(res);
    };
    input.addEventListener("input", debounce(run, 120));
    run();
    if (S.device !== "tv") input.focus();
  }
  function openMenu() {
    const sh = $("#sheet");
    const forced = store.get("alveon_device") || "auto";
    sh.innerHTML = `<div class="panel" role="dialog" aria-label="Menu">
    <h4>${esc(profileObj().name)}</h4>
    ${window.AndroidTV ? "" : '<button class="btn glass" data-nav data-autofocus id="m-switch">Switch profile</button>'}
    ${ST ? '<button class="btn glass" data-nav id="m-hist">History</button>' + (window.JF ? '<button class="btn glass" data-nav id="m-jf">Jellyfin settings</button>' : "") + '<button class="btn glass" data-nav id="m-add">Add a title</button><button class="btn glass" data-nav id="m-pic">Change picture</button>' : ""}
    <h4>Layout</h4>
    <div class="seg">${["auto", "phone", "laptop"].map((d) => `<button class="opt ${forced === d ? "on" : ""}" data-nav data-layout="${d}">${d === "auto" ? "Auto" : d[0].toUpperCase() + d.slice(1)}</button>`).join("")}</div>
    <button class="btn ghost" data-nav id="m-lock">Lock this device</button>
    <button class="btn ghost" data-nav id="m-close">Close</button></div>`;
    sh.classList.remove("hidden", "closing");
    sh.onclick = (e) => {
      if (e.target === sh) closeMenu();
    };
    $("#m-close").onclick = closeMenu;
    const mj = $("#m-jf");
    if (mj) mj.onclick = () => {
      closeMenu();
      jfSettings();
    };
    const mh = $("#m-hist");
    if (mh) mh.onclick = () => {
      closeMenu();
      go("#/history");
    };
    const ma = $("#m-add");
    if (ma) ma.onclick = () => {
      closeMenu();
      ST.openAdd();
    };
    const mp = $("#m-pic");
    if (mp) mp.onclick = () => {
      closeMenu();
      ST.openPicker(S.profile);
    };
    const msw = $("#m-switch");
    if (msw) msw.onclick = () => {
      closeMenu();
      S.profile = "";
      store.del("alveon_profile");
      showProfiles();
    };
    $("#m-lock").onclick = () => {
      closeMenu();
      lockDevice(false);
    };
    $$("[data-layout]", sh).forEach((b) => {
      b.onclick = () => {
        if (b.dataset.layout === "auto") store.del("alveon_device");
        else store.set("alveon_device", b.dataset.layout);
        applyDevice();
        closeMenu();
        render();
      };
    });
    if (S.device === "tv") {
      const f = $("#m-switch") || $("#m-close");
      if (f) f.focus();
    }
  }
  function closeMenu() {
    const sh = $("#sheet");
    if (sh.classList.contains("hidden")) return;
    sh.classList.add("closing");
    setTimeout(() => {
      if (!sh.classList.contains("closing")) return;
      sh.classList.add("hidden");
      sh.classList.remove("closing");
      sh.innerHTML = "";
    }, 280);
  }
  const QUAL = { auto: { label: "Auto", br: 0 }, 1080: { label: "1080p", br: 8e6 }, 720: { label: "720p", br: 4e6 }, 480: { label: "480p", br: 15e5 } };
  const P = {
    el: $("#player"),
    v: $("#video"),
    hls: null,
    open: false,
    id: "",
    seriesId: "",
    title: "",
    sub: "",
    flat: [],
    idx: -1,
    info: null,
    quality: store.get("alveon_quality") || "auto",
    forceHls: false,
    audio: null,
    hideT: null,
    lastSave: 0,
    startAt: 0,
    stalls: [],
    playedOnce: false,
    loadSeq: 0,
    menu: "",
    sub_i: -1,
    introGone: false
  };
  if (!QUAL[P.quality]) P.quality = "auto";
  const pv = P.v;
  const fmtT = (s) => {
    s = Math.max(0, Math.floor(s || 0));
    const h = Math.floor(s / 3600), m = Math.floor(s % 3600 / 60), x = s % 60;
    return (h ? h + ":" + String(m).padStart(2, "0") : m) + ":" + String(x).padStart(2, "0");
  };
  function playerCaps() {
    const ua = navigator.userAgent;
    const t = (type) => {
      try {
        const r = pv.canPlayType(type);
        return r === "probably" || r === "maybe";
      } catch (e) {
        return false;
      }
    };
    const apple = /iPhone|iPad|iPod|Macintosh/.test(ua) && !/Chrome|CriOS|Edg|Firefox/.test(ua);
    return {
      mkv: /Chrome|Edg|Android/.test(ua) && !/Firefox|CriOS|iPhone|iPad/.test(ua),
      hevc: t('video/mp4; codecs="hvc1.1.6.L93.B0"') || apple,
      ac3: t('audio/mp4; codecs="ac-3"') || apple,
      eac3: t('audio/mp4; codecs="ec-3"') || apple
    };
  }
  function showUi() {
    P.el.classList.add("ui");
    clearTimeout(P.hideT);
    P.hideT = setTimeout(() => {
      if (!pv.paused && P.menu === "" && !P.el.contains(document.activeElement && document.activeElement.closest(".p-bottom") ? document.activeElement : null)) hideUi();
      else if (!pv.paused && P.menu === "") hideUi();
    }, 3500);
  }
  function hideUi() {
    if (P.menu) return;
    P.el.classList.remove("ui");
    const a = document.activeElement;
    if (a && P.el.contains(a)) a.blur();
  }
  async function openPlayer(id, seriesId) {
    if (ST) return ST.open(id, seriesId);
    if (P.open && P.id === id) return;
    const seq = ++P.loadSeq;
    P.open = true;
    P.id = id;
    P.seriesId = seriesId || "";
    P.menu = "";
    P.audio = null;
    P.forceHls = false;
    P.stalls = [];
    P.introGone = false;
    P.flat = [];
    P.idx = -1;
    const item = S.byId.get(seriesId || id);
    P.title = item ? item.title : "";
    P.sub = "";
    P.el.classList.remove("hidden");
    document.body.style.overflow = "hidden";
    $("#p-title").textContent = P.title;
    $("#p-sub").textContent = "";
    $("#p-error").classList.add("hidden");
    $("#p-skip").classList.add("hidden");
    $("#p-next").classList.add("hidden");
    closeMenuP();
    if (seriesId) {
      try {
        const seasons = await getSeasons(seriesId);
        if (seq !== P.loadSeq) return;
        P.flat = seasons.flatMap((s) => s.episodes.map((e) => Object.assign({ season: s.num }, e)));
        P.idx = P.flat.findIndex((e) => e.id === id);
        if (P.idx >= 0) {
          P.sub = epLabel(P.flat[P.idx], P.flat[P.idx].season);
          $("#p-sub").textContent = P.sub;
        }
      } catch (e) {
      }
    }
    const prog = S.state.progress[id];
    P.startAt = prog ? Math.max(0, prog.pos - 3) : 0;
    await loadStream();
    showUi();
  }
  function closePlayer(silent) {
    if (ST) {
      if (!ST.isOpen()) return;
      ST.close();
      if (!silent) history.back();
      return;
    }
    if (!P.open) return;
    saveProgress(true);
    P.open = false;
    P.loadSeq++;
    destroyStream();
    pv.removeAttribute("src");
    try {
      pv.load();
    } catch (e) {
    }
    $$("track", pv).forEach((t) => t.remove());
    P.el.classList.add("hidden");
    P.el.classList.remove("ui");
    document.body.style.overflow = "";
    closeMenuP();
    if (document.fullscreenElement) {
      try {
        document.exitFullscreen();
      } catch (e) {
      }
    }
    if (!silent) history.back();
  }
  function destroyStream() {
    if (P.hls) {
      try {
        P.hls.destroy();
      } catch (e) {
      }
      P.hls = null;
    }
  }
  async function loadStream({ keepTime = false } = {}) {
    const seq = ++P.loadSeq;
    const resumeAt = keepTime ? pv.currentTime : P.startAt;
    $("#p-spinner").classList.remove("hidden");
    $("#p-error").classList.add("hidden");
    destroyStream();
    let r;
    try {
      r = await api("/api/play", { method: "POST", body: { id: P.id, audio: P.audio, maxBitrate: QUAL[P.quality].br, forceTranscode: P.forceHls, caps: playerCaps() } });
    } catch (e) {
      if (seq !== P.loadSeq) return;
      return playerError(e.message || "Cannot start this video");
    }
    if (seq !== P.loadSeq) return;
    P.info = r;
    $$("track", pv).forEach((t) => t.remove());
    r.subtitles.forEach((s, i) => {
      const t = document.createElement("track");
      t.kind = "subtitles";
      t.label = s.label;
      if (s.lang) t.srclang = s.lang.slice(0, 2);
      t.src = BASE + s.url;
      pv.appendChild(t);
      if (t.track) t.track.mode = "disabled";
    });
    P.sub_i = -1;
    const url = BASE + r.url;
    const onMeta = () => {
      pv.removeEventListener("loadedmetadata", onMeta);
      if (resumeAt > 1) {
        try {
          pv.currentTime = resumeAt;
        } catch (e) {
        }
      }
    };
    pv.addEventListener("loadedmetadata", onMeta);
    if (r.kind === "hls") {
      if (window.Hls && Hls.isSupported()) {
        const h = new Hls({ maxBufferLength: 40, maxMaxBufferLength: 90, backBufferLength: 30, enableWorker: true, startPosition: resumeAt > 1 ? resumeAt : -1 });
        h.on(Hls.Events.ERROR, (ev, d) => {
          if (!d.fatal) return;
          if (d.type === Hls.ErrorTypes.NETWORK_ERROR) {
            setTimeout(() => {
              try {
                h.startLoad();
              } catch (e) {
              }
            }, 1500);
          } else if (d.type === Hls.ErrorTypes.MEDIA_ERROR) {
            try {
              h.recoverMediaError();
            } catch (e) {
              playerError("Playback error");
            }
          } else playerError("Playback error");
        });
        h.loadSource(url);
        h.attachMedia(pv);
        P.hls = h;
      } else {
        pv.src = url;
      }
    } else {
      pv.src = url;
    }
    try {
      await pv.play();
    } catch (e) {
    }
    updateQualLabel();
  }
  function playerError(msg) {
    $("#p-spinner").classList.add("hidden");
    $("#p-error-text").textContent = msg;
    $("#p-error").classList.remove("hidden");
    P.el.classList.add("ui");
    if (S.device === "tv") $("#p-retry").focus();
  }
  $("#p-retry").addEventListener("click", () => {
    P.startAt = pv.currentTime || P.startAt;
    loadStream({ keepTime: false });
  });
  function curSeries() {
    return P.seriesId || void 0;
  }
  function saveProgress(force) {
    if (!P.open || !P.id) return;
    const now = Date.now();
    if (!force && now - P.lastSave < 1e4) return;
    const dur = pv.duration;
    if (!isFinite(dur) || dur <= 0) return;
    P.lastSave = now;
    const pos = pv.currentTime;
    const label = P.sub || "";
    const body = { profile: S.profile, id: P.id, pos, dur, series: curSeries(), label };
    if (pos / dur > 0.93) {
      delete S.state.progress[P.id];
      S.state.watched[P.id] = now;
    } else if (pos > 20) {
      S.state.progress[P.id] = { pos: Math.round(pos), dur: Math.round(dur), t: now, series: curSeries(), label };
      delete S.state.watched[P.id];
    }
    if (force && navigator.sendBeacon) {
      try {
        navigator.sendBeacon(BASE + "/api/progress?t=" + S.token, new Blob([JSON.stringify(body)], { type: "text/plain" }));
        return;
      } catch (e) {
      }
    }
    api("/api/progress", { method: "POST", body, keepalive: true }).catch(() => {
    });
  }
  addEventListener("pagehide", () => saveProgress(true));
  document.addEventListener("visibilitychange", () => {
    if (document.hidden) saveProgress(true);
  });
  const seekEl = $("#p-seek");
  let seeking = false;
  function updateTime() {
    const d = pv.duration, c = pv.currentTime;
    if (isFinite(d) && d > 0) {
      if (!seeking) seekEl.value = Math.round(c / d * 1e3);
      $("#p-fill").style.width = c / d * 100 + "%";
      $("#p-dur").textContent = fmtT(d);
      try {
        if (pv.buffered.length) {
          let end = 0;
          for (let i = 0; i < pv.buffered.length; i++) if (pv.buffered.start(i) <= c + 1) end = Math.max(end, pv.buffered.end(i));
          $("#p-buf").style.width = end / d * 100 + "%";
        }
      } catch (e) {
      }
    }
    $("#p-cur").textContent = fmtT(c);
    const info = P.info || {};
    const intro = info.intro;
    const showSkip = !!(intro && c >= intro.start - 1 && c < intro.end - 1.5 && !P.introGone);
    $("#p-skip").classList.toggle("hidden", !showSkip);
    const credits = info.credits;
    const nextEp = P.idx >= 0 ? P.flat[P.idx + 1] : null;
    const nearEnd = isFinite(d) && d > 600 && (credits && c >= credits.start && c > d * 0.6 || d - c < 75);
    $("#p-next").classList.toggle("hidden", !(nextEp && nearEnd));
    saveProgress(false);
  }
  pv.addEventListener("timeupdate", updateTime);
  pv.addEventListener("durationchange", updateTime);
  pv.addEventListener("progress", updateTime);
  pv.addEventListener("play", () => {
    $("#p-play").classList.add("on");
    showUi();
  });
  pv.addEventListener("pause", () => {
    $("#p-play").classList.remove("on");
    showUi();
    saveProgress(true);
  });
  pv.addEventListener("playing", () => {
    $("#p-spinner").classList.add("hidden");
    P.playedOnce = true;
  });
  pv.addEventListener("waiting", () => {
    $("#p-spinner").classList.remove("hidden");
    if (!P.playedOnce) return;
    const now = Date.now();
    P.stalls.push(now);
    P.stalls = P.stalls.filter((t) => now - t < 6e4);
    if (P.stalls.length >= 3 && (P.quality === "auto" || P.quality === "1080") && P.info) {
      P.stalls = [];
      P.quality = "720";
      P.startAt = pv.currentTime;
      toast("Connection is slow: switched to a lighter picture (720p)");
      loadStream({ keepTime: true });
    }
  });
  pv.addEventListener("canplay", () => $("#p-spinner").classList.add("hidden"));
  pv.addEventListener("error", () => {
    if (P.open && pv.getAttribute("src")) playerError("This video could not be played in this browser.");
  });
  pv.addEventListener("ended", () => {
    saveProgress(true);
    const n = P.idx >= 0 ? P.flat[P.idx + 1] : null;
    if (n) playEpisode(n);
    else history.back();
  });
  pv.addEventListener("click", () => {
    if (S.device === "phone") {
      P.el.classList.contains("ui") ? hideUi() : showUi();
    } else {
      togglePlay();
    }
  });
  pv.addEventListener("dblclick", toggleFull);
  P.el.addEventListener("mousemove", debounce(showUi, 30));
  P.el.addEventListener("touchstart", () => {
    if (!P.el.classList.contains("ui")) showUi();
  }, { passive: true });
  seekEl.addEventListener("input", () => {
    seeking = true;
    const d = pv.duration;
    if (isFinite(d)) $("#p-cur").textContent = fmtT(seekEl.value / 1e3 * d);
  });
  seekEl.addEventListener("change", () => {
    const d = pv.duration;
    if (isFinite(d)) pv.currentTime = seekEl.value / 1e3 * d;
    seeking = false;
  });
  function togglePlay() {
    if (pv.paused) pv.play().catch(() => {
    });
    else pv.pause();
  }
  function seekBy(s) {
    const d = pv.duration;
    pv.currentTime = Math.max(0, Math.min(isFinite(d) ? d - 1 : 1e9, pv.currentTime + s));
    showUi();
  }
  function toggleFull() {
    if (document.fullscreenElement) {
      document.exitFullscreen();
      return;
    }
    if (P.el.requestFullscreen) P.el.requestFullscreen().catch(() => {
    });
    else if (pv.webkitEnterFullscreen) pv.webkitEnterFullscreen();
  }
  $("#p-play").addEventListener("click", togglePlay);
  $("#p-b10").addEventListener("click", () => seekBy(-10));
  $("#p-f10").addEventListener("click", () => seekBy(10));
  $("#p-full").addEventListener("click", toggleFull);
  $("#p-mute").addEventListener("click", () => {
    pv.muted = !pv.muted;
    $("#p-mute").classList.toggle("on", pv.muted);
  });
  $("#p-back").addEventListener("click", () => history.back());
  $("#p-skip-btn").addEventListener("click", () => {
    const i = P.info && P.info.intro;
    if (i) {
      pv.currentTime = i.end;
      P.introGone = true;
      $("#p-skip").classList.add("hidden");
    }
  });
  $("#p-next-btn").addEventListener("click", () => {
    const n = P.flat[P.idx + 1];
    if (n) playEpisode(n);
  });
  function playEpisode(ep) {
    saveProgress(true);
    P.id = ep.id;
    P.idx = P.flat.findIndex((e) => e.id === ep.id);
    P.sub = epLabel(ep, ep.season);
    $("#p-sub").textContent = P.sub;
    P.audio = null;
    P.forceHls = false;
    P.introGone = false;
    P.startAt = 0;
    P.info = null;
    P.playedOnce = false;
    $("#p-next").classList.add("hidden");
    $("#p-skip").classList.add("hidden");
    history.replaceState(null, "", "#/watch/" + ep.id + "?s=" + P.seriesId);
    loadStream();
  }
  function closeMenuP() {
    P.menu = "";
    const m = $("#p-menu");
    m.classList.add("hidden");
    m.innerHTML = "";
  }
  function openMenuP(kind2) {
    if (P.menu === kind2) {
      closeMenuP();
      return;
    }
    const m = $("#p-menu");
    const info = P.info || { audioTracks: [], subtitles: [] };
    let html = "";
    if (kind2 === "audio") {
      html = "<h5>Audio</h5>" + (info.audioTracks.length ? info.audioTracks.map((a) => `<button data-nav data-a="${a.index}" class="${(P.audio == null ? a.def : P.audio === a.index) ? "on" : ""}">${esc(a.label)}</button>`).join("") : "<button data-nav>Only one audio track</button>");
    } else if (kind2 === "subs") {
      html = '<h5>Subtitles</h5><button data-nav data-s="-1" class="' + (P.sub_i < 0 ? "on" : "") + '">Off</button>' + info.subtitles.map((s, i) => `<button data-nav data-s="${i}" class="${P.sub_i === i ? "on" : ""}">${esc(s.label)}</button>`).join("");
      if (!info.subtitles.length) html += "<button data-nav disabled>No text subtitles</button>";
    } else {
      html = "<h5>Quality</h5>" + Object.entries(QUAL).map(([k, q]) => `<button data-nav data-q="${k}" class="${P.quality === k ? "on" : ""}">${q.label}${k === "auto" ? " (best for your connection)" : ""}</button>`).join("");
    }
    m.innerHTML = html;
    m.classList.remove("hidden");
    P.menu = kind2;
    P.el.classList.add("ui");
    clearTimeout(P.hideT);
    $$("[data-a]", m).forEach((b) => b.addEventListener("click", () => {
      const idx = Number(b.dataset.a);
      const def = (info.audioTracks.find((a) => a.def) || {}).index;
      P.audio = idx;
      P.forceHls = idx !== def;
      P.startAt = pv.currentTime;
      closeMenuP();
      toast("Switching audio...");
      loadStream({ keepTime: true });
    }));
    $$("[data-s]", m).forEach((b) => b.addEventListener("click", () => {
      const i = Number(b.dataset.s);
      P.sub_i = i;
      const tracks = Array.from(pv.textTracks);
      tracks.forEach((t, k) => {
        t.mode = k === i ? "showing" : "disabled";
      });
      closeMenuP();
      showUi();
    }));
    $$("[data-q]", m).forEach((b) => b.addEventListener("click", () => {
      P.quality = b.dataset.q;
      store.set("alveon_quality", P.quality);
      P.startAt = pv.currentTime;
      closeMenuP();
      updateQualLabel();
      toast("Quality: " + QUAL[P.quality].label);
      loadStream({ keepTime: true });
    }));
    if (S.device === "tv") {
      const f = $("button:not([disabled])", m);
      if (f) f.focus();
    }
  }
  function updateQualLabel() {
    $("#p-qual").textContent = QUAL[P.quality].label;
  }
  $("#p-audio").addEventListener("click", () => openMenuP("audio"));
  $("#p-subs").addEventListener("click", () => openMenuP("subs"));
  $("#p-qual").addEventListener("click", () => openMenuP("quality"));
  updateQualLabel();
  const BACK_KEYS = /* @__PURE__ */ new Set(["Escape", "BrowserBack", "GoBack", "XF86Back"]);
  const isBackCode = (e) => e.keyCode === 461 || e.keyCode === 10009 || e.keyCode === 4 || BACK_KEYS.has(e.key);
  function visible(el) {
    const r = el.getBoundingClientRect();
    return r.width > 0 && r.height > 0 && !el.disabled;
  }
  function spatial(dir, scope) {
    const list = $$("[data-nav]", scope).filter(visible);
    if (!list.length) return;
    const cur = document.activeElement && scope.contains(document.activeElement) && document.activeElement.matches("[data-nav]") ? document.activeElement : null;
    if (!cur) {
      list[0].focus({ preventScroll: true });
      list[0].scrollIntoView({ block: "center", inline: "center" });
      return;
    }
    const cr = cur.getBoundingClientRect();
    const cx = cr.left + cr.width / 2, cy = cr.top + cr.height / 2;
    let best = null, bs = Infinity;
    for (const el of list) {
      if (el === cur) continue;
      const r = el.getBoundingClientRect();
      const x = r.left + r.width / 2, y = r.top + r.height / 2;
      const dx = x - cx, dy = y - cy;
      let ok, prim, sec;
      if (dir === "left") {
        ok = dx < -4;
        prim = -dx;
        sec = Math.abs(dy);
      } else if (dir === "right") {
        ok = dx > 4;
        prim = dx;
        sec = Math.abs(dy);
      } else if (dir === "up") {
        ok = dy < -4;
        prim = -dy;
        sec = Math.abs(dx);
      } else {
        ok = dy > 4;
        prim = dy;
        sec = Math.abs(dx);
      }
      if (!ok) continue;
      const score = prim + sec * 2.6;
      if (score < bs) {
        bs = score;
        best = el;
      }
    }
    if (best) {
      best.focus({ preventScroll: true });
      best.scrollIntoView({ block: "center", inline: "center", behavior: "smooth" });
    }
  }
  document.addEventListener("keydown", (e) => {
    const typing = e.target && /^(INPUT|TEXTAREA)$/.test(e.target.tagName) && e.target.type !== "range";
    if ($("#gate") && !typing) {
      if (/^\d$/.test(e.key)) {
        gateKey(e.key);
        e.preventDefault();
        return;
      }
      if (e.key === "Backspace") {
        gateKey("del");
        e.preventDefault();
        return;
      }
    }
    const sheetOpen = !$("#sheet").classList.contains("hidden");
    if (sheetOpen) {
      if (isBackCode(e)) {
        closeMenu();
        e.preventDefault();
        return;
      }
      if (S.device === "tv" && e.key.startsWith("Arrow")) {
        spatial(e.key.slice(5).toLowerCase(), $("#sheet"));
        e.preventDefault();
      }
      return;
    }
    if (P.open) {
      playerKey(e);
      return;
    }
    if (isBackCode(e) || e.key === "Backspace" && !typing) {
      const r = parseRoute();
      if (r.name !== "home" || $("#who") || $("#gate")) {
        if (!$("#gate") && !$("#who")) {
          history.back();
          e.preventDefault();
        }
      }
      return;
    }
    if (S.device === "tv" && !typing && e.key.startsWith("Arrow")) {
      spatial(e.key.slice(5).toLowerCase(), document.body);
      e.preventDefault();
    } else if (S.device === "tv" && typing && e.key === "ArrowDown") {
      spatial("down", document.body);
      e.preventDefault();
    }
  });
  function playerKey(e) {
    const uiOn = P.el.classList.contains("ui");
    const onControl = document.activeElement && P.el.contains(document.activeElement) && document.activeElement.matches("[data-nav]");
    if (isBackCode(e) || e.key === "Backspace") {
      e.preventDefault();
      if (P.menu) {
        closeMenuP();
        showUi();
        return;
      }
      if (S.device === "tv" && uiOn && !pv.paused) {
        hideUi();
        return;
      }
      history.back();
      return;
    }
    if (P.menu) {
      if (e.key.startsWith("Arrow")) {
        spatial(e.key.slice(5).toLowerCase(), $("#p-menu"));
        e.preventDefault();
      }
      return;
    }
    const k = e.key;
    if (k === " " || k === "k" || k === "MediaPlayPause") {
      if (!onControl || k !== " ") {
        togglePlay();
        e.preventDefault();
        showUi();
      }
      return;
    }
    if (k === "MediaPlay") {
      pv.play();
      return;
    }
    if (k === "MediaPause") {
      pv.pause();
      return;
    }
    if (k === "f") {
      toggleFull();
      return;
    }
    if (k === "m") {
      $("#p-mute").click();
      return;
    }
    if (k === "ArrowLeft" || k === "ArrowRight") {
      if (onControl && document.activeElement !== seekEl && (S.device === "tv" || onControl)) {
        spatial(k === "ArrowLeft" ? "left" : "right", P.el);
        e.preventDefault();
        showUi();
        return;
      }
      seekBy(k === "ArrowLeft" ? -10 : 10);
      e.preventDefault();
      return;
    }
    if (k === "MediaRewind") {
      seekBy(-10);
      return;
    }
    if (k === "MediaFastForward") {
      seekBy(10);
      return;
    }
    if (k === "ArrowUp" || k === "ArrowDown") {
      e.preventDefault();
      if (!uiOn) {
        showUi();
        if (S.device === "tv") $("#p-play").focus();
        return;
      }
      if (S.device === "tv" || onControl) {
        spatial(k === "ArrowUp" ? "up" : "down", P.el);
        showUi();
        return;
      }
      pv.volume = Math.max(0, Math.min(1, pv.volume + (k === "ArrowUp" ? 0.1 : -0.1)));
      showUi();
      return;
    }
    if (k === "Enter" && !onControl) {
      togglePlay();
      showUi();
      e.preventDefault();
      return;
    }
    showUi();
  }
  async function boot() {
    applyDevice();
    if (!S.token) return showGate();
    try {
      const p = await api("/api/profiles");
      S.profiles = p.profiles || [];
    } catch (e) {
      if (e.status === 401) return;
      app.innerHTML = `<div class="center-screen"><div class="brand"><img src="img/logo.png" alt=""></div><p class="sub">${esc(e.message)}</p>
      <p class="sub">Make sure the laptop is on.</p><button class="btn" id="retry" data-nav data-autofocus>Try again</button></div>`;
      $("#retry").addEventListener("click", boot);
      focusFirst(app);
      return;
    }
    if (S.profile && S.profiles.some((p) => p.id === S.profile)) return enterProfile();
    S.profile = "";
    store.del("alveon_profile");
    showProfiles();
  }
  document.addEventListener("click", (e) => {
    const fab = $("#fab");
    if (!fab) return;
    const btn = $("#fabBtn");
    if (e.target.closest("#fabBtn")) {
      const o = fab.classList.toggle("open");
      btn.setAttribute("aria-expanded", o);
      return;
    }
    if (fab.classList.contains("open")) {
      fab.classList.remove("open");
      btn.setAttribute("aria-expanded", "false");
    }
  });
  document.addEventListener("pointerdown", (e) => {
    const b = e.target.closest(".btn, .key, .chip, .pbtn, .round");
    if (!b) return;
    const r = b.getBoundingClientRect(), d = Math.max(r.width, r.height) * 2;
    const s = document.createElement("span");
    s.className = "rip";
    s.style.cssText = "width:" + d + "px;height:" + d + "px;left:" + (e.clientX - r.left - d / 2) + "px;top:" + (e.clientY - r.top - d / 2) + "px";
    if (getComputedStyle(b).position === "static") b.style.position = "relative";
    b.style.overflow = "hidden";
    b.appendChild(s);
    setTimeout(() => s.remove(), 650);
  });
  if ("IntersectionObserver" in window) {
    const io = new IntersectionObserver((es) => es.forEach((en) => {
      if (en.isIntersecting) {
        en.target.classList.add("in");
        io.unobserve(en.target);
      }
    }), { rootMargin: "60px" });
    new MutationObserver((ms) => ms.forEach((m) => m.addedNodes.forEach((n) => {
      if (n.nodeType === 1) {
        (n.matches && n.matches(".grid .card, .eps .ep") ? [n] : $$(".grid .card, .eps .ep", n)).forEach((c, i) => {
          c.style.setProperty("--i", i % 8);
          io.observe(c);
        });
      }
    }))).observe(document.body, { childList: true, subtree: true });
  }
  if (ST) ST.init({ S, go, toast, getSeasons, refresh: () => S.profile && S.token ? render() : showProfiles() });
  boot();
})();

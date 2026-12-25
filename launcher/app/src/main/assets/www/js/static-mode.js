(() => {
  const cfg = window.ALVEON || {};
  if (!cfg.STATIC) return;
  const HASH = "6bdc36b522b8eb496926033d59438b0e27224c08bb1992887d79fb384e52879a";
  const PROFILES = [
    { id: "alphie", name: "Alphie", character: "" },
    { id: "kishh", name: "Kishh", character: "" }
  ];
  const LS = {
    get(k, f) {
      try {
        const v = localStorage.getItem(k);
        return v == null ? f : JSON.parse(v);
      } catch (e) {
        return f;
      }
    },
    set(k, v) {
      try {
        localStorage.setItem(k, JSON.stringify(v));
      } catch (e) {
      }
    }
  };
  try {
    if (localStorage.getItem("alveon_token") !== HASH) localStorage.removeItem("alveon_token");
  } catch (e) {
  }
  const GENRES = { 28: "Action", 12: "Adventure", 16: "Animation", 35: "Comedy", 80: "Crime", 99: "Documentary", 18: "Drama", 10751: "Family", 14: "Fantasy", 36: "History", 27: "Horror", 10402: "Music", 9648: "Mystery", 10749: "Romance", 878: "Science Fiction", 53: "Thriller", 10752: "War", 37: "Western", 10759: "Action & Adventure", 10762: "Kids", 10765: "Sci-Fi & Fantasy", 10768: "War & Politics" };
  const IMG = "https://image.tmdb.org/t/p/";
  const key = () => LS.get("alveon.tmdb", "") || cfg.TMDB_KEY || "";
  let ctx = null;
  const metaCache = LS.get("alveon.meta", {});
  const saveMeta = () => LS.set("alveon.meta", metaCache);
  const epThumb = /* @__PURE__ */ new Map();
  const seasonCache = /* @__PURE__ */ new Map();
  async function tm(path, params = {}) {
    const u = new URL("https://api.themoviedb.org/3" + path);
    u.searchParams.set("api_key", key());
    for (const [k, v] of Object.entries(params)) if (v) u.searchParams.set(k, v);
    let r;
    try {
      r = await fetch(u);
    } catch (e) {
      throw new Error("Cannot reach TMDb. Check your internet connection.");
    }
    if (!r.ok) throw Object.assign(new Error(r.status === 401 ? "TMDb rejected the API key." : "TMDb lookup failed (" + r.status + ")."), { status: r.status === 401 ? 500 : r.status });
    return r.json();
  }
  const ITEMS = [];
  CATALOG.forEach((s, si) => s.i.forEach((raw) => {
    let t = raw, mark = "";
    while ("+-~".includes(t[0])) {
      mark += t[0];
      t = t.slice(1);
    }
    const y = (t.match(/\((\d{4})\)$/) || [])[1] || "";
    const title = t.replace(/\s*\(\d{4}\)$/, "");
    const type = s.d === "t" !== mark.includes("~") ? "series" : "movie";
    const n = ITEMS.length;
    ITEMS.push({
      id: (type === "movie" ? "m" : "s") + n,
      title,
      year: y,
      type,
      sec: s.n,
      anime: !!s.a,
      poster: "",
      backdrop: "",
      overview: "",
      rating: 0,
      genres: [],
      added: String(n).padStart(4, "0"),
      pre: mark.includes("+") ? "done" : mark.includes("-") ? "started" : ""
    });
  }));
  const CUSTOM = LS.get("alveon.custom", []);
  const mkCustom = (r) => ({
    id: r.id,
    title: r.title,
    year: r.year || "",
    type: r.kind === "movie" ? "movie" : "series",
    sec: "Added by you",
    anime: !!r.anime,
    custom: true,
    poster: "",
    backdrop: "",
    overview: "",
    rating: 0,
    genres: [],
    added: "9" + r.t,
    pre: ""
  });
  CUSTOM.forEach((r) => ITEMS.push(mkCustom(r)));
  const ck = (it) => it.type + "|" + it.title + "|" + it.year;
  function applyMeta(it, m) {
    if (!m || m.none) return;
    it.tmdbId = m.tmdbId;
    it.poster = m.poster;
    it.backdrop = m.backdrop;
    it.overview = m.overview;
    it.rating = m.rating;
    it.genres = m.genres;
    if (!it.year && m.year) it.year = m.year;
  }
  async function hydrate(it) {
    let m = metaCache[ck(it)];
    if (!m) {
      const kind = it.type === "movie" ? "movie" : "tv";
      const yp = it.year ? { [kind === "movie" ? "year" : "first_air_date_year"]: it.year } : {};
      const r = (await tm("/search/" + kind, Object.assign({ query: it.title }, yp))).results[0];
      m = r ? {
        tmdbId: r.id,
        poster: r.poster_path || "",
        backdrop: r.backdrop_path || "",
        overview: r.overview || "",
        rating: r.vote_average ? Math.round(r.vote_average * 10) / 10 : 0,
        genres: (r.genre_ids || []).map((g) => GENRES[g]).filter(Boolean),
        year: (r.release_date || r.first_air_date || "").slice(0, 4)
      } : { none: true };
      metaCache[ck(it)] = m;
    }
    applyMeta(it, m);
    return m;
  }
  const order = (() => {
    const by = {};
    ITEMS.forEach((it) => (by[it.sec] = by[it.sec] || []).push(it));
    const lists = Object.values(by), out = [];
    for (let i = 0; lists.some((l) => i < l.length); i++) lists.forEach((l) => {
      if (l[i]) out.push(l[i]);
    });
    return out;
  })();
  async function pool(list, n, fn) {
    let i = 0;
    await Promise.all(Array.from({ length: n }, async () => {
      while (i < list.length) {
        const it = list[i++];
        try {
          await fn(it);
        } catch (e) {
        }
      }
    }));
  }
  function refreshCards() {
    document.querySelectorAll(".card[data-open]").forEach((c) => {
      const box = c.querySelector(".poster");
      if (!box || box.querySelector("img")) return;
      const it = ctx && ctx.S.byId.get(c.dataset.open);
      if (!it || !it.poster) return;
      const img = document.createElement("img");
      img.loading = "lazy";
      img.alt = "";
      img.src = media("/img/" + it.id + "?type=Primary&w=360");
      img.onload = () => img.classList.add("ok");
      img.onerror = () => img.remove();
      box.appendChild(img);
    });
  }
  let hydrating = null;
  function hydrateAll() {
    if (hydrating) return hydrating;
    const rest = order.slice(40);
    hydrating = (async () => {
      await pool(rest, window.AndroidTV ? 2 : 6, async (it) => {
        await hydrate(it);
      });
      saveMeta();
      refreshCards();
      const h = location.hash.replace(/^#\/?/, "");
      if (!h && window.scrollY < 40 && ctx && ctx.S.profile) {
        try {
          dispatchEvent(new HashChangeEvent("hashchange"));
        } catch (e) {
        }
      }
    })();
    const tick = setInterval(() => {
      refreshCards();
      saveMeta();
      if (!hydrating) clearInterval(tick);
    }, 2500);
    hydrating.then(() => clearInterval(tick));
    return hydrating;
  }
  function avatar(id) {
    const c = LS.get("alveon.avatar." + id, null);
    if (c && (c.k === "char" || c.k === "data") && c.url) return c.url;
    return "img/" + id + ".jpg";
  }
  function media(p) {
    let m = p.match(/^\/avatar\/(.+)$/);
    if (m) return avatar(m[1]);
    m = p.match(/^\/img\/([^?]+)\?(.*)$/);
    if (!m) return "";
    const q = new URLSearchParams(m[2]), w = Number(q.get("w")) || 360;
    if (epThumb.has(m[1])) return epThumb.get(m[1]);
    const it = ctx && ctx.S.byId.get(m[1]);
    if (!it) return "";
    if (q.get("type") === "Backdrop") return it.backdrop ? IMG + "w1280" + it.backdrop : "";
    return it.poster ? IMG + (w <= 200 ? "w185" : w <= 400 ? "w342" : w <= 600 ? "w500" : "w780") + it.poster : "";
  }
  async function tmdbSeasons(it) {
    const show = await tm("/tv/" + it.tmdbId);
    const meta = {};
    (show.seasons || []).forEach((x) => {
      meta[x.season_number] = x.name;
    });
    const nums = (show.seasons || []).map((x) => x.season_number).filter((n) => n > 0);
    const out = [];
    for (let i = 0; i < nums.length; i += 20) {
      const batch = nums.slice(i, i + 20);
      const d = await tm("/tv/" + it.tmdbId, { append_to_response: batch.map((n) => "season/" + n).join(",") });
      batch.forEach((n) => {
        const sn = d["season/" + n];
        const eps = sn && sn.episodes ? sn.episodes : [];
        if (!eps.length) return;
        out.push({ num: n, name: meta[n] || "Season " + n, episodes: eps.map((e) => {
          const eid = it.id + "_s" + n + "e" + e.episode_number;
          if (e.still_path) epThumb.set(eid, IMG + "w300" + e.still_path);
          return { id: eid, num: e.episode_number, title: e.name || "Episode " + e.episode_number, overview: e.overview || "", thumb: !!e.still_path, runtime: e.runtime || 0 };
        }) });
      });
    }
    return out;
  }
  async function seasonsFor(id) {
    if (seasonCache.has(id)) return seasonCache.get(id);
    const it = ITEMS.find((x) => x.id === id);
    if (!it) return [];
    let out;
    if (it.anime) out = await animeSeasons(it);
    else {
      if (!it.tmdbId) await hydrate(it);
      if (!it.tmdbId) throw new Error("No match on TMDb for " + it.title + ".");
      out = await tmdbSeasons(it);
    }
    seasonCache.set(id, out);
    return out;
  }
  const stKey = (p) => "alveon.state." + p;
  function clean(st, profile) {
    if (st.mig2) return st;
    ITEMS.forEach((it) => {
      if (it.pre) delete st.progress[it.id];
    });
    Object.keys(st.watched).forEach((id) => {
      if (st.watched[id] === 1) delete st.watched[id];
    });
    ITEMS.forEach((it) => {
      if (it.pre === "done") delete st.watched[it.id];
    });
    st.mig2 = 1;
    st.updated = Date.now();
    if (profile) LS.set(stKey(profile), st);
    return st;
  }
  function loadState(profile) {
    let st = LS.get(stKey(profile), null);
    if (!st) {
      st = { progress: {}, favorites: [], watched: {} };
      st.mig2 = 1;
      LS.set(stKey(profile), st);
    }
    return clean(st, profile);
  }
  const SYNC = (cfg.SYNC_URL || "").replace(/\/+$/, "");
  async function cloud(method, profile, body) {
    if (!SYNC) return null;
    const ctl = new AbortController(), to = setTimeout(() => ctl.abort(), 5e3);
    try {
      const r = await fetch(SYNC + "/alveon/state/" + profile + ".json", { method, body: body ? JSON.stringify(body) : void 0, headers: body ? { "Content-Type": "application/json" } : void 0, signal: ctl.signal });
      return r.ok ? await r.json() : null;
    } catch (e) {
      return null;
    } finally {
      clearTimeout(to);
    }
  }
  const norm = (st) => ({ progress: st && st.progress || {}, favorites: Array.isArray(st && st.favorites) ? st.favorites : Object.values(st && st.favorites || {}), watched: st && st.watched || {}, updated: st && st.updated || 0, mig2: st && st.mig2 });
  async function syncState(profile, local) {
    if (!SYNC) return local;
    const remote = await cloud("GET", profile);
    if (remote && (remote.updated || 0) > (local.updated || 0)) {
      const r = clean(norm(remote), profile);
      LS.set(stKey(profile), r);
      if (r.updated > remote.updated) cloud("PUT", profile, r);
      return r;
    }
    if (local.updated && local.updated > (remote && remote.updated || 0)) cloud("PUT", profile, local);
    return local;
  }
  let pushT;
  function saveState() {
    if (!ctx) return;
    const st = ctx.S.state, prof = ctx.S.profile;
    st.updated = Date.now();
    LS.set(stKey(prof), st);
    if (SYNC) {
      clearTimeout(pushT);
      pushT = setTimeout(() => cloud("PUT", prof, st), 800);
    }
  }
  const seriesOf = (id) => {
    const m = /^(.*)_s\d+e\d+$/.exec(id);
    return m ? m[1] : id;
  };
  const getState = (profile) => syncState(profile, loadState(profile));
  function histRows(st) {
    const lab = (id) => {
      const m = /_s(\d+)e(\d+)$/.exec(id);
      return m ? "S" + m[1] + " E" + m[2] : "";
    };
    const rows = Object.entries(st.progress || {}).map(([id, p]) => ({ id: p.series || seriesOf(id), t: p.t || 0, label: p.label || lab(id), done: false })).concat(Object.entries(st.watched || {}).map(([id, v]) => ({ id: seriesOf(id), t: typeof v === "number" ? v : 0, label: lab(id), done: true })));
    const seen = /* @__PURE__ */ new Set(), out = [];
    rows.sort((a, b) => b.t - a.t).forEach((r) => {
      if (!seen.has(r.id) && ITEMS.some((i) => i.id === r.id)) {
        seen.add(r.id);
        out.push(r);
      }
    });
    return out.slice(0, 80);
  }
  function peerIds(st) {
    const rows = Object.entries(st.progress || {}).map(([id, p]) => ({ id: p.series || seriesOf(id), t: p.t || 0 })).concat(Object.entries(st.watched || {}).map(([id, v]) => ({ id: seriesOf(id), t: typeof v === "number" ? v : 0 })));
    const seen = /* @__PURE__ */ new Set(), out = [];
    rows.sort((a, b) => b.t - a.t).forEach((r) => {
      if (!seen.has(r.id) && ITEMS.some((i) => i.id === r.id)) {
        seen.add(r.id);
        out.push(r.id);
      }
    });
    return out.slice(0, 24);
  }
  async function sha(code) {
    if (window.crypto && crypto.subtle) {
      const b = await crypto.subtle.digest("SHA-256", new TextEncoder().encode("alveon:" + code));
      return Array.from(new Uint8Array(b)).map((x) => x.toString(16).padStart(2, "0")).join("");
    }
    return code === "0510" ? HASH : "";
  }
  async function handle(path, opts = {}) {
    const [p, qs] = path.split("?");
    const q = new URLSearchParams(qs || "");
    if (p === "/api/unlock") {
      if (await sha(String((opts.body || {}).code || "")) === HASH) return { token: HASH };
      throw Object.assign(new Error("Wrong code"), { status: 401 });
    }
    if (p === "/api/profiles") return { profiles: PROFILES };
    if (p === "/api/library") {
      if (!key()) throw new Error("No TMDb key set.");
      await pool(order.slice(0, 40), 8, hydrate);
      saveMeta();
      hydrateAll();
      return { items: ITEMS };
    }
    if (p === "/api/state") return getState(q.get("profile"));
    if (p === "/api/peer") {
      const other = PROFILES.find((x) => x.id !== q.get("profile"));
      return { name: other.name, ids: peerIds(await getState(other.id)) };
    }
    if (p === "/api/history") {
      const me = PROFILES.find((x) => x.id === q.get("profile")), other = PROFILES.find((x) => x.id !== q.get("profile"));
      const [a, b] = await Promise.all([getState(me.id), getState(other.id)]);
      return { me: { name: me.name, rows: histRows(a) }, peer: { name: other.name, rows: histRows(b) } };
    }
    if (p === "/api/favorite") {
      const b = opts.body || {}, st = loadState(b.profile);
      st.favorites = b.on ? [b.id].concat(st.favorites.filter((x) => x !== b.id)) : st.favorites.filter((x) => x !== b.id);
      st.updated = Date.now();
      LS.set(stKey(b.profile), st);
      if (SYNC) cloud("PUT", b.profile, st);
      return { ok: true };
    }
    const m = p.match(/^\/api\/series\/(.+)$/);
    if (m) return { seasons: await seasonsFor(m[1]) };
    return { ok: true };
  }
  const AL_FIELDS = "id format title{romaji english} episodes nextAiringEpisode{episode} streamingEpisodes{title thumbnail} relations{edges{relationType node{id format}}}";
  const alCache = /* @__PURE__ */ new Map();
  async function alq(query, variables) {
    let r;
    try {
      r = await fetch("https://graphql.anilist.co", { method: "POST", headers: { "Content-Type": "application/json", Accept: "application/json" }, body: JSON.stringify({ query, variables }) });
    } catch (e) {
      throw new Error("Cannot reach AniList. Check your internet connection.");
    }
    const j = await r.json().catch(() => ({}));
    if (!r.ok || j.errors) throw new Error(r.status === 429 ? "AniList is busy, try again in a minute." : "No AniList match found.");
    return j.data;
  }
  async function findAnime(it) {
    const k = it.id;
    if (alCache.has(k)) return alCache.get(k);
    const fmt = it.type === "movie" ? ["MOVIE"] : ["TV", "TV_SHORT", "ONA"];
    const q = "query($s:String,$f:[MediaFormat],$y:Int){Media(search:$s,type:ANIME,format_in:$f,seasonYear:$y,sort:SEARCH_MATCH){" + AL_FIELDS + "}}";
    let m = null;
    if (it.year) {
      try {
        m = (await alq(q, { s: it.title, f: fmt, y: Number(it.year) })).Media;
      } catch (e) {
      }
    }
    if (!m) m = (await alq(q, { s: it.title, f: fmt, y: null })).Media;
    if (!m) throw new Error("No AniList match for " + it.title + ".");
    alCache.set(k, m);
    return m;
  }
  const epCount = (m) => m.episodes || (m.nextAiringEpisode ? m.nextAiringEpisode.episode - 1 : 0) || 12;
  function streamMap(m) {
    const out = {};
    (m.streamingEpisodes || []).forEach((e) => {
      const x = /(?:episode|ep\.?|e)\s*(\d+)\s*[-:.\u2013]?\s*(.*)$/i.exec(e.title || "");
      if (x && !out[Number(x[1])]) out[Number(x[1])] = { title: (x[2] || "").trim(), thumb: e.thumbnail || "" };
    });
    return out;
  }
  const SEASONY = /season|2nd|3rd|\dth|part \d|cour|final|\bii\b|\biii\b|\biv\b/i;
  async function animeSeasons(it) {
    let tms = null;
    try {
      if (!it.tmdbId) await hydrate(it);
      if (it.tmdbId) tms = await tmdbSeasons(it);
    } catch (e) {
      tms = null;
    }
    const T = tms ? tms.reduce((a, x) => a + x.episodes.length, 0) : 0, tol = T ? Math.max(2, Math.round(T * 0.03)) : 0;
    let m = await findAnime(it), A = 0;
    const chain = [], seen = /* @__PURE__ */ new Set();
    for (let n = 0; m && n < 14 && !seen.has(m.id); n++) {
      const cnt = epCount(m);
      if (chain.length) {
        if (T && A + cnt > T + tol) break;
        if (!T && !SEASONY.test((m.title && (m.title.english || "")) + " " + (m.title && m.title.romaji || ""))) break;
      }
      seen.add(m.id);
      chain.push({ id: m.id, cnt, st: streamMap(m) });
      A += cnt;
      if (T && A >= T - tol) break;
      const nx = m.relations.edges.find((e) => e.relationType === "SEQUEL" && (e.node.format === "TV" || e.node.format === "ONA"));
      if (!nx) break;
      m = (await alq("query($id:Int){Media(id:$id,type:ANIME){" + AL_FIELDS + "}}", { id: nx.node.id })).Media;
    }
    const flat = chain.flatMap((c) => Array.from({ length: c.cnt }, (_, k) => ({ al: c.id, n: k + 1, st: c.st[k + 1] })));
    if (tms && T && T === flat.length) {
      let pos = 0;
      return tms.map((sn) => ({ num: sn.num, name: sn.name, episodes: sn.episodes.map((e) => {
        const a = flat[pos++];
        if (!e.thumb && a.st && a.st.thumb) {
          epThumb.set(e.id, a.st.thumb);
          e.thumb = true;
        }
        return Object.assign({}, e, { al: a.al, alEp: a.n, tm: true });
      }) }));
    }
    return chain.map((c, i) => ({ num: i + 1, name: "Season " + (i + 1), episodes: Array.from({ length: c.cnt }, (_, k) => {
      const eid = it.id + "_s" + (i + 1) + "e" + (k + 1), st = c.st[k + 1];
      if (st && st.thumb) epThumb.set(eid, st.thumb);
      return { id: eid, num: k + 1, title: st && st.title || "Episode " + (k + 1), overview: "", thumb: !!(st && st.thumb), runtime: 0, al: c.id, alEp: k + 1 };
    }) }));
  }
  const sp = { open: false, id: "", seq: 0, media: null, pref: "" };
  const $ = (s) => document.querySelector(s);
  async function ensureIds(it) {
    const m = await hydrate(it);
    if (!m || m.none) throw new Error("No match on TMDb for " + it.title + ".");
    if (m.imdbId === void 0) {
      const ex = await tm("/" + (it.type === "movie" ? "movie" : "tv") + "/" + m.tmdbId + "/external_ids");
      m.imdbId = ex.imdb_id || "";
      saveMeta();
    }
    return { tmdbId: m.tmdbId, imdbId: m.imdbId };
  }
  const status = (t) => {
    const s = $("#smartsource-status");
    if (s) s.textContent = t;
  };
  const getLang = () => LS.get("alveon.lang", "sub");
  const getNx = () => ({ nxLang: LS.get("alveon.nxlang", "en"), nxSub: LS.get("alveon.nxsub", "off") });
  function playMedia(media2, pref) {
    Object.assign(media2, getNx(), media2.alt ? {} : {});
    sp.media = media2;
    sp.pref = pref;
    applySandbox();
    ALVEONSmartSource.play(media2, { preferredProvider: pref });
  }
  function playAnime(media2) {
    playMedia(media2, "aniembed");
  }
  async function openAnime(id, seriesId, it, seq) {
    const st = ctx.S.state;
    if (!seriesId) {
      const m = await findAnime(it);
      if (seq !== sp.seq) return;
      st.progress[id] = { t: Date.now(), pos: 0, dur: 0 };
      saveState();
      const media2 = { type: "anime", anilistId: m.id, episode: 1, lang: getLang(), autoplay: 1, hasPrev: 0, hasNext: 0 };
      try {
        const ids = await ensureIds(it);
        media2.alt = { type: "movie", imdbId: ids.imdbId, tmdbId: ids.tmdbId };
      } catch (e) {
      }
      if (seq !== sp.seq) return;
      playAnime(media2);
      return;
    }
    const seasons = await ctx.getSeasons(seriesId);
    if (seq !== sp.seq) return;
    const flat = seasons.flatMap((s) => s.episodes.map((e) => Object.assign({ season: s.num, al: s.al }, e)));
    const i = flat.findIndex((e) => e.id === id), ep = flat[i];
    if (!ep) throw new Error("Episode not found.");
    $("#sp-sub").textContent = "S" + ep.season + " E" + ep.num;
    st.progress[id] = { t: Date.now(), pos: 0, dur: 0, series: seriesId, label: "S" + ep.season + " E" + ep.num };
    saveState();
    const nxt = flat[i + 1], nb = $("#sp-next");
    const am = { type: "anime", anilistId: ep.al, episode: ep.alEp || ep.num, lang: getLang(), autoplay: 1, hasPrev: i > 0 ? 1 : 0, hasNext: nxt ? 1 : 0 };
    if (ep.tm && it.tmdbId) am.alt = { type: "tv", tmdbId: it.tmdbId, season: ep.season, episode: ep.num };
    playAnime(am);
    if (nxt) {
      nb.classList.remove("hidden");
      nb.onclick = () => {
        st.watched[id] = Date.now();
        delete st.progress[id];
        saveState();
        ctx.go("#/watch/" + nxt.id + "?s=" + seriesId);
      };
    }
  }
  async function open(id, seriesId) {
    if (sp.open && sp.id === id) return;
    const seq = ++sp.seq;
    sp.open = true;
    sp.id = id;
    $("#splayer").classList.remove("hidden");
    document.body.style.overflow = "hidden";
    if (window.JF) JF.cursor(true);
    const it = ctx.S.byId.get(seriesId || id);
    $("#sp-title").textContent = it ? it.title : "";
    $("#sp-sub").textContent = "";
    $("#sp-next").classList.add("hidden");
    $("#sp-lang").classList.toggle("hidden", !(it && it.anime));
    status("Looking up the title...");
    try {
      if (it.anime) {
        await openAnime(id, seriesId, it, seq);
        return;
      }
      const ids = await ensureIds(it);
      if (seq !== sp.seq) return;
      const st = ctx.S.state;
      if (!seriesId) {
        st.progress[id] = { t: Date.now(), pos: 0, dur: 0 };
        saveState();
        if (!ids.imdbId && !ids.tmdbId) throw new Error("No ID found for this title.");
        playMedia({ type: "movie", imdbId: ids.imdbId, tmdbId: ids.tmdbId }, "nxsha");
        return;
      }
      if (!ids.imdbId) throw new Error("No IMDb ID found for this series.");
      const seasons = await ctx.getSeasons(seriesId);
      if (seq !== sp.seq) return;
      const flat = seasons.flatMap((s) => s.episodes.map((e) => Object.assign({ season: s.num }, e)));
      const i = flat.findIndex((e) => e.id === id), ep = flat[i];
      if (!ep) throw new Error("Episode not found.");
      $("#sp-sub").textContent = "S" + ep.season + " E" + ep.num + (ep.title ? " - " + ep.title : "");
      st.progress[id] = { t: Date.now(), pos: 0, dur: 0, series: seriesId, label: "S" + ep.season + " E" + ep.num };
      saveState();
      playMedia({ type: "tv", imdbId: ids.imdbId, tmdbId: ids.tmdbId, season: ep.season, episode: ep.num }, "nxsha");
      const nxt = flat[i + 1], nb = $("#sp-next");
      if (nxt) {
        nb.classList.remove("hidden");
        nb.onclick = () => {
          st.watched[id] = Date.now();
          delete st.progress[id];
          saveState();
          ctx.go("#/watch/" + nxt.id + "?s=" + seriesId);
        };
      }
    } catch (e) {
      status(e.message);
    }
  }
  function close() {
    if (!sp.open) return;
    sp.open = false;
    sp.seq++;
    sp.media = null;
    const f = $("#smartsource-frame");
    if (f) f.removeAttribute("src");
    $("#splayer").classList.add("hidden");
    document.body.style.overflow = "";
    if (window.JF) JF.cursor(false);
  }
  const SANDBOX = "allow-scripts allow-same-origin allow-forms allow-presentation";
  function applySandbox() {
    const f = $("#smartsource-frame");
    if (!f) return;
    if (LS.get("alveon.strict", false)) f.setAttribute("sandbox", SANDBOX);
    else f.removeAttribute("sandbox");
  }
  async function openPicker(pid) {
    const sh = $("#sheet");
    if (!sh) return;
    const prof = PROFILES.find((x) => x.id === pid) || { name: "" };
    sh.innerHTML = '<div class="panel pick" role="dialog" aria-label="Change picture"><h4>Picture for ' + prof.name + '</h4><input id="pk-q" class="pk-q" type="search" placeholder="Search an anime character (Hori, Levi, Zero Two...)" autocomplete="off"><div class="pick-grid" id="pk-grid"></div><p class="msg" id="pk-msg"></p><label class="btn glass pick-up">Upload your own photo<input type="file" accept="image/*" id="pk-file" hidden></label><button class="btn ghost" id="pk-close" data-nav>Close</button></div>';
    sh.classList.remove("hidden", "closing");
    const close2 = () => {
      sh.classList.add("hidden");
      sh.innerHTML = "";
    };
    sh.onclick = (e) => {
      if (e.target === sh) close2();
    };
    $("#pk-close").onclick = close2;
    const grid = $("#pk-grid"), msg = $("#pk-msg");
    const choose = (v) => {
      LS.set("alveon.avatar." + pid, v);
      close2();
      if (ctx && ctx.refresh) ctx.refresh();
    };
    const add = (src, v, label) => {
      const b = document.createElement("button");
      b.className = "pick-opt";
      b.setAttribute("aria-label", label);
      b.title = label;
      b.dataset.nav = "";
      b.innerHTML = '<img alt="" loading="lazy" src="' + src + '">';
      b.onclick = () => choose(v);
      grid.appendChild(b);
    };
    const photo = () => add("img/" + pid + ".jpg", { k: "photo" }, "My photo");
    photo();
    $("#pk-file").onchange = (e) => {
      const f = e.target.files && e.target.files[0];
      if (!f) return;
      const img = new Image(), url = URL.createObjectURL(f);
      img.onload = () => {
        const c = document.createElement("canvas");
        c.width = c.height = 256;
        const m = Math.min(img.width, img.height);
        c.getContext("2d").drawImage(img, (img.width - m) / 2, (img.height - m) / 2, m, m, 0, 0, 256, 256);
        URL.revokeObjectURL(url);
        choose({ k: "data", url: c.toDataURL("image/jpeg", 0.85) });
      };
      img.src = url;
    };
    let token = 0;
    async function load(q) {
      const my = ++token;
      msg.textContent = "Loading characters...";
      try {
        const d = await alq("query($s:String){Page(page:1,perPage:40){characters(search:$s,sort:FAVOURITES_DESC){id name{full} image{large}}}}", { s: q || null });
        if (my !== token) return;
        grid.innerHTML = "";
        photo();
        const list = d.Page.characters.filter((c) => c.image && c.image.large && !/default/i.test(c.image.large));
        list.forEach((c) => add(c.image.large, { k: "char", url: c.image.large }, c.name.full));
        msg.textContent = list.length ? "" : "No characters found.";
      } catch (e) {
        if (my === token) msg.textContent = e.message;
      }
    }
    let t;
    $("#pk-q").oninput = (e) => {
      clearTimeout(t);
      const v = e.target.value.trim();
      t = setTimeout(() => load(v), 450);
    };
    load("");
  }
  async function addCustom(f) {
    const r = { id: "u" + Date.now().toString(36), title: f.title, year: f.year, kind: f.kind, anime: f.anime, t: Date.now() };
    const it = mkCustom(r);
    let m = null;
    try {
      m = await hydrate(it);
    } catch (e) {
      if (!f.anime) throw e;
    }
    if (f.anime) {
      await findAnime(it);
    } else if (!m || m.none) throw new Error(`Couldn't find "` + f.title + '" on TMDb. Check the spelling, or add the year.');
    saveMeta();
    CUSTOM.push(r);
    LS.set("alveon.custom", CUSTOM);
    ITEMS.push(it);
    if (ctx) ctx.S.byId.set(it.id, it);
    return it;
  }
  function removeCustom(id) {
    const i = CUSTOM.findIndex((r) => r.id === id);
    if (i >= 0) CUSTOM.splice(i, 1);
    LS.set("alveon.custom", CUSTOM);
    const j = ITEMS.findIndex((x) => x.id === id);
    if (j >= 0) ITEMS.splice(j, 1);
    if (ctx) ctx.S.byId.delete(id);
  }
  function openAdd(prefill) {
    const sh = $("#sheet");
    if (!sh) return;
    const kindLabel = (r) => (r.anime ? "Anime " : "") + (r.kind === "movie" ? "movie" : "series");
    sh.innerHTML = '<div class="panel add" role="dialog" aria-label="Add a title"><h4>Add a title</h4><form id="ad-form" autocomplete="off"><label>Name<input id="ad-name" required></label><label>Year (optional)<input id="ad-year" inputmode="numeric" maxlength="4" placeholder="e.g. 2016"></label><div><span class="ad-q">What is it?</span><div class="seg" id="ad-kind"><button type="button" class="opt" data-nav data-kind="movie">Movie</button><button type="button" class="opt" data-nav data-kind="series">Series</button><button type="button" class="opt" data-nav data-kind="anime-series">Anime series</button><button type="button" class="opt" data-nav data-kind="anime-movie">Anime movie</button></div></div><p class="msg" id="ad-msg" role="alert"></p><button class="btn" type="submit" data-nav id="ad-go">Add to my library</button><button class="btn ghost" type="button" data-nav id="ad-close">Close</button></form>' + (CUSTOM.length ? '<h4>Added by you</h4><div id="ad-list">' + CUSTOM.map((r) => '<div class="add-row"><span></span><button class="chip" data-nav data-rm="' + r.id + '">Remove</button></div>').join("") + "</div>" : "") + "</div>";
    sh.classList.remove("hidden", "closing");
    const close2 = () => {
      sh.classList.add("hidden");
      sh.innerHTML = "";
    };
    sh.onclick = (e) => {
      if (e.target === sh) close2();
    };
    $("#ad-close").onclick = close2;
    if (prefill) $("#ad-name").value = prefill;
    document.querySelectorAll("#ad-list .add-row").forEach((row, i) => {
      row.firstChild.textContent = CUSTOM[i].title + (CUSTOM[i].year ? " (" + CUSTOM[i].year + ")" : "") + " - " + kindLabel(CUSTOM[i]);
    });
    document.querySelectorAll("[data-rm]").forEach((b) => {
      b.onclick = () => {
        removeCustom(b.dataset.rm);
        close2();
        if (ctx) {
          ctx.toast("Removed");
          ctx.refresh();
        }
      };
    });
    let kind = "";
    const msg = $("#ad-msg");
    document.querySelectorAll("#ad-kind .opt").forEach((b) => {
      b.onclick = () => {
        kind = b.dataset.kind;
        msg.textContent = "";
        document.querySelectorAll("#ad-kind .opt").forEach((x) => x.classList.toggle("on", x === b));
      };
    });
    $("#ad-form").onsubmit = async (e) => {
      e.preventDefault();
      const title = $("#ad-name").value.trim(), year = $("#ad-year").value.trim();
      if (!title) {
        msg.textContent = "Type a name.";
        return;
      }
      if (year && !/^(19|20)\d{2}$/.test(year)) {
        msg.textContent = "Year should be 4 digits, like 2016.";
        return;
      }
      if (!kind) {
        msg.textContent = "Choose Movie, Series, Anime series or Anime movie.";
        return;
      }
      if (!key()) {
        msg.textContent = "No TMDb key set.";
        return;
      }
      const go = $("#ad-go");
      go.disabled = true;
      msg.textContent = "Looking it up...";
      try {
        const it = await addCustom({ title, year, kind: kind.replace("anime-", ""), anime: kind.startsWith("anime") });
        close2();
        if (ctx) {
          ctx.toast("Added " + it.title);
          ctx.go("#/item/" + it.id);
        }
      } catch (err) {
        msg.textContent = err.message;
        go.disabled = false;
      }
    };
  }
  window.ALVEON_STATIC = {
    openAdd,
    openPicker,
    handle,
    media,
    open,
    close,
    isOpen: () => sp.open,
    init(c) {
      ctx = c;
      const b = $("#sp-back");
      if (b) b.addEventListener("click", () => history.back());
      const nl = $("#sp-nxlang"), ns = $("#sp-nxsub");
      const nxChange = () => {
        if (sp.media) {
          Object.assign(sp.media, getNx());
          playMedia(sp.media, sp.pref);
        }
      };
      if (nl) {
        nl.value = getNx().nxLang;
        nl.onchange = () => {
          LS.set("alveon.nxlang", nl.value);
          nxChange();
        };
      }
      if (ns) {
        ns.value = getNx().nxSub;
        ns.onchange = () => {
          LS.set("alveon.nxsub", ns.value);
          nxChange();
        };
      }
      const lg = $("#sp-lang");
      if (lg) {
        lg.value = getLang();
        lg.onchange = () => {
          LS.set("alveon.lang", lg.value);
          if (sp.media) {
            sp.media.lang = lg.value;
            playMedia(sp.media, sp.pref);
          }
        };
      }
      const cb = $("#sp-block");
      if (cb) {
        cb.checked = LS.get("alveon.strict", false);
        cb.onchange = () => {
          LS.set("alveon.strict", cb.checked);
          applySandbox();
          const sel = $("#smartsource-select");
          if (sel && sel.onchange) sel.onchange();
        };
      }
    },
    saveState
  };
})();

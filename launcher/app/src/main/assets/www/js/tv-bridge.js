(() => {
  const A = window.AndroidTV;
  if (!A) return;
  const cbs = {};
  let n = 0;
  window.__jfCb = (id, ok, text) => {
    const f = cbs[id];
    delete cbs[id];
    if (f) f(ok, text);
  };
  const call = (op, arg) => new Promise((res, rej) => {
    const id = "c" + ++n;
    cbs[id] = (ok, text) => {
      if (!ok) return rej(new Error(text));
      try {
        res(JSON.parse(text));
      } catch (e) {
        rej(new Error("Bad answer from Jellyfin"));
      }
    };
    A.jfCall(op, arg || "", id);
  });
  window.JF = {
    status: () => JSON.parse(A.jfStatus()),
    save: (s, u, p) => A.jfSave(s, u, p),
    items: () => call("items"),
    refresh: () => call("refresh"),
    episodes: (id) => call("episodes", id),
    play: (id, title, resumeMs) => A.jfPlay(id, title, resumeMs || 0),
    cursor: (on) => A.cursor(!!on)
  };
})();

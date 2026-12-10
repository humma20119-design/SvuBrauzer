"use strict";
// Fon qismi: tarmoqni boshqaradi (bloklash, sarlavhalar, kuzatish) va cookie'lar bilan ishlaydi.
const port = browser.runtime.connectNative("browser");

let rules = []; // { re } yoki { types }
let headers = {}; // kichik harfli nom -> qiymat
let netlog = false;

// Andozalar:
//   "*://*.doubleclick.net/*"   yulduzchali andoza
//   "re:\\.mp4($|\\?)"          muntazam ifoda
//   "type:image|font|media"     resurs turi bo'yicha
function compile(p) {
  if (p.startsWith("type:")) return { types: p.slice(5).split("|") };
  if (p.startsWith("re:")) return { re: new RegExp(p.slice(3)) };
  const esc = p.replace(/[.+?^${}()|[\]\\]/g, "\\$&").replace(/\*/g, ".*");
  return { re: new RegExp("^" + esc + "$") };
}

function isBlocked(d) {
  if (d.type === "main_frame") return rules.some((r) => r.re && r.re.test(d.url));
  return rules.some((r) => (r.types && r.types.includes(d.type)) || (r.re && r.re.test(d.url)));
}

// Reklama bloklagich (SvuBrauzer paneli): ssenariy qoidalaridan alohida
let adRules = [];
let blockedCount = 0;

function isAd(d) {
  return d.type !== "main_frame" && adRules.some((r) => r.re && r.re.test(d.url));
}

browser.webRequest.onBeforeRequest.addListener(
  (d) => {
    const blocked = (rules.length > 0 && isBlocked(d)) || (adRules.length > 0 && isAd(d));
    if (blocked) blockedCount++;
    if (netlog) {
      port.postMessage({ type: "net", method: d.method, url: d.url, kind: d.type, blocked });
    }
    return blocked ? { cancel: true } : {};
  },
  { urls: ["<all_urls>"] },
  ["blocking"]
);

browser.webRequest.onBeforeSendHeaders.addListener(
  (d) => {
    const names = Object.keys(headers);
    if (!names.length) return {};
    const rh = d.requestHeaders.filter((h) => !names.includes(h.name.toLowerCase()));
    for (const n of names) rh.push({ name: n, value: headers[n] });
    return { requestHeaders: rh };
  },
  { urls: ["<all_urls>"] },
  ["blocking", "requestHeaders"]
);

const handlers = {
  async block(a) {
    for (const p of a.patterns || []) rules.push(compile(String(p)));
    return rules.length;
  },
  async adblock(a) {
    adRules = a.on ? (a.patterns || []).map((p) => compile(String(p))) : [];
    return adRules.length;
  },
  async stats() {
    return blockedCount;
  },
  async unblock() {
    rules = [];
    return 0;
  },
  async headers(a) {
    headers = {};
    for (const [k, v] of Object.entries(a.headers || {})) headers[k.toLowerCase()] = String(v);
    return Object.keys(headers).length;
  },
  async netlog(a) {
    netlog = a.on !== false;
    return netlog;
  },
  async cookies(a) {
    const act = a.action || "get";
    if (act === "get") {
      const list = await browser.cookies.getAll({ url: a.url });
      return list.map((c) => ({ name: c.name, value: c.value, domain: c.domain, path: c.path }));
    }
    if (act === "set") {
      await browser.cookies.set({
        url: a.url,
        name: a.name,
        value: String(a.value ?? ""),
        path: a.path || "/",
      });
      return true;
    }
    if (act === "clear") {
      const list = await browser.cookies.getAll({ url: a.url });
      for (const c of list) await browser.cookies.remove({ url: a.url, name: c.name });
      return list.length;
    }
    throw new Error("cookies: action = get | set | clear");
  },
};

port.onMessage.addListener(async (m) => {
  try {
    const h = handlers[m.cmd];
    if (!h) throw new Error("Noma'lum fon buyrug'i: " + m.cmd);
    const result = await h(m);
    port.postMessage({ type: "res", id: m.id, ok: true, result: result === undefined ? null : result });
  } catch (e) {
    port.postMessage({ type: "res", id: m.id, ok: false, error: String((e && e.message) || e) });
  }
});

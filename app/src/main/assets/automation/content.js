"use strict";
// Sahifa ichida ishlaydigan qism: Kotlin'dan buyruq oladi, DOM bilan ishlaydi, javob qaytaradi.
(() => {
  if (window.__avtoInjected) return;
  window.__avtoInjected = true;

  const port = browser.runtime.connectNative("browser");
  const sleep = (ms) => new Promise((r) => setTimeout(r, ms));
  const AsyncFunction = (async () => {}).constructor;

  // ---------- Element qidirish ----------
  // Selektor turlari:
  //   ".css .selektor"         oddiy CSS
  //   "text=Kirish"            ko'rinadigan matni bo'yicha
  //   "xpath=//button[1]"      XPath
  //   "iframe#x >>> .btn"      ">>>" iframe (bir xil domen) yoki shadow DOM ichiga kiradi
  function byText(text, root) {
    const t = text.trim().toLowerCase();
    const all = Array.from(
      root.querySelectorAll(
        "a,button,input[type=submit],input[type=button],label,span,div,td,th,li,p,h1,h2,h3,h4,h5,option,summary"
      )
    );
    const matches = all.filter((el) =>
      String(el.innerText || el.value || "").trim().toLowerCase().includes(t)
    );
    // eng ichki (aniq) elementlarni qoldiramiz
    return matches.filter((el) => !matches.some((o) => o !== el && el.contains(o)));
  }

  function queryOne(sel, root) {
    if (sel.startsWith("text=")) return byText(sel.slice(5), root);
    if (sel.startsWith("xpath=")) {
      const doc = root.ownerDocument || root;
      const r = doc.evaluate(sel.slice(6), root, null, XPathResult.ORDERED_NODE_SNAPSHOT_TYPE, null);
      const out = [];
      for (let i = 0; i < r.snapshotLength; i++) out.push(r.snapshotItem(i));
      return out;
    }
    return Array.from(root.querySelectorAll(sel));
  }

  function deepQueryAll(sel) {
    const parts = String(sel).split(">>>").map((s) => s.trim());
    let roots = [document];
    for (let i = 0; i < parts.length; i++) {
      const found = [];
      for (const r of roots) found.push(...queryOne(parts[i], r));
      if (i === parts.length - 1) return found;
      roots = [];
      for (const el of found) {
        if (el.shadowRoot) roots.push(el.shadowRoot);
        else if (el.contentDocument) roots.push(el.contentDocument);
      }
    }
    return [];
  }

  function isVisible(el) {
    if (!el.getBoundingClientRect) return true;
    const r = el.getBoundingClientRect();
    if (r.width === 0 && r.height === 0) return false;
    const st = (el.ownerDocument.defaultView || window).getComputedStyle(el);
    return st.visibility !== "hidden" && st.display !== "none";
  }

  // visible: true -> faqat ko'rinadigan; false -> hammasi; berilmasa -> avval ko'rinadiganlar
  function findAll(a) {
    if (!a.sel) throw new Error("'sel' berilmagan");
    const els = deepQueryAll(a.sel);
    if (a.visible === false) return els;
    const vis = els.filter(isVisible);
    if (a.visible === true) return vis;
    return vis.length ? vis : els;
  }

  function find(a) {
    const els = findAll(a);
    const i = a.index || 0;
    const el = i < 0 ? els[els.length + i] : els[i];
    if (!el) throw new Error("Element topilmadi: " + a.sel);
    return el;
  }

  // ---------- Hodisalar ----------
  function fire(el, type, init = {}) {
    let C = Event;
    if (type.startsWith("key")) C = KeyboardEvent;
    else if (type.startsWith("pointer") && typeof PointerEvent !== "undefined") C = PointerEvent;
    else if (type.startsWith("mouse")) C = MouseEvent;
    return el.dispatchEvent(
      new C(type, Object.assign({ bubbles: true, cancelable: true, composed: true }, init))
    );
  }

  function realClick(el) {
    const r = el.getBoundingClientRect();
    const xy = { clientX: r.left + r.width / 2, clientY: r.top + r.height / 2, button: 0 };
    fire(el, "pointerover", xy);
    fire(el, "mouseover", xy);
    fire(el, "pointerdown", xy);
    fire(el, "mousedown", xy);
    if (el.focus) el.focus();
    fire(el, "pointerup", xy);
    fire(el, "mouseup", xy);
    el.click();
  }

  function setValue(el, v) {
    if (el.isContentEditable) {
      el.focus();
      document.execCommand("selectAll", false, null);
      document.execCommand("insertText", false, v);
      return;
    }
    el.value = v;
    fire(el, "input");
    fire(el, "change");
  }

  async function typeText(el, a) {
    el.scrollIntoView({ block: "center" });
    el.focus();
    const text = a.text == null ? "" : String(a.text);
    const clear = a.clear !== false;
    if (!a.delay) {
      setValue(el, clear ? text : (el.value || "") + text);
      return;
    }
    if (clear) setValue(el, "");
    for (const ch of text) {
      fire(el, "keydown", { key: ch });
      fire(el, "keypress", { key: ch });
      if (el.isContentEditable) document.execCommand("insertText", false, ch);
      else {
        el.value = (el.value || "") + ch;
        fire(el, "input");
      }
      fire(el, "keyup", { key: ch });
      await sleep(a.delay);
    }
    fire(el, "change");
  }

  function pressEnter(el) {
    const init = { key: "Enter", code: "Enter", keyCode: 13, which: 13 };
    const notPrevented = fire(el, "keydown", init);
    fire(el, "keypress", init);
    fire(el, "keyup", init);
    if (notPrevented && el.form) {
      if (el.form.requestSubmit) el.form.requestSubmit();
      else el.form.submit();
    }
  }

  // ---------- O'qish ----------
  function readEl(el, attr) {
    const tag = el.tagName;
    switch (attr) {
      case undefined:
      case null:
      case "":
        if (tag === "INPUT" || tag === "TEXTAREA" || tag === "SELECT") return el.value;
        return String(el.innerText ?? el.textContent ?? "").trim();
      case "text":
        return String(el.innerText ?? el.textContent ?? "").trim();
      case "value":
        return el.value;
      case "html":
        return el.innerHTML;
      case "outerHtml":
        return el.outerHTML;
      case "href":
      case "src":
        return typeof el[attr] === "string" && el[attr] ? el[attr] : el.getAttribute(attr);
      default:
        return el.getAttribute(attr);
    }
  }

  function readStruct(el, fields) {
    const o = {};
    for (const [k, f] of Object.entries(fields)) {
      const spec = typeof f === "string" ? { sel: f } : f;
      const sub = spec.sel ? queryOne(spec.sel, el)[0] : el;
      o[k] = sub ? readEl(sub, spec.attr) : null;
    }
    return o;
  }

  function toPlain(v) {
    if (v === undefined) return null;
    if (v && typeof v === "object" && "nodeType" in v) return v.outerHTML || v.textContent;
    try {
      return JSON.parse(JSON.stringify(v));
    } catch {
      return String(v);
    }
  }

  // Javob yuborilgandan keyin bajariladigan amal (masalan, sahifani almashtiradigan bosish)
  const after = (fn, value = true) => ({ __after: fn, value });

  // ---------- Buyruqlar ----------
  const handlers = {
    async info() {
      return { url: location.href, title: document.title, ready: document.readyState };
    },
    async exists(a) {
      return findAll(a).length > 0;
    },
    async count(a) {
      return findAll(a).length;
    },
    async click(a) {
      const el = find(a);
      el.scrollIntoView({ block: "center" });
      return after(() => realClick(el));
    },
    async type(a) {
      const el = find(a);
      await typeText(el, a);
      if (a.enter) return after(() => pressEnter(el));
      return true;
    },
    async select(a) {
      const el = find(a);
      const want = String(a.value);
      const opts = Array.from(el.options || []);
      const opt = opts.find((o) => o.value === want) || opts.find((o) => o.text.trim() === want);
      if (!opt) throw new Error("Variant topilmadi: " + want);
      el.value = opt.value;
      fire(el, "input");
      fire(el, "change");
      return opt.value;
    },
    async check(a) {
      const el = find(a);
      const want = a.value !== false;
      if (el.checked !== want) realClick(el);
      return el.checked;
    },
    async hover(a) {
      const el = find(a);
      for (const t of ["pointerover", "mouseover", "pointerenter", "mouseenter", "mousemove"]) fire(el, t);
      return true;
    },
    async focus(a) {
      find(a).focus();
      return true;
    },
    async scroll(a) {
      if (a.sel) {
        find(a).scrollIntoView({ block: "center" });
        return true;
      }
      if (a.y === "bottom") window.scrollTo(0, document.documentElement.scrollHeight);
      else if (a.y === "top") window.scrollTo(0, 0);
      else window.scrollBy(0, Number(a.y ?? window.innerHeight * 0.8));
      return window.scrollY;
    },
    async read(a) {
      return readEl(find(a), a.attr);
    },
    async readAll(a) {
      const els = findAll(a);
      const lim = a.limit || els.length;
      return els.slice(0, lim).map((el) => (a.fields ? readStruct(el, a.fields) : readEl(el, a.attr)));
    },
    async html(a) {
      return a.sel ? find(a).outerHTML : document.documentElement.outerHTML;
    },
    // Kengaytma muhitida JS (sahifa CSP'si to'smaydi). "return" yozish shart emas.
    async eval(a) {
      let fn;
      try {
        fn = new AsyncFunction("args", "return (" + a.code + "\n)");
      } catch (e) {
        fn = new AsyncFunction("args", a.code);
      }
      return toPlain(await fn(a.args));
    },
    // Sahifaning o'z JS muhitida (sahifa o'zgaruvchilari ko'rinadi, lekin CSP to'sishi mumkin)
    async pageEval(a) {
      const w = window.wrappedJSObject;
      const r = w.eval(a.code);
      const s = w.JSON.stringify(r);
      return s === undefined ? null : JSON.parse(s);
    },
  };

  port.onMessage.addListener(async (m) => {
    try {
      const h = handlers[m.cmd];
      if (!h) throw new Error("Noma'lum buyruq: " + m.cmd);
      const out = await h(m);
      const later = out && out.__after;
      port.postMessage({ type: "res", id: m.id, ok: true, result: later ? out.value : toPlain(out) });
      if (later) {
        setTimeout(() => {
          try {
            later();
          } catch (e) {
            port.postMessage({ type: "log", text: "Keyingi amalda xato: " + e.message });
          }
        }, 0);
      }
    } catch (e) {
      port.postMessage({ type: "res", id: m.id, ok: false, error: String((e && e.message) || e) });
    }
  });
})();

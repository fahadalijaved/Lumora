// Lumora's plugin environment (2026-12-21): the web and Node pieces a Nuvio-format scraper expects,
// on top of QuickJS, which has none of them. Written for Lumora; no other runtime's code is in it.
//
// Everything that leaves the sandbox goes through __lumora (PluginHost.kt): web requests, timers,
// random bytes, hashes and ciphers, URL parsing, the log and the answer. A scraper sees only what
// is defined here: no files, no Android, no other app data.
(function () {
  'use strict';
  var G = globalThis;
  var H = G.__lumora;

  G.window = G;
  G.self = G;
  G.global = G;

  // ── console ──────────────────────────────────────────────────────────────────────────────────
  function show(v) {
    if (typeof v === 'string') return v;
    if (v instanceof Error) return (v.name || 'Error') + ': ' + v.message;
    try { return JSON.stringify(v); } catch (e) { return String(v); }
  }
  function line(args) { return Array.prototype.map.call(args, show).join(' '); }
  G.console = {
    log: function () { H.log('log', line(arguments)); },
    info: function () { H.log('info', line(arguments)); },
    debug: function () { H.log('debug', line(arguments)); },
    warn: function () { H.log('warn', line(arguments)); },
    error: function () { H.log('error', line(arguments)); },
    trace: function () { H.log('debug', line(arguments)); },
  };

  // ── timers: a host sleep, then the callback, if it wasn't cleared meanwhile ──────────────────
  var live = {};
  var nextTimer = 1;
  G.setTimeout = function (fn, ms) {
    var args = Array.prototype.slice.call(arguments, 2);
    var id = nextTimer++;
    live[id] = true;
    H.sleep(Math.max(0, Number(ms) || 0)).then(function () {
      if (!live[id]) return;
      delete live[id];
      if (typeof fn === 'function') fn.apply(null, args);
    });
    return id;
  };
  G.clearTimeout = function (id) { delete live[id]; };
  G.setInterval = function (fn, ms) {
    var id = nextTimer++;
    var every = Math.max(10, Number(ms) || 0);
    live[id] = true;
    (function tick() {
      H.sleep(every).then(function () {
        if (!live[id]) return;
        try { fn(); } finally { if (live[id]) tick(); }
      });
    })();
    return id;
  };
  G.clearInterval = G.clearTimeout;
  G.setImmediate = function (fn) { return G.setTimeout(fn, 0); };
  G.clearImmediate = G.clearTimeout;
  G.queueMicrotask = function (fn) { Promise.resolve().then(fn); };

  // ── bytes: base64, hex, UTF-8 ────────────────────────────────────────────────────────────────
  var ALPHABET = 'ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789+/';
  var DECODE = {};
  for (var i = 0; i < 64; i++) DECODE[ALPHABET.charAt(i)] = i;
  DECODE['-'] = 62; DECODE['_'] = 63;

  function toBase64(u8) {
    var out = '';
    var n = u8.length;
    for (var i = 0; i < n; i += 3) {
      var a = u8[i], b = i + 1 < n ? u8[i + 1] : 0, c = i + 2 < n ? u8[i + 2] : 0;
      var t = (a << 16) | (b << 8) | c;
      out += ALPHABET.charAt((t >> 18) & 63) + ALPHABET.charAt((t >> 12) & 63) +
        (i + 1 < n ? ALPHABET.charAt((t >> 6) & 63) : '=') + (i + 2 < n ? ALPHABET.charAt(t & 63) : '=');
    }
    return out;
  }
  function fromBase64(s) {
    s = String(s).replace(/[\s=]/g, '');
    var out = new Uint8Array(Math.floor(s.length * 3 / 4));
    var o = 0, acc = 0, bits = 0;
    for (var i = 0; i < s.length; i++) {
      var v = DECODE[s.charAt(i)];
      if (v === undefined) throw new Error('InvalidCharacterError: not base64');
      acc = (acc << 6) | v;
      bits += 6;
      if (bits >= 8) { bits -= 8; out[o++] = (acc >> bits) & 255; }
    }
    return out.subarray(0, o);
  }
  function toHex(u8) {
    var s = '';
    for (var i = 0; i < u8.length; i++) s += (u8[i] < 16 ? '0' : '') + u8[i].toString(16);
    return s;
  }
  function fromHex(s) {
    s = String(s);
    var out = new Uint8Array(s.length >> 1);
    for (var i = 0; i < out.length; i++) out[i] = parseInt(s.substr(i * 2, 2), 16);
    return out;
  }
  function utf8Encode(str) {
    str = String(str);
    var out = [];
    for (var i = 0; i < str.length; i++) {
      var c = str.charCodeAt(i);
      if (c >= 0xd800 && c <= 0xdbff && i + 1 < str.length) {
        var d = str.charCodeAt(i + 1);
        if (d >= 0xdc00 && d <= 0xdfff) { c = 0x10000 + ((c - 0xd800) << 10) + (d - 0xdc00); i++; } else c = 0xfffd;
      } else if (c >= 0xd800 && c <= 0xdfff) c = 0xfffd;
      if (c < 0x80) out.push(c);
      else if (c < 0x800) out.push(0xc0 | (c >> 6), 0x80 | (c & 63));
      else if (c < 0x10000) out.push(0xe0 | (c >> 12), 0x80 | ((c >> 6) & 63), 0x80 | (c & 63));
      else out.push(0xf0 | (c >> 18), 0x80 | ((c >> 12) & 63), 0x80 | ((c >> 6) & 63), 0x80 | (c & 63));
    }
    return new Uint8Array(out);
  }
  function utf8Decode(u8) {
    var s = '';
    var chunk = [];
    function flush() { s += String.fromCharCode.apply(null, chunk); chunk = []; }
    for (var i = 0; i < u8.length;) {
      var b = u8[i], c, need;
      if (b < 0x80) { c = b; need = 0; }
      else if (b >= 0xc2 && b < 0xe0) { c = b & 31; need = 1; }
      else if (b >= 0xe0 && b < 0xf0) { c = b & 15; need = 2; }
      else if (b >= 0xf0 && b < 0xf5) { c = b & 7; need = 3; }
      else { chunk.push(0xfffd); i++; continue; }
      // A sequence cut off by the end of the bytes.
      if (need > 0 && i + need >= u8.length) { chunk.push(0xfffd); break; }
      var ok = true;
      for (var k = 1; k <= need; k++) {
        var x = u8[i + k];
        if (x === undefined || (x & 0xc0) !== 0x80) { ok = false; break; }
        c = (c << 6) | (x & 63);
      }
      if (!ok) { chunk.push(0xfffd); i++; continue; }
      i += need + 1;
      if (c >= 0x10000) { c -= 0x10000; chunk.push(0xd800 + (c >> 10), 0xdc00 + (c & 1023)); } else chunk.push(c);
      if (chunk.length > 8000) flush();
    }
    flush();
    return s;
  }
  function latin1(u8) {
    var s = '';
    for (var i = 0; i < u8.length; i += 0x8000) s += String.fromCharCode.apply(null, u8.subarray(i, i + 0x8000));
    return s;
  }
  function bytesOf(v) {
    if (v instanceof Uint8Array) return v;
    if (v instanceof ArrayBuffer) return new Uint8Array(v);
    if (ArrayBuffer.isView(v)) return new Uint8Array(v.buffer, v.byteOffset, v.byteLength);
    if (Array.isArray(v)) return new Uint8Array(v);
    if (typeof v === 'string') return utf8Encode(v);
    throw new TypeError('expected bytes');
  }
  function bufferOf(u8) { return u8.buffer.slice(u8.byteOffset, u8.byteOffset + u8.byteLength); }

  G.btoa = function (s) {
    s = String(s);
    var u = new Uint8Array(s.length);
    for (var i = 0; i < s.length; i++) {
      var c = s.charCodeAt(i);
      if (c > 255) throw new Error('InvalidCharacterError: btoa takes Latin-1 text');
      u[i] = c;
    }
    return toBase64(u);
  };
  G.atob = function (s) { return latin1(fromBase64(s)); };

  function TextEncoder() {}
  TextEncoder.prototype.encoding = 'utf-8';
  TextEncoder.prototype.encode = function (s) { return utf8Encode(s === undefined ? '' : s); };
  function TextDecoder(label) { this.encoding = String(label || 'utf-8').toLowerCase(); }
  TextDecoder.prototype.decode = function (v) {
    if (v === undefined) return '';
    var u = bytesOf(v);
    return (this.encoding === 'latin1' || this.encoding === 'iso-8859-1' || this.encoding === 'ascii') ? latin1(u) : utf8Decode(u);
  };
  G.TextEncoder = TextEncoder;
  G.TextDecoder = TextDecoder;

  // ── Buffer: the parts of Node's that scrapers use ────────────────────────────────────────────
  class Buffer extends Uint8Array {
    toString(enc) {
      switch (String(enc || 'utf8').toLowerCase()) {
        case 'base64': return toBase64(this);
        case 'base64url': return toBase64(this).replace(/\+/g, '-').replace(/\//g, '_').replace(/=+$/, '');
        case 'hex': return toHex(this);
        case 'latin1': case 'binary': case 'ascii': return latin1(this);
        default: return utf8Decode(this);
      }
    }
    toJSON() { return { type: 'Buffer', data: Array.prototype.slice.call(this) }; }
    equals(o) {
      if (!o || o.length !== this.length) return false;
      for (var i = 0; i < this.length; i++) if (this[i] !== o[i]) return false;
      return true;
    }
    static from(v, enc) {
      var u;
      if (typeof v === 'string') {
        switch (String(enc || 'utf8').toLowerCase()) {
          case 'base64': case 'base64url': u = fromBase64(v); break;
          case 'hex': u = fromHex(v); break;
          case 'latin1': case 'binary': case 'ascii': {
            u = new Uint8Array(v.length);
            for (var i = 0; i < v.length; i++) u[i] = v.charCodeAt(i) & 255;
            break;
          }
          default: u = utf8Encode(v);
        }
      } else if (v && v.type === 'Buffer' && Array.isArray(v.data)) u = new Uint8Array(v.data);
      else u = bytesOf(v);
      var b = new Buffer(u.length);
      b.set(u);
      return b;
    }
    static alloc(n, fill) { var b = new Buffer(n); if (fill !== undefined) b.fill(typeof fill === 'number' ? fill : 0); return b; }
    static allocUnsafe(n) { return new Buffer(n); }
    static isBuffer(v) { return v instanceof Buffer; }
    static byteLength(v, enc) { return typeof v === 'string' ? Buffer.from(v, enc).length : bytesOf(v).byteLength; }
    static concat(list, total) {
      var n = 0, i;
      for (i = 0; i < list.length; i++) n += list[i].length;
      var b = new Buffer(total === undefined ? n : total);
      var at = 0;
      for (i = 0; i < list.length && at < b.length; i++) { b.set(bytesOf(list[i]).subarray(0, b.length - at), at); at += list[i].length; }
      return b;
    }
  }
  G.Buffer = Buffer;

  // ── URL and URLSearchParams (parsed by the host, so relative links resolve like a browser) ──
  function enc(s) { return encodeURIComponent(s).replace(/%20/g, '+'); }
  function dec(s) { try { return decodeURIComponent(String(s).replace(/\+/g, ' ')); } catch (e) { return String(s); } }

  function URLSearchParams(init) {
    this._p = [];
    this._url = null;
    if (init == null) return;
    if (init instanceof URLSearchParams) { this._p = init._p.slice(); return; }
    if (typeof init === 'string') {
      var s = init.charAt(0) === '?' ? init.slice(1) : init;
      if (s) s.split('&').forEach(function (kv) {
        if (!kv) return;
        var at = kv.indexOf('=');
        this._p.push(at < 0 ? [dec(kv), ''] : [dec(kv.slice(0, at)), dec(kv.slice(at + 1))]);
      }, this);
      return;
    }
    if (Array.isArray(init) || typeof init[Symbol.iterator] === 'function') {
      for (var pair of init) this._p.push([String(pair[0]), String(pair[1])]);
      return;
    }
    Object.keys(init).forEach(function (k) { this._p.push([k, String(init[k])]); }, this);
  }
  URLSearchParams.prototype._changed = function () { if (this._url) this._url._fromParams(this); };
  URLSearchParams.prototype.append = function (k, v) { this._p.push([String(k), String(v)]); this._changed(); };
  URLSearchParams.prototype.delete = function (k) { k = String(k); this._p = this._p.filter(function (p) { return p[0] !== k; }); this._changed(); };
  URLSearchParams.prototype.get = function (k) { k = String(k); for (var i = 0; i < this._p.length; i++) if (this._p[i][0] === k) return this._p[i][1]; return null; };
  URLSearchParams.prototype.getAll = function (k) { k = String(k); return this._p.filter(function (p) { return p[0] === k; }).map(function (p) { return p[1]; }); };
  URLSearchParams.prototype.has = function (k) { return this.get(k) !== null; };
  URLSearchParams.prototype.set = function (k, v) {
    k = String(k); v = String(v);
    var done = false;
    this._p = this._p.filter(function (p) { if (p[0] !== k) return true; if (done) return false; p[1] = v; done = true; return true; });
    if (!done) this._p.push([k, v]);
    this._changed();
  };
  URLSearchParams.prototype.sort = function () { this._p.sort(function (a, b) { return a[0] < b[0] ? -1 : a[0] > b[0] ? 1 : 0; }); this._changed(); };
  URLSearchParams.prototype.toString = function () { return this._p.map(function (p) { return enc(p[0]) + '=' + enc(p[1]); }).join('&'); };
  URLSearchParams.prototype.forEach = function (fn, self) { this._p.forEach(function (p) { fn.call(self, p[1], p[0], this); }, this); };
  URLSearchParams.prototype.keys = function () { return this._p.map(function (p) { return p[0]; })[Symbol.iterator](); };
  URLSearchParams.prototype.values = function () { return this._p.map(function (p) { return p[1]; })[Symbol.iterator](); };
  URLSearchParams.prototype.entries = function () { return this._p.map(function (p) { return [p[0], p[1]]; })[Symbol.iterator](); };
  URLSearchParams.prototype[Symbol.iterator] = URLSearchParams.prototype.entries;
  Object.defineProperty(URLSearchParams.prototype, 'size', { get: function () { return this._p.length; } });
  G.URLSearchParams = URLSearchParams;

  function URL(input, base) {
    var parsed = H.url(String(input), base === undefined || base === null ? '' : String(base));
    if (!parsed) throw new TypeError('Invalid URL: ' + input);
    this._set(JSON.parse(parsed));
  }
  URL.canParse = function (input, base) { return !!H.url(String(input), base == null ? '' : String(base)); };
  URL.prototype._set = function (p) {
    this._p = p;
    this._params = new URLSearchParams(p.search);
    this._params._url = this;
  };
  URL.prototype._rebuild = function () {
    var p = this._p;
    var auth = p.username ? p.username + (p.password ? ':' + p.password : '') + '@' : '';
    var href = p.protocol + '//' + auth + p.host + p.pathname + p.search + p.hash;
    var again = H.url(href, '');
    if (again) this._set(JSON.parse(again));
  };
  URL.prototype._fromParams = function (params) {
    var q = params.toString();
    this._p.search = q ? '?' + q : '';
    this._rebuild();
  };
  ['protocol', 'username', 'password', 'host', 'hostname', 'port', 'pathname', 'search', 'hash'].forEach(function (k) {
    Object.defineProperty(URL.prototype, k, {
      get: function () { return this._p[k]; },
      set: function (v) {
        v = String(v);
        if (k === 'search') v = v && v.charAt(0) !== '?' ? '?' + v : v;
        if (k === 'hash') v = v && v.charAt(0) !== '#' ? '#' + v : v;
        if (k === 'protocol' && v.slice(-1) !== ':') v += ':';
        if (k === 'hostname') this._p.host = v + (this._p.port ? ':' + this._p.port : '');
        if (k === 'port') this._p.host = this._p.hostname + (v ? ':' + v : '');
        this._p[k] = v;
        this._rebuild();
      },
    });
  });
  Object.defineProperty(URL.prototype, 'href', {
    get: function () { return this._p.href; },
    set: function (v) { var p = H.url(String(v), ''); if (!p) throw new TypeError('Invalid URL: ' + v); this._set(JSON.parse(p)); },
  });
  Object.defineProperty(URL.prototype, 'origin', { get: function () { return this._p.origin; } });
  Object.defineProperty(URL.prototype, 'searchParams', { get: function () { return this._params; } });
  URL.prototype.toString = function () { return this._p.href; };
  URL.prototype.toJSON = function () { return this._p.href; };
  G.URL = URL;

  // ── AbortController ──────────────────────────────────────────────────────────────────────────
  function DOMException(message, name) { this.message = String(message || ''); this.name = name || 'Error'; }
  DOMException.prototype = Object.create(Error.prototype);
  DOMException.prototype.constructor = DOMException;
  G.DOMException = DOMException;

  function AbortSignal() { this.aborted = false; this.reason = undefined; this.onabort = null; this._l = []; }
  AbortSignal.prototype.addEventListener = function (type, fn) { if (type === 'abort' && typeof fn === 'function') this._l.push(fn); };
  AbortSignal.prototype.removeEventListener = function (type, fn) { this._l = this._l.filter(function (f) { return f !== fn; }); };
  AbortSignal.prototype.throwIfAborted = function () { if (this.aborted) throw this.reason; };
  AbortSignal.prototype._abort = function (reason) {
    if (this.aborted) return;
    this.aborted = true;
    this.reason = reason === undefined ? new DOMException('This operation was aborted', 'AbortError') : reason;
    var event = { type: 'abort', target: this };
    if (typeof this.onabort === 'function') this.onabort(event);
    this._l.slice().forEach(function (fn) { fn(event); });
  };
  AbortSignal.abort = function (reason) { var s = new AbortSignal(); s._abort(reason); return s; };
  AbortSignal.timeout = function (ms) {
    var s = new AbortSignal();
    G.setTimeout(function () { s._abort(new DOMException('The operation timed out', 'TimeoutError')); }, ms);
    return s;
  };
  AbortSignal.any = function (signals) {
    var s = new AbortSignal();
    (signals || []).forEach(function (o) {
      if (o.aborted) s._abort(o.reason); else o.addEventListener('abort', function () { s._abort(o.reason); });
    });
    return s;
  };
  function AbortController() { this.signal = new AbortSignal(); }
  AbortController.prototype.abort = function (reason) { this.signal._abort(reason); };
  G.AbortSignal = AbortSignal;
  G.AbortController = AbortController;

  // ── fetch ────────────────────────────────────────────────────────────────────────────────────
  function Headers(init) {
    this._m = {};
    if (!init) return;
    if (init instanceof Headers) { init.forEach(function (v, k) { this.append(k, v); }, this); return; }
    if (Array.isArray(init)) { init.forEach(function (p) { this.append(p[0], p[1]); }, this); return; }
    Object.keys(init).forEach(function (k) { if (init[k] !== undefined && init[k] !== null) this.append(k, init[k]); }, this);
  }
  Headers.prototype.append = function (k, v) {
    k = String(k).toLowerCase();
    (this._m[k] = this._m[k] || []).push(String(v));
  };
  Headers.prototype.set = function (k, v) { this._m[String(k).toLowerCase()] = [String(v)]; };
  Headers.prototype.get = function (k) { var v = this._m[String(k).toLowerCase()]; return v ? v.join(', ') : null; };
  Headers.prototype.getSetCookie = function () { return (this._m['set-cookie'] || []).slice(); };
  Headers.prototype.has = function (k) { return String(k).toLowerCase() in this._m; };
  Headers.prototype.delete = function (k) { delete this._m[String(k).toLowerCase()]; };
  Headers.prototype.forEach = function (fn, self) {
    Object.keys(this._m).sort().forEach(function (k) { fn.call(self, this._m[k].join(', '), k, this); }, this);
  };
  Headers.prototype.entries = function () { var out = []; this.forEach(function (v, k) { out.push([k, v]); }); return out[Symbol.iterator](); };
  Headers.prototype.keys = function () { return Object.keys(this._m).sort()[Symbol.iterator](); };
  Headers.prototype.values = function () { var out = []; this.forEach(function (v) { out.push(v); }); return out[Symbol.iterator](); };
  Headers.prototype[Symbol.iterator] = Headers.prototype.entries;
  G.Headers = Headers;

  // A response from the host ([meta.id] holds its body there), or one a scraper builds itself.
  function Response(body, init) {
    init = init || {};
    this._id = null;
    this._text = body == null ? '' : (typeof body === 'string' ? body : utf8Decode(bytesOf(body)));
    this.status = init.status === undefined ? 200 : init.status;
    this.statusText = init.statusText || '';
    this.headers = new Headers(init.headers);
    this.ok = this.status >= 200 && this.status < 300;
    this.url = '';
    this.redirected = false;
    this.type = 'default';
    this.bodyUsed = false;
  }
  function fromHost(meta) {
    var r = new Response(null, { status: meta.status, statusText: meta.statusText, headers: meta.headers });
    r._id = meta.id;
    r._text = null;
    r.url = meta.url;
    r.redirected = !!meta.redirected;
    r.type = 'basic';
    return r;
  }
  Response.prototype.text = function () {
    var self = this;
    self.bodyUsed = true;
    return Promise.resolve().then(function () { return self._id === null ? self._text : H.bodyText(self._id); });
  };
  Response.prototype.json = function () { return this.text().then(function (t) { return JSON.parse(t); }); };
  Response.prototype.arrayBuffer = function () {
    var self = this;
    self.bodyUsed = true;
    return Promise.resolve().then(function () {
      return bufferOf(self._id === null ? utf8Encode(self._text) : new Uint8Array(H.bodyBytes(self._id)));
    });
  };
  Response.prototype.bytes = function () { return this.arrayBuffer().then(function (b) { return new Uint8Array(b); }); };
  Response.prototype.blob = function () { return this.arrayBuffer(); };
  Response.prototype.clone = function () {
    var r = new Response(this._text, { status: this.status, statusText: this.statusText, headers: this.headers });
    r._id = this._id;
    r.url = this.url;
    return r;
  };
  Response.json = function (data, init) {
    var r = new Response(JSON.stringify(data), init);
    if (!r.headers.has('content-type')) r.headers.set('content-type', 'application/json');
    return r;
  };
  G.Response = Response;

  function Request(input, init) {
    init = init || {};
    this.url = typeof input === 'string' ? input : String((input && (input.href || input.url)) || input);
    this.method = String(init.method || (input && input.method) || 'GET').toUpperCase();
    this.headers = new Headers(init.headers || (input && input.headers));
    this.body = init.body === undefined ? (input && input.body) : init.body;
    this.signal = init.signal || (input && input.signal) || null;
    this.redirect = init.redirect || (input && input.redirect) || 'follow';
  }
  G.Request = Request;

  G.fetch = function (input, init) {
    var req = new Request(input, init);
    var out = { url: req.url, method: req.method, headers: {}, redirect: req.redirect };
    req.headers.forEach(function (v, k) { out.headers[k] = v; });
    var body = req.body;
    if (body != null) {
      if (typeof body === 'string') out.bodyText = body;
      else if (body instanceof URLSearchParams) {
        out.bodyText = body.toString();
        if (!req.headers.has('content-type')) out.headers['content-type'] = 'application/x-www-form-urlencoded;charset=UTF-8';
      } else if (body instanceof ArrayBuffer || ArrayBuffer.isView(body)) out.bodyBase64 = toBase64(bytesOf(body));
      else out.bodyText = String(body);
    }
    var signal = req.signal;
    if (signal && signal.aborted) return Promise.reject(signal.reason);
    var call = H.fetch(JSON.stringify(out)).then(
      function (meta) { return fromHost(JSON.parse(meta)); },
      function (e) { throw new TypeError('fetch failed: ' + (e && e.message ? e.message : e)); }
    );
    if (!signal) return call;
    return new Promise(function (resolve, reject) {
      signal.addEventListener('abort', function () { reject(signal.reason); });
      call.then(resolve, reject);
    });
  };

  // ── crypto: random bytes, and the WebCrypto calls scrapers make (digest, HMAC, AES) ──────────
  function algName(a) { return String(typeof a === 'string' ? a : a && a.name).toUpperCase(); }
  function hashName(a) { return algName(a && a.hash ? a.hash : a); }
  function notSupported(what) { return Promise.reject(new DOMException(what + ' is not supported here', 'NotSupportedError')); }

  var subtle = {
    digest: function (alg, data) {
      return Promise.resolve().then(function () { return bufferOf(new Uint8Array(H.digest(algName(alg), bytesOf(data)))); });
    },
    importKey: function (format, keyData, alg, extractable, usages) {
      if (format !== 'raw') return notSupported('importKey "' + format + '"');
      var a = typeof alg === 'string' ? { name: alg } : Object.assign({}, alg);
      a.name = algName(a);
      if (a.hash) a.hash = { name: hashName(a) };
      var raw = new Uint8Array(bytesOf(keyData));
      return Promise.resolve({ type: 'secret', algorithm: a, extractable: !!extractable, usages: usages || [], _raw: raw });
    },
    exportKey: function (format, key) {
      if (format !== 'raw') return notSupported('exportKey "' + format + '"');
      return Promise.resolve(bufferOf(key._raw));
    },
    sign: function (alg, key, data) {
      if (algName(alg) !== 'HMAC') return notSupported('sign ' + algName(alg));
      return Promise.resolve().then(function () {
        return bufferOf(new Uint8Array(H.hmac(hashName(key.algorithm), key._raw, bytesOf(data))));
      });
    },
    verify: function (alg, key, signature, data) {
      return subtle.sign(alg, key, data).then(function (mine) {
        var a = new Uint8Array(mine), b = bytesOf(signature);
        if (a.length !== b.length) return false;
        var diff = 0;
        for (var i = 0; i < a.length; i++) diff |= a[i] ^ b[i];
        return diff === 0;
      });
    },
  };
  function aes(encrypt) {
    return function (alg, key, data) {
      var mode = algName(alg).replace('AES-', '');
      if (mode !== 'CBC' && mode !== 'CTR' && mode !== 'GCM') return notSupported((encrypt ? 'encrypt ' : 'decrypt ') + algName(alg));
      return Promise.resolve().then(function () {
        var iv = bytesOf(alg.iv || alg.counter);
        return bufferOf(new Uint8Array(H.aes(mode, encrypt, key._raw, iv, bytesOf(data), alg.tagLength || 128)));
      });
    };
  }
  subtle.encrypt = aes(true);
  subtle.decrypt = aes(false);
  subtle.deriveBits = function () { return notSupported('deriveBits'); };
  subtle.deriveKey = function () { return notSupported('deriveKey'); };
  subtle.generateKey = function () { return notSupported('generateKey'); };

  G.crypto = {
    subtle: subtle,
    getRandomValues: function (arr) {
      var view = new Uint8Array(arr.buffer, arr.byteOffset, arr.byteLength);
      view.set(new Uint8Array(H.random(view.length)));
      return arr;
    },
    randomUUID: function () {
      var b = new Uint8Array(H.random(16));
      b[6] = (b[6] & 15) | 64;
      b[8] = (b[8] & 63) | 128;
      var h = toHex(b);
      return h.slice(0, 8) + '-' + h.slice(8, 12) + '-' + h.slice(12, 16) + '-' + h.slice(16, 20) + '-' + h.slice(20);
    },
  };

  // ── require: the few Node modules scrapers reach for ─────────────────────────────────────────
  var util = {
    types: {
      isUint8Array: function (x) { return x instanceof Uint8Array; },
      isArrayBuffer: function (x) { return x instanceof ArrayBuffer; },
      isAnyArrayBuffer: function (x) { return x instanceof ArrayBuffer; },
      isArrayBufferView: function (x) { return ArrayBuffer.isView(x); },
      isTypedArray: function (x) { return ArrayBuffer.isView(x) && !(x instanceof DataView); },
      isDataView: function (x) { return x instanceof DataView; },
      isPromise: function (x) { return x instanceof Promise; },
      isDate: function (x) { return x instanceof Date; },
      isRegExp: function (x) { return x instanceof RegExp; },
      isNativeError: function (x) { return x instanceof Error; },
      isMap: function (x) { return x instanceof Map; },
      isSet: function (x) { return x instanceof Set; },
    },
    TextEncoder: TextEncoder,
    TextDecoder: TextDecoder,
    inspect: function (v) { return show(v); },
    format: function () { return line(arguments); },
    isArray: Array.isArray,
    deprecate: function (fn) { return fn; },
    inherits: function (child, parent) { Object.setPrototypeOf(child.prototype, parent.prototype); Object.setPrototypeOf(child, parent); },
    promisify: function (fn) {
      return function () {
        var args = Array.prototype.slice.call(arguments);
        var self = this;
        return new Promise(function (resolve, reject) {
          args.push(function (err, value) { if (err) reject(err); else resolve(value); });
          fn.apply(self, args);
        });
      };
    },
  };
  var modules = {
    util: util,
    buffer: { Buffer: Buffer },
    url: { URL: URL, URLSearchParams: URLSearchParams },
  };
  // The libraries Lumora lends (assets/plugins/lib): evaluated before the scraper, only when its
  // code names them, each registering itself in __lumoraModules. Scrapers ask for cheerio under
  // the names of its React Native builds too.
  var lent = {
    'cheerio': 'cheerio',
    'cheerio-without-node-native': 'cheerio',
    'react-native-cheerio': 'cheerio',
    'crypto-js': 'crypto-js',
  };
  G.require = function (name) {
    var key = String(name).replace(/^node:/, '');
    if (Object.prototype.hasOwnProperty.call(modules, key)) return modules[key];
    var lib = lent[key] || (key.indexOf('crypto-js/') === 0 ? 'crypto-js' : null);
    var loaded = G.__lumoraModules && lib ? G.__lumoraModules[lib] : null;
    if (loaded) return loaded;
    throw new Error("Lumora plugins: the module '" + name + "' is not available");
  };

  // ── What Nuvio-format scrapers read about themselves ─────────────────────────────────────────
  G.SCRAPER_ID = H.scraperId();
  G.SCRAPER_SETTINGS = {};
  // Lumora has no TMDB key to lend: scrapers carry their own, or read TMDB_API_KEY || theirs.
  G.TMDB_API_KEY = undefined;
})();
void 0;

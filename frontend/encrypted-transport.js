// RSA-OAEP + AES-GCM global request and response envelopes.
(function () {
  const originalFetch = window.fetch.bind(window);
  const configUrl = new URL('/crypto/config', window.location.origin).href;
  const publicKeyCacheKey = 'zinventory.crypto.service-public-key.v3';
  let serverKeyPromise;

  function fromBase64(value) {
    const binary = atob(value);
    return Uint8Array.from(binary, character => character.charCodeAt(0));
  }
  function toBase64(bytes) {
    let binary = '';
    for (const byte of bytes) binary += String.fromCharCode(byte);
    return btoa(binary);
  }
  async function importServerKey(publicKeyBase64) {
    return crypto.subtle.importKey('spki', fromBase64(publicKeyBase64),
      { name: 'RSA-OAEP', hash: 'SHA-256' }, false, ['encrypt']);
  }
  async function publicKey() {
    if (!serverKeyPromise) {
      serverKeyPromise = (async () => {
        let cachedKey = null;
        try { cachedKey = localStorage.getItem(publicKeyCacheKey); } catch { /* Storage may be disabled. */ }
        if (cachedKey) {
          try { return await importServerKey(cachedKey); }
          catch {
            try { localStorage.removeItem(publicKeyCacheKey); } catch { /* Ignore cache cleanup errors. */ }
          }
        }

        const response = await originalFetch(configUrl, { cache: 'no-store' });
        const config = await response.json();
        if (!response.ok || !config.publicKeyBase64) throw new Error('No se pudo cargar la llave pública.');
        const importedKey = await importServerKey(config.publicKeyBase64);
        try { localStorage.setItem(publicKeyCacheKey, config.publicKeyBase64); }
        catch { /* Continue with the in-memory key. */ }
        return importedKey;
      })().catch(error => { serverKeyPromise = null; throw error; });
    }
    return serverKeyPromise;
  }
  async function encryptForServer(value) {
    const aesKey = await crypto.subtle.generateKey({ name: 'AES-GCM', length: 256 }, true, ['encrypt']);
    const rawKey = await crypto.subtle.exportKey('raw', aesKey);
    const iv = crypto.getRandomValues(new Uint8Array(12));
    const wrappedKey = new Uint8Array(await crypto.subtle.encrypt({ name: 'RSA-OAEP' }, await publicKey(), rawKey));
    const context = new TextEncoder().encode('GLOB');
    const keyId = new TextEncoder().encode('RSA1');
    const header = new Uint8Array(5 + context.length + keyId.length + wrappedKey.length);
    let offset = 0;
    header[offset++] = 4;
    header[offset++] = context.length; header.set(context, offset); offset += context.length;
    header[offset++] = keyId.length; header.set(keyId, offset); offset += keyId.length;
    header[offset++] = (wrappedKey.length >>> 8) & 255; header[offset++] = wrappedKey.length & 255;
    header.set(wrappedKey, offset);
    const ciphertext = await crypto.subtle.encrypt({ name: 'AES-GCM', iv, tagLength: 128, additionalData: header }, aesKey,
      new TextEncoder().encode(JSON.stringify(value)));
    const packed = new Uint8Array(header.length + iv.length + ciphertext.byteLength);
    packed.set(header); packed.set(iv, header.length); packed.set(new Uint8Array(ciphertext), header.length + iv.length);
    return toBase64(packed);
  }
  function isStaticOrConfig(url) {
    return url.href === configUrl || /\.(html|css|js|svg|ico|png|jpe?g|woff2?)$/i.test(url.pathname);
  }

  window.fetch = async function encryptedFetch(input, options = {}) {
    const inputUrl = input instanceof Request ? input.url : input;
    const url = new URL(inputUrl, window.location.href);
    if (url.origin !== window.location.origin || isStaticOrConfig(url)) return originalFetch(input, options);

    const headers = new Headers(input instanceof Request ? input.headers : undefined);
    new Headers(options.headers).forEach((value, name) => headers.set(name, value));
    const method = (options.method || (input instanceof Request ? input.method : 'GET')).toUpperCase();
    const requestOptions = {
      ...options, method, headers,
      credentials: options.credentials || (input instanceof Request ? input.credentials : undefined),
      cache: options.cache || (input instanceof Request ? input.cache : undefined),
      mode: options.mode || (input instanceof Request ? input.mode : undefined),
      redirect: options.redirect || (input instanceof Request ? input.redirect : undefined),
      referrer: options.referrer || (input instanceof Request ? input.referrer : undefined),
      integrity: options.integrity || (input instanceof Request ? input.integrity : undefined),
      keepalive: options.keepalive ?? (input instanceof Request ? input.keepalive : undefined),
      signal: options.signal || (input instanceof Request ? input.signal : undefined),
    };
    const body = Object.prototype.hasOwnProperty.call(options, 'body') ? options.body
      : input instanceof Request ? await input.clone().text() : undefined;
    headers.set('X-Encrypted-Transport', 'AES-256-GCM-V4');

    const authorization = headers.get('Authorization');
    if (authorization) {
      const envelope = await encryptForServer({ authorization });
      headers.set('X-Encrypted-Authorization', envelope);
      headers.delete('Authorization');
    }
    if (url.search && method === 'GET') {
      const query = {};
      url.searchParams.forEach((value, name) => {
        if (Object.prototype.hasOwnProperty.call(query, name)) {
          query[name] = Array.isArray(query[name]) ? [...query[name], value] : [query[name], value];
        } else query[name] = value;
      });
      const envelope = await encryptForServer(query);
      headers.set('X-Encrypted-Query', envelope);
      url.search = '';
    }
    if (body && typeof body === 'string' && (headers.get('Content-Type') || '').includes('application/json')) {
      headers.set('X-Encrypted-Payload', 'AES-256-GCM-V4');
      requestOptions.body = JSON.stringify({ data: await encryptForServer(JSON.parse(body)) });
    } else if (body !== undefined) requestOptions.body = body;

    const response = await originalFetch(url.href, requestOptions);
    const responseMode = response.headers.get('X-Encrypted-Response');
    if (responseMode !== 'AES-256-GCM-GLOBAL') return response;
    const encryptedResponse = await response.json();
    let envelope;
    if (responseMode === 'AES-256-GCM-GLOBAL') {
      const decryptHeaders = { 'Content-Type': 'application/json' };
      if (authorization) decryptHeaders.Authorization = authorization;
      const clearResponse = await originalFetch(new URL('/crypto/decrypt', window.location.origin), {
        method: 'POST',
        headers: decryptHeaders,
        body: JSON.stringify({ data: encryptedResponse.data }),
        credentials: 'same-origin',
      });
      if (clearResponse.status === 401 || clearResponse.status === 403) {
        const authError = JSON.stringify({ ok: false, error: 'La sesión venció o no tienes permiso para esta operación.' });
        return new Response(authError, { status: clearResponse.status, headers: { 'Content-Type': 'application/json' } });
      }
      if (!clearResponse.ok) throw new Error('No se pudo descifrar la respuesta global.');
      envelope = (await clearResponse.json()).data;
    }
    const responseHeaders = new Headers(response.headers);
    responseHeaders.delete('X-Encrypted-Response');
    responseHeaders.delete('Content-Length');
    responseHeaders.delete('Content-Encoding');
    if (envelope.accessToken) responseHeaders.set('X-Access-Token', envelope.accessToken);
    if (envelope.contentDisposition) responseHeaders.set('Content-Disposition', envelope.contentDisposition);
    responseHeaders.set('Content-Type', envelope.contentType || 'application/json');
    const clearBody = envelope.payload && typeof envelope.payload.binaryBase64 === 'string'
      ? fromBase64(envelope.payload.binaryBase64) : JSON.stringify(envelope.payload ?? null);
    return new Response(clearBody, { status: response.status, statusText: response.statusText, headers: responseHeaders });
  };
})();






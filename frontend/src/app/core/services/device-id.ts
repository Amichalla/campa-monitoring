const KEY = 'campa.deviceId';
let cached: string | null = null;

/**
 * Persistent UUID of this device (browser / installed app). Sent as `X-Device-Id` with every API call so each
 * inspection save is recorded against the device and the device is registered to the user who saved it.
 */
export function deviceId(): string {
  if (cached) return cached;
  let id: string | null = null;
  try {
    id = localStorage.getItem(KEY);
  } catch {
    /* storage blocked */
  }
  if (!id || !/^[A-Za-z0-9-]{8,64}$/.test(id)) {
    id = newUuid();
    try {
      localStorage.setItem(KEY, id);
    } catch {
      /* storage blocked - id lives for this session only */
    }
  }
  cached = id;
  return id;
}

function newUuid(): string {
  const c: Crypto | undefined = typeof crypto !== 'undefined' ? crypto : undefined;
  // randomUUID is only available in secure contexts (HTTPS / localhost); phones on plain LAN HTTP need the fallback.
  if (c && typeof c.randomUUID === 'function') return c.randomUUID();
  const b = new Uint8Array(16);
  if (c?.getRandomValues) c.getRandomValues(b);
  else for (let i = 0; i < 16; i++) b[i] = Math.floor(Math.random() * 256);
  b[6] = (b[6] & 0x0f) | 0x40;
  b[8] = (b[8] & 0x3f) | 0x80;
  const h = Array.from(b, (x) => x.toString(16).padStart(2, '0')).join('');
  return `${h.slice(0, 8)}-${h.slice(8, 12)}-${h.slice(12, 16)}-${h.slice(16, 20)}-${h.slice(20)}`;
}

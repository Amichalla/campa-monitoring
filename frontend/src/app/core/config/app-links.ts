import { environment } from '../../../environments/environment';

/**
 * Links to the separate CAMPA Chronicle portal: environment.chronicleUrl, else <meta name="chronicle-url"> in
 * index.html, else this host on port 4300 (dev; also works from a phone via the laptop's LAN IP).
 */
export const CHRONICLE_URL: string =
  environment.chronicleUrl ||
  (typeof document !== 'undefined' && document.querySelector<HTMLMetaElement>('meta[name="chronicle-url"]')?.content) ||
  (typeof location !== 'undefined' ? `${location.protocol}//${location.hostname}:4300` : 'http://localhost:4300');

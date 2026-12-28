/**
 * Development settings (`ng serve`, `npm run build:dev`).
 * Replaced by environment.prod.ts in the production build (angular.json -> fileReplacements).
 */
export const environment = {
  production: false,
  /** Backend base URL. Empty = same origin; `ng serve` proxies /api to http://localhost:8080 (proxy.conf.json). */
  apiUrl: 'http://192.168.32.68:8080/campa-tpme/',
  /** CAMPA Chronicle portal. Empty = this host on port 4300 (also works from a phone on the LAN). */
  chronicleUrl: '',
};


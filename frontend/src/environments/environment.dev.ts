/**
 * Production settings (`npm run build:prod`). Edit these before building for a server.
 */
export const environment = {
  development: true,
  /**
   * Backend base URL (no trailing slash). The app calls `${apiUrl}/api/...`.
   * - ''                               : backend on the same site, /api reverse-proxied (Nginx / Apache) or WAR deployed as ROOT
   * - '/campa-tpme'                    : WAR deployed as campa-tpme.war on the same host as the frontend
   * - 'https://api.example.gov.in/...' : backend on another host (add this site to CORS_ORIGINS on the backend)
   */
  apiUrl: 'http://192.168.32.68:8080/campa-tpme/',
  /** CAMPA Chronicle portal URL, e.g. 'https://campa.example.gov.in'. Empty = this host on port 4300. */
  chronicleUrl: '',
};

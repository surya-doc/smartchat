/**
 * Used by `ng serve`. `apiUrl` is empty on purpose: the dev server forwards /api and /ws to
 * the backend on port 8080 (see proxy.conf.json), so the browser only ever talks to :4200.
 */
export const environment = {
  production: false,
  apiUrl: '',
};

import { environment } from '../../../environments/environment';

/**
 * Where the backend lives. In development `apiUrl` is empty: the dev server proxies /api and /ws
 * to Spring Boot (proxy.conf.json), so the app and the API share one origin. In production it is
 * the API's full URL.
 */
export function apiUrl(path: string): string {
  return `${environment.apiUrl}${path}`;
}

/** True for requests to our own API, the only ones that may carry the JWT. */
export function isApiRequest(url: string): boolean {
  return environment.apiUrl ? url.startsWith(`${environment.apiUrl}/`) : url.startsWith('/api/');
}

/** STOMP endpoint: the raw WebSocket transport of the backend's SockJS endpoint. */
export function websocketUrl(
  location: Pick<Location, 'protocol' | 'host'> = window.location,
): string {
  if (environment.apiUrl) {
    return `${environment.apiUrl.replace(/^http/, 'ws')}/ws/websocket`;
  }
  const scheme = location.protocol === 'https:' ? 'wss' : 'ws';
  return `${scheme}://${location.host}/ws/websocket`;
}

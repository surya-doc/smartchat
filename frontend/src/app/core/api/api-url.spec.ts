import { isApiRequest, websocketUrl } from './api-url';

// Unit tests run with the development environment, where apiUrl is '' (same origin + dev proxy).
describe('api-url', () => {
  it('treats only /api/ paths as API calls', () => {
    expect(isApiRequest('/api/rooms')).toBe(true);
    expect(isApiRequest('https://example.com/api/rooms')).toBe(false);
    expect(isApiRequest('/assets/logo.svg')).toBe(false);
  });

  it('builds the WebSocket URL from the page address', () => {
    expect(websocketUrl({ protocol: 'http:', host: 'localhost:4200' })).toBe(
      'ws://localhost:4200/ws/websocket',
    );
    expect(websocketUrl({ protocol: 'https:', host: 'chat.example.com' })).toBe(
      'wss://chat.example.com/ws/websocket',
    );
  });
});

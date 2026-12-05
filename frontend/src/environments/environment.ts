/**
 * Production settings. `apiUrl` must point at the deployed Spring Boot API
 * (the same origin must be listed in the backend's CORS_ALLOWED_ORIGINS).
 */
export const environment = {
  production: true,
  apiUrl: 'http://localhost:8080',
};

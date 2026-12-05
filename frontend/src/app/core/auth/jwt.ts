/**
 * Reads the expiry ("exp", seconds since epoch) from a JWT without verifying it.
 * Verification is the server's job; the client only needs to know when to log out.
 * Returns 0 if the token can't be read, which callers treat as already expired.
 */
export function jwtExpiryMs(token: string): number {
  try {
    const payload = token.split('.')[1];
    const base64 = payload.replace(/-/g, '+').replace(/_/g, '/');
    const json = JSON.parse(
      atob(base64.padEnd(base64.length + ((4 - (base64.length % 4)) % 4), '=')),
    );
    return typeof json.exp === 'number' ? json.exp * 1000 : 0;
  } catch {
    return 0;
  }
}

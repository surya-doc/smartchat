/** Builds an unsigned JWT with the given expiry, enough for client-side code that only reads "exp". */
export function fakeJwt(expiresAt: number): string {
  const encode = (value: object) =>
    btoa(JSON.stringify(value)).replace(/=+$/, '').replace(/\+/g, '-').replace(/\//g, '_');
  return `${encode({ alg: 'HS256' })}.${encode({ sub: 'alice@example.com', exp: Math.floor(expiresAt / 1000) })}.signature`;
}

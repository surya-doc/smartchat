import { fakeJwt } from '../../../testing/jwt';
import { jwtExpiryMs } from './jwt';

describe('jwtExpiryMs', () => {
  it('reads the exp claim as epoch millis', () => {
    const expiresAt = Date.UTC(2030, 0, 1);
    expect(jwtExpiryMs(fakeJwt(expiresAt))).toBe(expiresAt);
  });

  it('returns 0 for something that is not a JWT', () => {
    expect(jwtExpiryMs('not-a-token')).toBe(0);
  });
});

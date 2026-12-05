import { safeReturnUrl } from './return-url';

describe('safeReturnUrl', () => {
  it('follows in-app paths', () => {
    expect(safeReturnUrl('/rooms/7')).toBe('/rooms/7');
  });

  it.each([undefined, null, '', 'https://evil.com', '//evil.com/path'])(
    'falls back to /rooms for %s',
    (value) => {
      expect(safeReturnUrl(value)).toBe('/rooms');
    },
  );
});

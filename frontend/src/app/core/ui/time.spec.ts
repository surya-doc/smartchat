import { timeAgo } from './time';

describe('timeAgo', () => {
  const now = new Date('2026-12-05T18:00:00');

  it.each([
    ['2026-12-05T17:59:40', 'just now'],
    ['2026-12-05T17:55:00', '5 min ago'],
    ['2026-12-05T15:00:00', '3 h ago'],
    ['2026-12-04T17:00:00', 'yesterday'],
    ['2026-12-01T18:00:00', '4 days ago'],
  ])('%s -> %s', (value, expected) => {
    expect(timeAgo(value, now)).toBe(expected);
  });
});

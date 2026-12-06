import { highlightParts } from './search-dialog';

describe('highlightParts', () => {
  it('marks every match, ignoring case', () => {
    expect(highlightParts('Kafka and kafka', 'KAFKA')).toEqual([
      { text: 'Kafka', match: true },
      { text: ' and ', match: false },
      { text: 'kafka', match: true },
    ]);
  });

  it('treats regex characters in the search as plain text', () => {
    expect(highlightParts('cost: $5 (approx)', '(approx)')).toEqual([
      { text: 'cost: $5 ', match: false },
      { text: '(approx)', match: true },
    ]);
  });
});

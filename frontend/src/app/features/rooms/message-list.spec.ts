import { ChatMessage } from '../../core/api/models';
import {
  mergeMessages,
  previewText,
  toMessageItems,
  typingLabel,
  upsertMessage,
} from './message-list';

function message(id: number, sender: string, sentAt: string): ChatMessage {
  return {
    id,
    content: `message ${id}`,
    roomId: 1,
    senderUsername: sender,
    senderType: 'USER',
    sentAt,
    isEdited: false,
    isDeleted: false,
    replyToId: null,
    replyToContent: null,
    replyToSenderUsername: null,
    reactions: null,
  };
}

describe('toMessageItems', () => {
  const now = new Date('2026-11-30T18:00:00');

  it('groups quick messages from the same sender under one header', () => {
    const items = toMessageItems(
      [
        message(1, 'alice', '2026-11-30T10:00:00'),
        message(2, 'alice', '2026-11-30T10:02:00'),
        message(3, 'bob', '2026-11-30T10:03:00'),
        message(4, 'bob', '2026-11-30T10:30:00'),
      ],
      now,
    );
    expect(items.map((item) => item.showHeader)).toEqual([true, false, true, true]);
  });

  it('labels the first message of each day', () => {
    const items = toMessageItems(
      [
        message(1, 'alice', '2026-11-29T23:59:00'),
        message(2, 'alice', '2026-11-30T00:01:00'),
        message(3, 'alice', '2026-11-30T00:02:00'),
      ],
      now,
    );
    expect(items.map((item) => item.dayLabel)).toEqual(['Yesterday', 'Today', null]);
    // A new day always starts a new group, even from the same person a minute later.
    expect(items[1].showHeader).toBe(true);
  });
});

describe('upsertMessage', () => {
  const base = [
    message(1, 'alice', '2026-11-30T10:00:00'),
    message(2, 'bob', '2026-11-30T10:01:00'),
  ];

  it('appends a new message', () => {
    expect(
      upsertMessage(base, message(3, 'alice', '2026-11-30T10:02:00')).map((m) => m.id),
    ).toEqual([1, 2, 3]);
  });

  it('replaces an edited message in place', () => {
    const edited = { ...base[0], content: 'edited', isEdited: true };
    const result = upsertMessage(base, edited);
    expect(result.map((m) => m.id)).toEqual([1, 2]);
    expect(result[0].content).toBe('edited');
  });

  it('keeps id order when a message arrives late', () => {
    const live = [message(3, 'alice', '2026-11-30T10:02:00')];
    expect(mergeMessages(live, base).map((m) => m.id)).toEqual([1, 2, 3]);
  });
});

describe('typingLabel', () => {
  it.each([
    [[], null],
    [['alice'], 'alice is typing…'],
    [['alice', 'bob'], 'alice and bob are typing…'],
    [['alice', 'bob', 'carol'], 'Several people are typing…'],
  ])('%j -> %s', (names, expected) => {
    expect(typingLabel(names)).toBe(expected);
  });
});

describe('previewText', () => {
  const base = {
    id: 1,
    content: 'hello',
    roomId: 1,
    senderUsername: 'alice',
    senderType: 'USER',
    sentAt: '2026-12-06T10:00:00',
    isEdited: false,
    isDeleted: false,
    replyToId: null,
    replyToContent: null,
    replyToSenderUsername: null,
    reactions: null,
  };

  it('quotes the text, or the file name when there is no text', () => {
    expect(previewText(base)).toBe('hello');
    expect(
      previewText({
        ...base,
        content: '',
        attachment: {
          id: 9,
          name: 'plan.pdf',
          contentType: 'application/pdf',
          size: 10,
          url: '/api/files/9',
          image: false,
          width: null,
          height: null,
        },
      }),
    ).toBe('📎 plan.pdf');
  });
});

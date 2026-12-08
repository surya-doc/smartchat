import { TestBed } from '@angular/core/testing';
import { of } from 'rxjs';
import { DmApi } from '../../core/api/dm-api';
import { Conversation, DirectMessage } from '../../core/api/models';
import { AuthService } from '../../core/auth/auth.service';
import { RealtimeService } from '../../core/realtime/realtime.service';
import { FakeRealtime } from '../../../testing/fake-realtime';
import { DmStore } from './dm-store';

function dm(
  id: number,
  from: [number, string],
  to: [number, string],
  content = 'hi',
): DirectMessage {
  return {
    id,
    senderId: from[0],
    senderUsername: from[1],
    receiverId: to[0],
    receiverUsername: to[1],
    content,
    isRead: false,
    sentAt: '2026-12-05T18:00:00',
    isEdited: false,
    isDeleted: false,
    replyToId: null,
    replyToContent: null,
    replyToSenderUsername: null,
    reactions: {},
  };
}

describe('DmStore', () => {
  const ME: [number, string] = [1, 'me'];
  const BOB: [number, string] = [2, 'bob'];
  const CAROL: [number, string] = [3, 'carol'];

  function setup() {
    const realtime = new FakeRealtime();
    const conversations: Conversation[] = [
      {
        userId: 2,
        username: 'bob',
        lastMessageId: 5,
        lastMessage: 'yo',
        lastSentAt: '2026-12-05T17:00:00',
        lastFromMe: false,
        unreadCount: 1,
      },
    ];
    const api = {
      conversations: vi.fn(() => of(conversations)),
      markRead: vi.fn(() => of(undefined)),
    };
    TestBed.configureTestingModule({
      providers: [
        DmStore,
        { provide: RealtimeService, useValue: realtime },
        { provide: DmApi, useValue: api },
        { provide: AuthService, useValue: { session: () => ({ username: 'me' }) } },
      ],
    });
    return { store: TestBed.inject(DmStore), realtime, api };
  }

  afterEach(() => vi.useRealTimers());

  it('counts a new DM from someone and moves them to the top', () => {
    const { store, realtime } = setup();
    realtime.push('/user/queue/dm', dm(10, CAROL, ME, 'hello'));
    expect(store.conversations().map((c) => c.username)).toEqual(['carol', 'bob']);
    expect(store.unreadFor(3)).toBe(1);
    expect(store.totalUnread()).toBe(2);
  });

  it('does not count messages I sent (from another tab)', () => {
    const { store, realtime } = setup();
    realtime.push('/user/queue/dm', dm(11, ME, BOB, 'reply'));
    expect(store.unreadFor(2)).toBe(0);
    expect(store.conversations()[0].lastFromMe).toBe(true);
  });

  it('keeps the open conversation read and tells the server', () => {
    vi.useFakeTimers();
    const { store, realtime, api } = setup();
    store.open(2);
    expect(api.markRead).toHaveBeenCalledWith(2);
    realtime.push('/user/queue/dm', dm(12, BOB, ME, 'are you there?'));
    expect(store.unreadFor(2)).toBe(0);
    vi.advanceTimersByTime(1000);
    expect(api.markRead).toHaveBeenCalledTimes(2);
  });

  it('keeps a conversation open until every view showing it has closed', () => {
    const { store, realtime } = setup();
    store.open(2); // e.g. the floating SmartBot chat
    store.open(2); // and the same conversation as a page
    store.close(2);
    realtime.push('/user/queue/dm', dm(14, BOB, ME, 'still here?'));
    expect(store.unreadFor(2)).toBe(0);

    store.close(2);
    realtime.push('/user/queue/dm', dm(15, BOB, ME, 'hello?'));
    expect(store.unreadFor(2)).toBe(1);
  });

  it('passes every DM on to the open page', () => {
    const { store, realtime } = setup();
    const seen: number[] = [];
    store.incoming.subscribe((message) => seen.push(message.id));
    realtime.push('/user/queue/dm', dm(13, BOB, ME));
    expect(seen).toEqual([13]);
  });

  it('updates the preview when the latest message is edited, without counting it as unread', () => {
    const { store, realtime } = setup();
    const updates: number[] = [];
    store.updates.subscribe((message) => updates.push(message.id));
    realtime.push('/user/queue/dm-updates', { ...dm(5, BOB, ME, 'yo!'), isEdited: true });
    realtime.push('/user/queue/dm-updates', dm(4, BOB, ME, 'older message'));
    expect(store.conversations()[0].lastMessage).toBe('yo!');
    expect(store.unreadFor(2)).toBe(1);
    expect(updates).toEqual([5, 4]);
  });
});

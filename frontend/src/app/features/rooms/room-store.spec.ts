import { TestBed } from '@angular/core/testing';
import { of } from 'rxjs';
import { RoomsApi } from '../../core/api/rooms-api';
import { Room } from '../../core/api/models';
import { RealtimeService } from '../../core/realtime/realtime.service';
import { FakeRealtime } from '../../../testing/fake-realtime';
import { RoomStore } from './room-store';

describe('RoomStore', () => {
  const rooms: Room[] = [
    { id: 1, name: 'general', description: null, type: 'PUBLIC', createdBy: 'smartbot' },
    { id: 2, name: 'spring-boot', description: null, type: 'PUBLIC', createdBy: 'alice' },
  ];

  function setup() {
    const realtime = new FakeRealtime();
    const api = {
      myRooms: vi.fn(() => of(rooms)),
      unreadCounts: vi.fn(() => of({ '2': 1 })),
      markRead: vi.fn(() => of(undefined)),
    };
    TestBed.configureTestingModule({
      providers: [
        RoomStore,
        { provide: RealtimeService, useValue: realtime },
        { provide: RoomsApi, useValue: api },
      ],
    });
    return { store: TestBed.inject(RoomStore), realtime, api };
  }

  afterEach(() => vi.useRealTimers());

  it('loads rooms and unread counts', () => {
    const { store } = setup();
    expect(store.rooms().map((room) => room.name)).toEqual(['general', 'spring-boot']);
    expect(store.unreadFor(2)).toBe(1);
  });

  it('shows a pushed count for a room the user is not looking at', () => {
    const { store, realtime } = setup();
    realtime.push('/user/queue/unread', { roomId: 1, count: 4 });
    expect(store.unreadFor(1)).toBe(4);
  });

  it('keeps the open room at zero and tells the server it was read', () => {
    vi.useFakeTimers();
    const { store, realtime, api } = setup();
    store.setActiveRoom(1);
    expect(api.markRead).toHaveBeenCalledWith(1);

    realtime.push('/user/queue/unread', { roomId: 1, count: 2 });
    realtime.push('/user/queue/unread', { roomId: 1, count: 3 });
    expect(store.unreadFor(1)).toBe(0);

    vi.advanceTimersByTime(1000);
    // A burst of messages is acknowledged with one request.
    expect(api.markRead).toHaveBeenCalledTimes(2);
  });

  it('marks the room you leave as read, so its badge does not come back', () => {
    const { store, realtime, api } = setup();
    store.setActiveRoom(2);
    realtime.push('/user/queue/unread', { roomId: 2, count: 1 });
    store.setActiveRoom(null);
    expect(api.markRead).toHaveBeenLastCalledWith(2);
  });

  it('reloads the room list when a count arrives for an unknown room', () => {
    const { realtime, api } = setup();
    realtime.push('/user/queue/unread', { roomId: 99, count: 1 });
    expect(api.myRooms).toHaveBeenCalledTimes(2);
  });

  it('reloads the real counts after reconnecting', () => {
    const { realtime, api } = setup();
    realtime.reconnect();
    expect(api.unreadCounts).toHaveBeenCalledTimes(2);
  });
});

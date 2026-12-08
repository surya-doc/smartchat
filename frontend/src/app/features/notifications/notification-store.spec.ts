import { signal } from '@angular/core';
import { TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';
import { of } from 'rxjs';
import { NotificationsApi } from '../../core/api/notifications-api';
import { AppNotification } from '../../core/api/models';
import { RealtimeService } from '../../core/realtime/realtime.service';
import { Notifier } from '../../core/ui/notifier';
import { FakeRealtime } from '../../../testing/fake-realtime';
import { DmStore } from '../dm/dm-store';
import { RoomStore } from '../rooms/room-store';
import { NotificationStore, notificationLink } from './notification-store';

function notification(id: number, type: AppNotification['type'], isRead = false): AppNotification {
  return {
    id,
    type,
    message: `notification ${id}`,
    referenceId: 7,
    isRead,
    createdAt: '2026-12-05T18:00:00',
  };
}

describe('NotificationStore', () => {
  function setup() {
    const realtime = new FakeRealtime();
    const api = {
      recent: vi.fn(() =>
        of([notification(2, 'DIRECT_MESSAGE'), notification(1, 'JOIN_REJECTED', true)]),
      ),
      markRead: vi.fn(() => of(undefined)),
      markAllRead: vi.fn(() => of(undefined)),
    };
    const rooms = { load: vi.fn() };
    const notifier = { info: vi.fn() };
    const open = signal<number | null>(null);
    const dms = { open, isOpen: (id: number | null) => id !== null && open() === id };
    TestBed.configureTestingModule({
      providers: [
        provideRouter([]),
        NotificationStore,
        { provide: RealtimeService, useValue: realtime },
        { provide: NotificationsApi, useValue: api },
        { provide: RoomStore, useValue: rooms },
        { provide: Notifier, useValue: notifier },
        { provide: DmStore, useValue: dms },
      ],
    });
    return { store: TestBed.inject(NotificationStore), realtime, api, rooms, notifier, dms };
  }

  it('loads recent notifications and counts the unread ones', () => {
    const { store } = setup();
    expect(store.items().length).toBe(2);
    expect(store.unreadCount()).toBe(1);
  });

  it('puts a pushed notification on top and shows it', () => {
    const { store, realtime, notifier } = setup();
    realtime.push('/user/queue/notifications', notification(3, 'JOIN_REQUEST'));
    expect(store.items()[0].id).toBe(3);
    expect(store.unreadCount()).toBe(2);
    expect(notifier.info).toHaveBeenCalledWith(
      'notification 3',
      expect.objectContaining({ label: 'Open' }),
    );
  });

  it('refreshes the sidebar when a join request is approved', () => {
    const { realtime, rooms } = setup();
    realtime.push('/user/queue/notifications', notification(4, 'JOIN_APPROVED'));
    expect(rooms.load).toHaveBeenCalled();
  });

  it('marks everything read', () => {
    const { store, api } = setup();
    store.markAllRead();
    expect(store.unreadCount()).toBe(0);
    expect(api.markAllRead).toHaveBeenCalled();
  });

  it('stays quiet about a DM from the person whose conversation is open', () => {
    const { store, realtime, notifier, api, dms } = setup();
    dms.open.set(7);
    realtime.push('/user/queue/notifications', notification(5, 'DIRECT_MESSAGE'));
    expect(notifier.info).not.toHaveBeenCalled();
    expect(api.markRead).toHaveBeenCalledWith(5);
    expect(store.items()[0].isRead).toBe(true);
  });

  it('links notifications to where they happened', () => {
    expect(notificationLink(notification(1, 'JOIN_REQUEST'))).toEqual(['/rooms', 7]);
    expect(notificationLink(notification(1, 'DIRECT_MESSAGE'))).toEqual(['/dm', 7]);
    expect(notificationLink(notification(1, 'JOIN_REJECTED'))).toBeNull();
  });
});

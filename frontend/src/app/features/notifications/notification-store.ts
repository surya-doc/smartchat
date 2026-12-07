import { DestroyRef, Injectable, computed, inject, signal } from '@angular/core';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { Router } from '@angular/router';
import { Subject } from 'rxjs';
import { NotificationsApi } from '../../core/api/notifications-api';
import { AppNotification } from '../../core/api/models';
import { RealtimeService } from '../../core/realtime/realtime.service';
import { Notifier } from '../../core/ui/notifier';
import { DmStore } from '../dm/dm-store';
import { RoomStore } from '../rooms/room-store';

/** Where clicking a notification takes the user, or null if it has nowhere to go (yet). */
export function notificationLink(notification: AppNotification): unknown[] | null {
  if (!notification.referenceId) {
    return null;
  }
  switch (notification.type) {
    case 'JOIN_REQUEST':
    case 'JOIN_APPROVED':
      return ['/rooms', notification.referenceId];
    case 'DIRECT_MESSAGE':
      return ['/dm', notification.referenceId]; // referenceId is the sender's user id
    case 'PAYMENT_SUCCEEDED':
      return ['/billing']; // referenceId is the payment id
    default:
      return null;
  }
}

/**
 * The bell's data: recent notifications from the API, new ones pushed on /user/queue/notifications.
 * Provided by the Shell (one per login).
 */
@Injectable()
export class NotificationStore {
  private readonly api = inject(NotificationsApi);
  private readonly notifier = inject(Notifier);
  private readonly router = inject(Router);
  private readonly rooms = inject(RoomStore);
  private readonly dms = inject(DmStore);

  private readonly _items = signal<AppNotification[]>([]);
  private readonly _incoming = new Subject<AppNotification>();
  readonly items = this._items.asReadonly();
  /** New notifications as they arrive, for pages that react to them (e.g. a room's join requests). */
  readonly incoming = this._incoming.asObservable();
  readonly unreadCount = computed(() => this._items().filter((item) => !item.isRead).length);

  constructor() {
    const realtime = inject(RealtimeService);
    this.load();
    realtime
      .watch<AppNotification>('/user/queue/notifications')
      .pipe(takeUntilDestroyed())
      .subscribe((notification) => this.receive(notification));
    realtime.reconnected.pipe(takeUntilDestroyed()).subscribe(() => this.load());
    inject(DestroyRef).onDestroy(() => this._incoming.complete());
  }

  receive(notification: AppNotification): void {
    this._items.update((items) => [
      notification,
      ...items.filter((item) => item.id !== notification.id),
    ]);
    this._incoming.next(notification);
    if (notification.type === 'JOIN_APPROVED') {
      // The user is now a member: show the room in the sidebar straight away.
      this.rooms.load({ quiet: true });
    }
    if (
      notification.type === 'DIRECT_MESSAGE' &&
      notification.referenceId === this.dms.activeUserId()
    ) {
      // The user is already looking at that conversation: nothing to announce.
      this.markRead(notification);
      return;
    }
    const link = notificationLink(notification);
    this.notifier.info(
      notification.message,
      link ? { label: 'Open', run: () => this.open(notification) } : undefined,
    );
  }

  open(notification: AppNotification): void {
    this.markRead(notification);
    const link = notificationLink(notification);
    if (link) {
      void this.router.navigate(link);
    }
  }

  markRead(notification: AppNotification): void {
    if (notification.isRead) {
      return;
    }
    this._items.update((items) =>
      items.map((item) => (item.id === notification.id ? { ...item, isRead: true } : item)),
    );
    this.api.markRead(notification.id).subscribe({ error: () => undefined });
  }

  markAllRead(): void {
    if (this.unreadCount() === 0) {
      return;
    }
    this._items.update((items) => items.map((item) => ({ ...item, isRead: true })));
    this.api.markAllRead().subscribe({ error: () => this.load() });
  }

  private load(): void {
    this.api.recent().subscribe((items) => this._items.set(items));
  }
}

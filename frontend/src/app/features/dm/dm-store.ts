import { DestroyRef, Injectable, computed, inject, signal } from '@angular/core';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { Subject } from 'rxjs';
import { DmApi } from '../../core/api/dm-api';
import { Conversation, DirectMessage } from '../../core/api/models';
import { AuthService } from '../../core/auth/auth.service';
import { RealtimeService } from '../../core/realtime/realtime.service';

/**
 * The user's direct-message conversations with unread counts, kept live from /user/queue/dm
 * (new messages) and /user/queue/dm-updates (edits, deletes, reactions).
 * Provided by the Shell (one per login). The open conversation is kept read, like rooms.
 */
@Injectable()
export class DmStore {
  private readonly api = inject(DmApi);
  private readonly auth = inject(AuthService);

  private readonly _conversations = signal<Conversation[]>([]);
  private readonly _activeUserId = signal<number | null>(null);
  private readonly _incoming = new Subject<DirectMessage>();
  private readonly _updates = new Subject<DirectMessage>();
  private markReadTimer?: ReturnType<typeof setTimeout>;

  /** Most recent first. */
  readonly conversations = this._conversations.asReadonly();
  readonly activeUserId = this._activeUserId.asReadonly();
  /** Every DM this user sends or receives, as it happens (including ones sent from their other tabs). */
  readonly incoming = this._incoming.asObservable();
  /** Changes to existing messages (edited, deleted, reacted to). Never counted as unread. */
  readonly updates = this._updates.asObservable();
  readonly totalUnread = computed(() =>
    this._conversations().reduce(
      (sum, c) => (c.userId === this._activeUserId() ? sum : sum + c.unreadCount),
      0,
    ),
  );

  constructor() {
    const realtime = inject(RealtimeService);
    this.load();
    realtime
      .watch<DirectMessage>('/user/queue/dm')
      .pipe(takeUntilDestroyed())
      .subscribe((message) => this.receive(message));
    realtime
      .watch<DirectMessage>('/user/queue/dm-updates')
      .pipe(takeUntilDestroyed())
      .subscribe((message) => this.receiveUpdate(message));
    realtime.reconnected.pipe(takeUntilDestroyed()).subscribe(() => this.load());
    inject(DestroyRef).onDestroy(() => {
      clearTimeout(this.markReadTimer);
      this._incoming.complete();
      this._updates.complete();
    });
  }

  load(): void {
    this.api.conversations().subscribe((conversations) => this._conversations.set(conversations));
  }

  unreadFor(userId: number): number {
    if (userId === this._activeUserId()) {
      return 0;
    }
    return this._conversations().find((c) => c.userId === userId)?.unreadCount ?? 0;
  }

  /** A DM pushed by the server: move that conversation to the top and update its count. */
  receive(message: DirectMessage): void {
    const fromMe = message.senderUsername === this.auth.session()?.username;
    const otherId = fromMe ? message.receiverId : message.senderId;
    const otherName = fromMe ? message.receiverUsername : message.senderUsername;
    const isOpen = otherId === this._activeUserId();

    this._conversations.update((conversations) => {
      const existing = conversations.find((c) => c.userId === otherId);
      const updated: Conversation = {
        userId: otherId,
        username: otherName,
        avatarUrl: existing?.avatarUrl ?? (fromMe ? null : message.senderAvatarUrl),
        bot: existing?.bot ?? (!fromMe && !!message.senderBot),
        lastMessageId: message.id,
        lastMessage: message.content,
        lastSentAt: message.sentAt,
        lastFromMe: fromMe,
        // Replying means you've read it; an open conversation is read as it arrives.
        unreadCount: fromMe || isOpen ? 0 : (existing?.unreadCount ?? 0) + 1,
      };
      return [updated, ...conversations.filter((c) => c.userId !== otherId)];
    });
    if (isOpen && !fromMe) {
      this.scheduleMarkRead(otherId);
    }
    this._incoming.next(message);
  }

  /** An edited or deleted message: refresh the preview if it's the latest in its conversation. */
  receiveUpdate(message: DirectMessage): void {
    this._conversations.update((conversations) =>
      conversations.map((c) =>
        c.lastMessageId === message.id ? { ...c, lastMessage: message.content } : c,
      ),
    );
    this._updates.next(message);
  }

  /** Called when a conversation opens (userId) or closes (null). */
  setActive(userId: number | null): void {
    this._activeUserId.set(userId);
    if (userId !== null) {
      this.markRead(userId);
    }
  }

  private scheduleMarkRead(userId: number): void {
    clearTimeout(this.markReadTimer);
    this.markReadTimer = setTimeout(() => {
      if (this._activeUserId() === userId) {
        this.markRead(userId);
      }
    }, 1000);
  }

  private markRead(userId: number): void {
    this._conversations.update((conversations) =>
      conversations.map((c) => (c.userId === userId ? { ...c, unreadCount: 0 } : c)),
    );
    this.api.markRead(userId).subscribe({ error: () => undefined });
  }
}

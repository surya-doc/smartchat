import { Clipboard } from '@angular/cdk/clipboard';
import { HttpErrorResponse } from '@angular/common/http';
import {
  Component,
  DestroyRef,
  ElementRef,
  Injector,
  afterRenderEffect,
  computed,
  inject,
  input,
  signal,
  viewChild,
} from '@angular/core';
import { takeUntilDestroyed, toObservable } from '@angular/core/rxjs-interop';
import { MatBadgeModule } from '@angular/material/badge';
import { MatButtonModule } from '@angular/material/button';
import { MatDialog } from '@angular/material/dialog';
import { MatIconModule } from '@angular/material/icon';
import { MatProgressSpinnerModule } from '@angular/material/progress-spinner';
import { MatTooltipModule } from '@angular/material/tooltip';
import { Title } from '@angular/platform-browser';
import { RouterLink } from '@angular/router';
import {
  EMPTY,
  Observable,
  Subject,
  catchError,
  concat,
  filter,
  map,
  merge,
  of,
  startWith,
  switchMap,
  tap,
} from 'rxjs';
import { MessagesApi } from '../../core/api/messages-api';
import { ChatMessage, Room, TypingEvent } from '../../core/api/models';
import { RoomsApi } from '../../core/api/rooms-api';
import { AuthService } from '../../core/auth/auth.service';
import { problemMessage } from '../../core/http/problem-detail';
import { RealtimeService } from '../../core/realtime/realtime.service';
import { avatarHue } from '../../core/ui/avatar';
import { ChatLayout } from '../../core/ui/chat-layout';
import { Notifier } from '../../core/ui/notifier';
import { ChatDetails } from '../../shared/chat-details';
import { Composer, ComposerMessage, ReplyTarget } from '../../shared/composer';
import { confirm } from '../../shared/confirm-dialog';
import { TypingIndicator } from '../../shared/typing-indicator';
import { NotificationStore } from '../notifications/notification-store';
import { PresenceStore } from '../presence/presence-store';
import { openUserProfile } from '../profile/user-profile-dialog';
import { ProfileStore } from '../profile/profile-store';
import { JoinRequestsDialog } from './join-requests-dialog';
import { MessageItemComponent } from './message/message-item';
import {
  mergeMessages,
  previewText,
  toMessageItems,
  typingLabel,
  upsertMessage,
} from './message-list';
import { RoomStore } from './room-store';
import { SearchDialog, SearchDialogData } from './search-dialog';

const PAGE_SIZE = 50; // the API returns at most 50 messages per request
const TYPING_SHOW_MS = 6000; // hide someone else's indicator if their updates stop arriving

type LoadState =
  | { status: 'loading' }
  | { status: 'ready'; room: Room }
  /** A public room the user hasn't joined: they can look it up but not read it. */
  | { status: 'not-member'; room: Room }
  /** canRequest: the room may exist but be hidden (private), so offer "Request to join". */
  | { status: 'error'; message: string; canRequest: boolean };

/** Everything that can happen in an open room, as one stream (see the constructor). */
type RoomEvent =
  | { kind: 'room'; room: Room }
  | { kind: 'not-member'; room: Room }
  | { kind: 'history'; messages: ChatMessage[] }
  | { kind: 'live'; message: ChatMessage }
  | { kind: 'typing'; event: TypingEvent }
  | { kind: 'error'; error: unknown };

@Component({
  selector: 'app-room-page',
  imports: [
    RouterLink,
    MatBadgeModule,
    MatButtonModule,
    MatIconModule,
    MatProgressSpinnerModule,
    MatTooltipModule,
    ChatDetails,
    Composer,
    MessageItemComponent,
    TypingIndicator,
  ],
  host: { class: 'chat-surface doodles' },
  templateUrl: './room-page.html',
  styleUrl: './room-page.scss',
})
export class RoomPage {
  private readonly api = inject(RoomsApi);
  private readonly messagesApi = inject(MessagesApi);
  private readonly store = inject(RoomStore);
  private readonly realtime = inject(RealtimeService);
  private readonly notifications = inject(NotificationStore);
  private readonly notifier = inject(Notifier);
  private readonly dialog = inject(MatDialog);
  private readonly injector = inject(Injector);
  /** For the upload limit shown to the composer. */
  protected readonly profile = inject(ProfileStore);
  private readonly clipboard = inject(Clipboard);
  private readonly title = inject(Title);
  private readonly auth = inject(AuthService);
  protected readonly presence = inject(PresenceStore);
  /** The room's colour, the same as in the sidebar. */
  protected readonly hue = avatarHue;
  protected readonly layout = inject(ChatLayout);

  /** The :roomId route param, bound by withComponentInputBinding(). */
  readonly roomId = input.required<string>();

  protected readonly state = signal<LoadState>({ status: 'loading' });
  protected readonly room = computed(() => {
    const state = this.state();
    return state.status === 'ready' ? state.room : null;
  });
  protected readonly isAdmin = computed(() => this.room()?.role === 'ADMIN');
  protected readonly me = computed(() => this.auth.session()?.username);

  /** Set when the room loads; the page shows it once the history has arrived too. */
  private pendingRoom: Room | null = null;
  protected readonly messages = signal<ChatMessage[]>([]);
  protected readonly items = computed(() => toMessageItems(this.messages()));
  protected readonly hasOlder = signal(false);
  protected readonly loadingOlder = signal(false);

  /** username -> when to hide their "typing…" (epoch ms). */
  private readonly typers = signal<ReadonlyMap<string, number>>(new Map());
  protected readonly typingText = computed(() => typingLabel([...this.typers().keys()]));
  private typingInRoom: number | null = null;

  protected readonly replyTo = signal<ChatMessage | null>(null);
  protected readonly replyTarget = computed<ReplyTarget | null>(() => {
    const message = this.replyTo();
    return message ? { username: message.senderUsername, content: previewText(message) } : null;
  });
  protected readonly sending = signal(false);
  protected readonly creatingInvite = signal(false);
  protected readonly pendingRequests = signal(0);
  protected readonly joining = signal(false);
  protected readonly joinMessage = signal<string | null>(null);

  private readonly composer = viewChild(Composer);
  private readonly scroller = viewChild<ElementRef<HTMLElement>>('scroller');
  /** True while the user is at (or near) the bottom, so new messages keep the view pinned. */
  private pinnedToBottom = true;
  /** After prepending older messages: keep the same message under the user's eyes. */
  private keepDistanceFromBottom: number | null = null;
  private readonly reload = new Subject<void>();

  constructor() {
    // One stream per open room. switchMap: when the user opens another room, every request and
    // WebSocket subscription of the previous room is cancelled, so nothing from it can leak in.
    toObservable(this.roomId)
      .pipe(
        map(Number),
        switchMap((roomId) =>
          this.reload.pipe(
            startWith(undefined),
            map(() => roomId),
          ),
        ),
        tap((roomId) => this.reset(roomId)),
        switchMap((roomId) => this.roomEvents(roomId)),
        takeUntilDestroyed(),
      )
      .subscribe((event) => this.handle(event));

    // A new request to join this room: refresh the admin's badge.
    this.notifications.incoming
      .pipe(
        filter((n) => n.type === 'JOIN_REQUEST' && n.referenceId === this.room()?.id),
        takeUntilDestroyed(),
      )
      .subscribe(() => this.loadPendingRequests());

    // Hide "typing…" for people whose updates stopped (closed tab, lost connection).
    const pruneTimer = setInterval(() => {
      const now = Date.now();
      if ([...this.typers().values()].some((hideAt) => hideAt <= now)) {
        this.typers.update((typers) => new Map([...typers].filter(([, hideAt]) => hideAt > now)));
      }
    }, 1000);

    // After Angular has drawn the messages: stay at the bottom, or keep the reader's place
    // when older messages were added above.
    afterRenderEffect({
      write: () => {
        this.items();
        const element = this.scroller()?.nativeElement;
        if (!element) {
          return;
        }
        if (this.keepDistanceFromBottom !== null) {
          element.scrollTop = element.scrollHeight - this.keepDistanceFromBottom;
          this.keepDistanceFromBottom = null;
        } else if (this.pinnedToBottom) {
          element.scrollTop = element.scrollHeight;
        }
      },
    });

    inject(DestroyRef).onDestroy(() => {
      clearInterval(pruneTimer);
      this.onTyping(false);
      this.store.setActiveRoom(null);
    });
  }

  /**
   * The room is fetched first: that checks membership. Only a member subscribes to the room's
   * topics (the server would reject anyone else and drop the connection). The subscriptions start
   * before the history request, so a message sent in between is never missed; duplicates are
   * merged by id.
   */
  private roomEvents(roomId: number): Observable<RoomEvent> {
    const history = () =>
      this.api
        .messages(roomId, { quiet: true })
        .pipe(map((messages): RoomEvent => ({ kind: 'history', messages })));
    return this.api.room(roomId, { quiet: true }).pipe(
      switchMap((room) => {
        if (!room.role) {
          return of<RoomEvent>({ kind: 'not-member', room });
        }
        return concat(
          of<RoomEvent>({ kind: 'room', room }),
          merge(
            this.realtime
              .watch<ChatMessage>(`/topic/room.${roomId}`)
              .pipe(map((message): RoomEvent => ({ kind: 'live', message }))),
            this.realtime
              .watch<TypingEvent>(`/topic/room.${roomId}.typing`)
              .pipe(map((event): RoomEvent => ({ kind: 'typing', event }))),
            history(),
            // Back online after a drop: fetch what was sent meanwhile.
            this.realtime.reconnected.pipe(
              switchMap(() => history().pipe(catchError(() => EMPTY))),
            ),
          ),
        );
      }),
      catchError((error: unknown) => of<RoomEvent>({ kind: 'error', error })),
    );
  }

  private reset(roomId: number): void {
    this.onTyping(false);
    this.pendingRoom = null;
    this.state.set({ status: 'loading' });
    this.messages.set([]);
    this.hasOlder.set(false);
    this.typers.set(new Map());
    this.replyTo.set(null);
    this.pendingRequests.set(0);
    this.joinMessage.set(null);
    this.composer()?.reset();
    this.pinnedToBottom = true;
    this.store.setActiveRoom(roomId);
  }

  private handle(event: RoomEvent): void {
    switch (event.kind) {
      case 'room':
        this.pendingRoom = event.room;
        this.title.setTitle(`${event.room.name} · SmartChat`);
        break;
      case 'not-member':
        this.title.setTitle(`${event.room.name} · SmartChat`);
        this.state.set({ status: 'not-member', room: event.room });
        break;
      case 'history': {
        const firstLoad = this.state().status === 'loading';
        // The API returns the newest first; the list reads top to bottom, oldest first.
        this.messages.update((current) => mergeMessages(current, [...event.messages].reverse()));
        if (firstLoad && this.pendingRoom) {
          this.hasOlder.set(event.messages.length === PAGE_SIZE);
          this.state.set({ status: 'ready', room: this.pendingRoom });
          this.loadPendingRequests();
        }
        break;
      }
      case 'live':
        this.messages.update((messages) => upsertMessage(messages, event.message));
        // Someone who just sent a message has stopped typing.
        this.removeTyper(event.message.senderUsername);
        break;
      case 'typing':
        this.onTypingEvent(event.event);
        break;
      case 'error': {
        const status = event.error instanceof HttpErrorResponse ? event.error.status : 0;
        this.state.set({
          status: 'error',
          message: problemMessage(event.error),
          canRequest: status === 404 || status === 403,
        });
        break;
      }
    }
  }

  protected onScroll(element: HTMLElement): void {
    this.pinnedToBottom = element.scrollHeight - element.scrollTop - element.clientHeight < 80;
  }

  // ---------- sending ----------

  protected send({ content, attachmentId }: ComposerMessage): void {
    const room = this.room();
    if (!room || this.sending()) {
      return;
    }
    this.sending.set(true);
    // Sent over REST so failures (validation, the 429 rate limit) come back as normal HTTP
    // errors; everyone else, and our other tabs, get the message over the WebSocket.
    this.api.postMessage(room.id, content, this.replyTo()?.id, attachmentId).subscribe({
      next: (message) => {
        this.sending.set(false);
        this.composer()?.reset();
        this.replyTo.set(null);
        this.pinnedToBottom = true;
        this.messages.update((messages) => upsertMessage(messages, message));
      },
      // The error interceptor already shows why; the composer keeps the text.
      error: () => this.sending.set(false),
    });
  }

  /** Clicking a sender's name or avatar. */
  protected showProfile(userId: number): void {
    openUserProfile(this.dialog, this.injector, userId);
  }

  protected startReply(message: ChatMessage): void {
    this.replyTo.set(message);
    this.composer()?.focus();
  }

  protected react({ message, emoji }: { message: ChatMessage; emoji: string }): void {
    this.messagesApi
      .toggleReaction(message.id, emoji)
      .subscribe((updated) => this.messages.update((messages) => upsertMessage(messages, updated)));
  }

  protected edit({ message, content }: { message: ChatMessage; content: string }): void {
    this.messagesApi
      .edit(message.id, content)
      .subscribe((updated) => this.messages.update((messages) => upsertMessage(messages, updated)));
  }

  protected remove(message: ChatMessage): void {
    const mine = message.senderUsername === this.me();
    confirm(this.dialog, {
      title: 'Delete message?',
      message: mine
        ? 'Everyone in the room will see "This message was deleted".'
        : `This removes ${message.senderUsername}'s message for everyone in the room.`,
      confirmLabel: 'Delete',
      danger: true,
    })
      .pipe(
        filter(Boolean),
        switchMap(() => this.messagesApi.delete(message.id)),
      )
      .subscribe((updated) => this.messages.update((messages) => upsertMessage(messages, updated)));
  }

  // ---------- older messages ----------

  protected loadOlder(): void {
    const room = this.room();
    const oldest = this.messages()[0];
    if (!room || !oldest || this.loadingOlder()) {
      return;
    }
    this.loadingOlder.set(true);
    this.api.messages(room.id, { before: oldest.id }).subscribe({
      next: (page) => {
        const element = this.scroller()?.nativeElement;
        if (element) {
          this.keepDistanceFromBottom = element.scrollHeight - element.scrollTop;
        }
        this.messages.update((messages) => mergeMessages(messages, [...page].reverse()));
        this.hasOlder.set(page.length === PAGE_SIZE);
        this.loadingOlder.set(false);
      },
      error: () => this.loadingOlder.set(false),
    });
  }

  // ---------- room actions ----------

  protected openSearch(room: Room): void {
    const data: SearchDialogData = {
      title: `Search in #${room.name}`,
      search: (term) => this.api.search(room.id, term),
    };
    this.dialog.open(SearchDialog, { data, width: '600px', maxHeight: '85vh' });
  }

  protected openRequests(room: Room): void {
    this.dialog
      .open(JoinRequestsDialog, { data: room, width: '480px' })
      .afterClosed()
      .subscribe(() => this.loadPendingRequests());
  }

  protected createInvite(room: Room): void {
    this.creatingInvite.set(true);
    this.api.createInvite(room.id).subscribe({
      next: (invite) => {
        this.creatingInvite.set(false);
        this.clipboard.copy(invite.url);
        this.notifier.success('Invite link copied to the clipboard');
      },
      error: () => this.creatingInvite.set(false),
    });
  }

  /** "Join" for a public room, "Request to join" for a private one: the server decides which. */
  protected requestToJoin(): void {
    const roomId = Number(this.roomId());
    this.joining.set(true);
    this.api.requestToJoin(roomId).subscribe({
      next: (response) => {
        this.joining.set(false);
        if (response.status === 'JOINED' || response.status === 'ALREADY_MEMBER') {
          this.store.load({ quiet: true });
          this.reload.next();
        } else {
          this.joinMessage.set(response.message);
        }
      },
      error: (error: unknown) => {
        this.joining.set(false);
        this.joinMessage.set(problemMessage(error));
      },
    });
  }

  private loadPendingRequests(): void {
    const room = this.room();
    if (!room || room.role !== 'ADMIN' || room.type !== 'PRIVATE') {
      return;
    }
    this.api.joinRequests(room.id).subscribe({
      next: (requests) => this.pendingRequests.set(requests.length),
      error: () => undefined,
    });
  }

  // ---------- typing indicator ----------

  /** From the composer: tell the room we started or stopped typing. */
  protected onTyping(typing: boolean): void {
    const roomId = typing ? (this.room()?.id ?? null) : this.typingInRoom;
    if (roomId === null) {
      return;
    }
    this.realtime.publish('/app/chat.typing', { roomId, typing });
    this.typingInRoom = typing ? roomId : null;
  }

  private onTypingEvent({ username, typing }: TypingEvent): void {
    if (username === this.me()) {
      return;
    }
    if (!typing) {
      this.removeTyper(username);
      return;
    }
    this.typers.update((typers) => new Map(typers).set(username, Date.now() + TYPING_SHOW_MS));
  }

  private removeTyper(username: string): void {
    if (this.typers().has(username)) {
      this.typers.update((typers) => {
        const next = new Map(typers);
        next.delete(username);
        return next;
      });
    }
  }
}

import { Clipboard } from '@angular/cdk/clipboard';
import { TextFieldModule } from '@angular/cdk/text-field';
import { DatePipe, KeyValuePipe } from '@angular/common';
import {
  Component,
  DestroyRef,
  ElementRef,
  afterRenderEffect,
  computed,
  inject,
  input,
  signal,
  viewChild,
} from '@angular/core';
import { takeUntilDestroyed, toObservable } from '@angular/core/rxjs-interop';
import { FormControl, ReactiveFormsModule, Validators } from '@angular/forms';
import { MatButtonModule } from '@angular/material/button';
import { MatIconModule } from '@angular/material/icon';
import { MatProgressSpinnerModule } from '@angular/material/progress-spinner';
import { MatTooltipModule } from '@angular/material/tooltip';
import { Title } from '@angular/platform-browser';
import { RouterLink } from '@angular/router';
import { Observable, catchError, concat, map, merge, of, switchMap, tap } from 'rxjs';
import { ChatMessage, Room, TypingEvent } from '../../core/api/models';
import { RoomsApi } from '../../core/api/rooms-api';
import { AuthService } from '../../core/auth/auth.service';
import { problemMessage } from '../../core/http/problem-detail';
import { RealtimeService } from '../../core/realtime/realtime.service';
import { avatarHue, initials } from '../../core/ui/avatar';
import { Notifier } from '../../core/ui/notifier';
import { PresenceStore } from '../presence/presence-store';
import { mergeMessages, toMessageItems, typingLabel, upsertMessage } from './message-list';
import { RoomStore } from './room-store';

const MAX_MESSAGE_LENGTH = 4000; // MessageLimits.MAX_CONTENT_LENGTH on the backend
const TYPING_RESEND_MS = 3000; // while the user keeps typing, say so again every 3 s
const TYPING_IDLE_MS = 4000; // no keystroke for 4 s: "stopped typing"
const TYPING_SHOW_MS = 6000; // hide someone else's indicator if their updates stop arriving

type LoadState =
  { status: 'loading' } | { status: 'ready'; room: Room } | { status: 'error'; message: string };

/** Everything that can happen in an open room, as one stream (see the constructor). */
type RoomEvent =
  | { kind: 'room'; room: Room }
  | { kind: 'history'; messages: ChatMessage[] }
  | { kind: 'live'; message: ChatMessage }
  | { kind: 'typing'; event: TypingEvent }
  | { kind: 'error'; error: unknown };

@Component({
  selector: 'app-room-page',
  imports: [
    DatePipe,
    KeyValuePipe,
    ReactiveFormsModule,
    RouterLink,
    TextFieldModule,
    MatButtonModule,
    MatIconModule,
    MatProgressSpinnerModule,
    MatTooltipModule,
  ],
  templateUrl: './room-page.html',
  styleUrl: './room-page.scss',
})
export class RoomPage {
  private readonly api = inject(RoomsApi);
  private readonly store = inject(RoomStore);
  private readonly realtime = inject(RealtimeService);
  private readonly notifier = inject(Notifier);
  private readonly clipboard = inject(Clipboard);
  private readonly title = inject(Title);
  private readonly auth = inject(AuthService);
  protected readonly presence = inject(PresenceStore);

  /** The :roomId route param, bound by withComponentInputBinding(). */
  readonly roomId = input.required<string>();

  protected readonly state = signal<LoadState>({ status: 'loading' });
  protected readonly room = computed(() => {
    const state = this.state();
    return state.status === 'ready' ? state.room : null;
  });
  protected readonly errorMessage = computed(() => {
    const state = this.state();
    return state.status === 'error' ? state.message : null;
  });
  /** Set when the room loads; the page shows it once the history has arrived too. */
  private pendingRoom: Room | null = null;
  private readonly messages = signal<ChatMessage[]>([]);
  protected readonly items = computed(() => toMessageItems(this.messages()));
  protected readonly me = computed(() => this.auth.session()?.username);

  /** username -> when to hide their "typing…" (epoch ms). */
  private readonly typers = signal<ReadonlyMap<string, number>>(new Map());
  protected readonly typingText = computed(() => typingLabel([...this.typers().keys()]));
  private typingSentAt = 0;
  private typingInRoom: number | null = null;
  private stopTypingTimer?: ReturnType<typeof setTimeout>;

  protected readonly draft = new FormControl('', {
    nonNullable: true,
    validators: Validators.maxLength(MAX_MESSAGE_LENGTH),
  });
  protected readonly maxLength = MAX_MESSAGE_LENGTH;
  protected readonly sending = signal(false);
  protected readonly creatingInvite = signal(false);

  private readonly scroller = viewChild<ElementRef<HTMLElement>>('scroller');
  /** True while the user is at (or near) the bottom, so new messages keep the view pinned. */
  private pinnedToBottom = true;

  protected readonly initials = initials;
  protected readonly avatarHue = avatarHue;

  constructor() {
    // One stream per open room. switchMap: when the user opens another room, every request and
    // WebSocket subscription of the previous room is cancelled, so nothing from it can leak in.
    toObservable(this.roomId)
      .pipe(
        map(Number),
        tap((roomId) => this.reset(roomId)),
        switchMap((roomId) => this.roomEvents(roomId)),
        takeUntilDestroyed(),
      )
      .subscribe((event) => this.handle(event));

    this.draft.valueChanges
      .pipe(takeUntilDestroyed())
      .subscribe((value) => this.onDraftChange(value));

    // Hide "typing…" for people whose updates stopped (closed tab, lost connection).
    const pruneTimer = setInterval(() => {
      const now = Date.now();
      if ([...this.typers().values()].some((hideAt) => hideAt <= now)) {
        this.typers.update((typers) => new Map([...typers].filter(([, hideAt]) => hideAt > now)));
      }
    }, 1000);

    // After Angular has drawn new messages, scroll down if the user was already at the bottom.
    afterRenderEffect({
      write: () => {
        this.items();
        const element = this.scroller()?.nativeElement;
        if (element && this.pinnedToBottom) {
          element.scrollTop = element.scrollHeight;
        }
      },
    });

    inject(DestroyRef).onDestroy(() => {
      clearInterval(pruneTimer);
      this.stopTyping();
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
      switchMap((room) =>
        concat(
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
              switchMap(() =>
                history().pipe(catchError(() => of<RoomEvent>({ kind: 'history', messages: [] }))),
              ),
            ),
          ),
        ),
      ),
      catchError((error: unknown) => of<RoomEvent>({ kind: 'error', error })),
    );
  }

  private reset(roomId: number): void {
    this.stopTyping();
    this.pendingRoom = null;
    this.state.set({ status: 'loading' });
    this.messages.set([]);
    this.typers.set(new Map());
    this.draft.reset();
    this.pinnedToBottom = true;
    this.store.setActiveRoom(roomId);
  }

  private handle(event: RoomEvent): void {
    switch (event.kind) {
      case 'room':
        this.pendingRoom = event.room;
        this.title.setTitle(`${event.room.name} · SmartChat`);
        break;
      case 'history':
        // The API returns the newest 50 first; the list reads top to bottom, oldest first.
        this.messages.update((current) => mergeMessages(current, [...event.messages].reverse()));
        if (this.state().status === 'loading' && this.pendingRoom) {
          this.state.set({ status: 'ready', room: this.pendingRoom });
        }
        break;
      case 'live':
        this.messages.update((messages) => upsertMessage(messages, event.message));
        // Someone who just sent a message has stopped typing.
        this.removeTyper(event.message.senderUsername);
        break;
      case 'typing':
        this.onTyping(event.event);
        break;
      case 'error':
        this.state.set({ status: 'error', message: problemMessage(event.error) });
        break;
    }
  }

  protected onScroll(element: HTMLElement): void {
    this.pinnedToBottom = element.scrollHeight - element.scrollTop - element.clientHeight < 80;
  }

  /** Enter sends, Shift+Enter adds a new line. */
  protected onComposerKeydown(event: KeyboardEvent): void {
    if (event.key === 'Enter' && !event.shiftKey && !event.isComposing) {
      event.preventDefault();
      this.send();
    }
  }

  protected send(): void {
    const room = this.room();
    const content = this.draft.value.trim();
    if (!room || !content || this.draft.invalid || this.sending()) {
      return;
    }
    this.sending.set(true);
    this.stopTyping();
    // Sent over REST so failures (validation, the 429 rate limit) come back as normal HTTP
    // errors; everyone else, and our other tabs, get the message over the WebSocket.
    this.api.postMessage(room.id, content).subscribe({
      next: (message) => {
        this.sending.set(false);
        this.draft.reset();
        this.pinnedToBottom = true;
        this.messages.update((messages) => upsertMessage(messages, message));
      },
      // The error interceptor already shows why; keep the draft so nothing is lost.
      error: () => this.sending.set(false),
    });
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

  // ---------- typing indicator ----------

  private onTyping({ username, typing }: TypingEvent): void {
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

  private onDraftChange(value: string): void {
    const room = this.room();
    if (!room || !value.trim()) {
      this.stopTyping();
      return;
    }
    if (Date.now() - this.typingSentAt > TYPING_RESEND_MS) {
      this.sendTyping(room.id, true);
    }
    clearTimeout(this.stopTypingTimer);
    this.stopTypingTimer = setTimeout(() => this.stopTyping(), TYPING_IDLE_MS);
  }

  private stopTyping(): void {
    clearTimeout(this.stopTypingTimer);
    if (this.typingInRoom !== null) {
      this.sendTyping(this.typingInRoom, false);
    }
  }

  private sendTyping(roomId: number, typing: boolean): void {
    this.realtime.publish('/app/chat.typing', { roomId, typing });
    this.typingSentAt = typing ? Date.now() : 0;
    this.typingInRoom = typing ? roomId : null;
  }
}

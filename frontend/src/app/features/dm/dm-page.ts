import { DatePipe } from '@angular/common';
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
  output,
  signal,
  viewChild,
} from '@angular/core';
import { takeUntilDestroyed, toObservable } from '@angular/core/rxjs-interop';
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
  catchError,
  filter,
  forkJoin,
  map,
  merge,
  of,
  switchMap,
  tap,
} from 'rxjs';
import { DmApi } from '../../core/api/dm-api';
import { ChatMessage, DirectMessage, DmTypingEvent, UserSummary } from '../../core/api/models';
import { UsersApi } from '../../core/api/users-api';
import { AuthService } from '../../core/auth/auth.service';
import { problemMessage } from '../../core/http/problem-detail';
import { RealtimeService } from '../../core/realtime/realtime.service';
import { ChatLayout } from '../../core/ui/chat-layout';
import { BotFace } from '../../shared/bot-face';
import { ChatDetails } from '../../shared/chat-details';
import { Composer, ComposerMessage, ReplyTarget } from '../../shared/composer';
import { MarkdownView } from '../../shared/markdown';
import { UserAvatar } from '../../shared/user-avatar';
import { confirm } from '../../shared/confirm-dialog';
import { TypingIndicator } from '../../shared/typing-indicator';
import { AssistantStore } from '../assistant/assistant-store';
import { PresenceStore } from '../presence/presence-store';
import { openUserProfile } from '../profile/user-profile-dialog';
import { ProfileStore } from '../profile/profile-store';
import { MessageItemComponent } from '../rooms/message/message-item';
import {
  mergeMessages,
  previewText,
  toMessageItems,
  typingLabel,
  upsertMessage,
} from '../rooms/message-list';
import { SearchDialog, SearchDialogData } from '../rooms/search-dialog';
import { DmStore } from './dm-store';

const PAGE_SIZE = 50; // the API returns at most 50 messages per request
const TYPING_SHOW_MS = 6000; // hide the indicator if the other person's updates stop arriving

/** Direct messages look like room messages, so they reuse the same list and item component. */
export function dmToChatMessage(dm: DirectMessage): ChatMessage {
  return {
    id: dm.id,
    content: dm.content,
    roomId: 0,
    senderId: dm.senderId,
    senderUsername: dm.senderUsername,
    senderAvatarUrl: dm.senderAvatarUrl ?? null,
    senderPremium: dm.senderPremium ?? null,
    senderType: dm.senderBot ? 'BOT' : 'USER',
    sentAt: dm.sentAt,
    isEdited: dm.isEdited,
    isDeleted: dm.isDeleted,
    replyToId: dm.replyToId,
    replyToContent: dm.replyToContent,
    replyToSenderUsername: dm.replyToSenderUsername,
    reactions: dm.reactions,
    attachment: dm.attachment ?? null,
  };
}

type LoadState =
  | { status: 'loading' }
  | { status: 'ready'; user: UserSummary }
  | { status: 'error'; message: string };

/** Everything that can happen in an open conversation, as one stream (see the constructor). */
type DmEvent =
  | { kind: 'ready'; user: UserSummary; messages: DirectMessage[] }
  | { kind: 'history'; messages: DirectMessage[] }
  | { kind: 'live'; message: DirectMessage }
  | { kind: 'typing'; event: DmTypingEvent }
  | { kind: 'error'; error: unknown };

/** A one-to-one conversation at /dm/:userId. */
@Component({
  selector: 'app-dm-page',
  imports: [
    BotFace,
    ChatDetails,
    DatePipe,
    RouterLink,
    MatButtonModule,
    MatIconModule,
    MatProgressSpinnerModule,
    MatTooltipModule,
    Composer,
    MarkdownView,
    MessageItemComponent,
    TypingIndicator,
    UserAvatar,
  ],
  host: { class: 'chat-surface doodles', '[class.embedded]': 'embedded()' },
  templateUrl: './dm-page.html',
  styleUrl: './dm-page.scss',
})
export class DmPage {
  private readonly dmApi = inject(DmApi);
  private readonly usersApi = inject(UsersApi);
  private readonly store = inject(DmStore);
  private readonly realtime = inject(RealtimeService);
  private readonly dialog = inject(MatDialog);
  private readonly injector = inject(Injector);
  /** For the upload limit shown to the composer. */
  protected readonly profile = inject(ProfileStore);
  private readonly auth = inject(AuthService);
  private readonly title = inject(Title);
  protected readonly presence = inject(PresenceStore);
  protected readonly assistant = inject(AssistantStore);

  /** Ideas shown in an empty chat with SmartBot; clicking one asks it. */
  protected readonly suggestions = [
    'Explain how HTTPS keeps my messages private, simply',
    'Write a polite message asking for a deadline extension',
    'Give me 5 practice interview questions on Java collections',
    'What can you do?',
  ];

  /** The :userId route param. */
  readonly userId = input.required<string>();
  /** ?prompt= (or the floating SmartBot's idea): put it in the box, ready to send. */
  readonly prompt = input<string | null>();
  /** The prompt is in the box now (the floating chat then forgets it). */
  readonly prompted = output<void>();
  private prefilled: string | null = null;
  /**
   * Inside the floating SmartBot chat: no header (the panel has its own), no details panel, and
   * the browser tab's title stays as it is.
   */
  readonly embedded = input(false);
  protected readonly layout = inject(ChatLayout);
  protected readonly showDetails = computed(() => this.layout.detailsOpen() && !this.embedded());
  /** The conversation this view told the store it's showing. */
  private openId: number | null = null;

  protected readonly state = signal<LoadState>({ status: 'loading' });
  protected readonly user = computed(() => {
    const state = this.state();
    return state.status === 'ready' ? state.user : null;
  });
  protected readonly errorMessage = computed(() => {
    const state = this.state();
    return state.status === 'error' ? state.message : null;
  });
  protected readonly messages = signal<ChatMessage[]>([]);
  protected readonly items = computed(() => toMessageItems(this.messages()));
  protected readonly hasOlder = signal(false);
  protected readonly loadingOlder = signal(false);
  protected readonly me = computed(() => this.auth.session()?.username);
  /** Chatting with SmartBot, the AI assistant. */
  protected readonly isBot = computed(() => {
    const user = this.user();
    return !!user && (!!user.bot || this.assistant.isBot(user.id));
  });
  /** Under SmartBot's name: whether it's connected, and today's questions left. */
  protected readonly botStatus = computed(() => {
    const info = this.assistant.info();
    if (!info) {
      return 'AI assistant';
    }
    if (!info.connected) {
      return 'AI assistant · not connected to a model yet';
    }
    return `AI assistant · ${this.assistant.remaining()} of ${info.dailyLimit} questions left today`;
  });
  protected readonly sending = signal(false);

  /** When to hide the other person's "typing…" (epoch ms), or null when they aren't typing. */
  private readonly typingUntil = signal<number | null>(null);
  protected readonly typingText = computed(() => {
    const user = this.user();
    if (this.isBot() && this.assistant.drafts().length) {
      return null; // the answer itself is appearing
    }
    return user && this.typingUntil() !== null ? typingLabel([user.username]) : null;
  });
  /** Who we last told "typing", so "stopped" goes to the same person after switching chats. */
  private typingTo: number | null = null;

  protected readonly replyTo = signal<ChatMessage | null>(null);
  protected readonly replyTarget = computed<ReplyTarget | null>(() => {
    const message = this.replyTo();
    return message ? { username: message.senderUsername, content: previewText(message) } : null;
  });

  private readonly composer = viewChild(Composer);
  private readonly scroller = viewChild<ElementRef<HTMLElement>>('scroller');
  private pinnedToBottom = true;
  /** After prepending older messages: keep the same message under the user's eyes. */
  private keepDistanceFromBottom: number | null = null;

  constructor() {
    // One stream per open conversation; switchMap drops everything from the previous one.
    toObservable(this.userId)
      .pipe(
        map(Number),
        tap((userId) => this.reset(userId)),
        switchMap((userId) => this.events(userId)),
        takeUntilDestroyed(),
      )
      .subscribe((event) => this.handle(event));

    const pruneTimer = setInterval(() => {
      const until = this.typingUntil();
      if (until !== null && until <= Date.now()) {
        this.typingUntil.set(null);
      }
    }, 1000);

    afterRenderEffect(() => {
      const prompt = this.prompt();
      const composer = this.composer();
      if (!prompt) {
        this.prefilled = null; // the same idea can be picked again later
      } else if (composer && this.isBot() && prompt !== this.prefilled) {
        this.prefilled = prompt;
        composer.prefill(prompt);
        this.prompted.emit();
      }
    });

    afterRenderEffect({
      write: () => {
        this.items();
        this.assistant.drafts(); // follow an answer as it streams in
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
      if (this.openId !== null) {
        this.store.close(this.openId);
      }
    });
  }

  /**
   * Live updates are subscribed before the history request, so a message sent in between is
   * never missed; duplicates are merged by id.
   */
  private events(userId: number): Observable<DmEvent> {
    const inThisConversation = (dm: DirectMessage) =>
      dm.senderId === userId || dm.receiverId === userId;
    const history = () => this.dmApi.history(userId, { quiet: true });

    return merge(
      merge(this.store.incoming, this.store.updates).pipe(
        filter(inThisConversation),
        map((message): DmEvent => ({ kind: 'live', message })),
      ),
      this.realtime.watch<DmTypingEvent>('/user/queue/dm-typing').pipe(
        filter((event) => event.userId === userId),
        map((event): DmEvent => ({ kind: 'typing', event })),
      ),
      forkJoin({ user: this.usersApi.get(userId), messages: history() }).pipe(
        map(({ user, messages }): DmEvent => ({ kind: 'ready', user, messages })),
      ),
      // Back online after a drop: fetch what was sent meanwhile.
      this.realtime.reconnected.pipe(
        switchMap(() =>
          history().pipe(
            map((messages): DmEvent => ({ kind: 'history', messages })),
            catchError(() => EMPTY),
          ),
        ),
      ),
    ).pipe(catchError((error: unknown) => of<DmEvent>({ kind: 'error', error })));
  }

  private reset(userId: number): void {
    this.onTyping(false);
    this.state.set({ status: 'loading' });
    this.messages.set([]);
    this.hasOlder.set(false);
    this.typingUntil.set(null);
    this.replyTo.set(null);
    this.pinnedToBottom = true;
    this.composer()?.reset();
    if (this.openId !== null) {
      this.store.close(this.openId);
    }
    this.store.open(userId);
    this.openId = userId;
  }

  private handle(event: DmEvent): void {
    switch (event.kind) {
      case 'ready':
        // The API returns the newest first; the list reads top to bottom, oldest first.
        this.messages.update((current) =>
          mergeMessages(current, [...event.messages].reverse().map(dmToChatMessage)),
        );
        this.hasOlder.set(event.messages.length === PAGE_SIZE);
        if (!this.embedded()) {
          this.title.setTitle(`${event.user.username} · SmartChat`);
        }
        this.state.set({ status: 'ready', user: event.user });
        break;
      case 'history':
        this.messages.update((current) =>
          mergeMessages(current, [...event.messages].reverse().map(dmToChatMessage)),
        );
        break;
      case 'live':
        this.messages.update((messages) => upsertMessage(messages, dmToChatMessage(event.message)));
        if (event.message.senderBot) {
          this.assistant.clearDrafts(); // the finished answer replaces the one being written
        }
        // Someone who just sent a message has stopped typing.
        if (event.message.senderUsername !== this.me()) {
          this.typingUntil.set(null);
        }
        break;
      case 'typing':
        this.typingUntil.set(event.event.typing ? Date.now() + TYPING_SHOW_MS : null);
        break;
      case 'error': {
        const notFound = event.error instanceof HttpErrorResponse && event.error.status === 404;
        this.state.set({
          status: 'error',
          message: notFound ? 'This user does not exist.' : problemMessage(event.error),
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
    const user = this.user();
    if (!user || this.sending()) {
      return;
    }
    this.sending.set(true);
    this.dmApi.send(user.id, content, this.replyTo()?.id, attachmentId).subscribe({
      next: (dm) => {
        this.sending.set(false);
        this.composer()?.reset();
        this.replyTo.set(null);
        this.pinnedToBottom = true;
        this.messages.update((messages) => upsertMessage(messages, dmToChatMessage(dm)));
        if (this.isBot()) {
          this.assistant.refresh(); // one question fewer left today
        }
      },
      // The error interceptor already shows why; the composer keeps the text.
      error: () => this.sending.set(false),
    });
  }

  /** A suggestion in the empty SmartBot chat. */
  protected ask(question: string): void {
    this.send({ content: question, attachmentId: null });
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
    this.dmApi.toggleReaction(message.id, emoji).subscribe((updated) => this.apply(updated));
  }

  protected edit({ message, content }: { message: ChatMessage; content: string }): void {
    this.dmApi.edit(message.id, content).subscribe((updated) => this.apply(updated));
  }

  protected remove(message: ChatMessage): void {
    const other = this.user()?.username ?? 'They';
    confirm(this.dialog, {
      title: 'Delete message?',
      message: `${other} will see "This message was deleted".`,
      confirmLabel: 'Delete',
      danger: true,
    })
      .pipe(
        filter(Boolean),
        switchMap(() => this.dmApi.delete(message.id)),
      )
      .subscribe((updated) => this.apply(updated));
  }

  private apply(updated: DirectMessage): void {
    this.messages.update((messages) => upsertMessage(messages, dmToChatMessage(updated)));
  }

  // ---------- older messages ----------

  protected loadOlder(): void {
    const user = this.user();
    const oldest = this.messages()[0];
    if (!user || !oldest || this.loadingOlder()) {
      return;
    }
    this.loadingOlder.set(true);
    this.dmApi.history(user.id, { before: oldest.id }).subscribe({
      next: (page) => {
        const element = this.scroller()?.nativeElement;
        if (element) {
          this.keepDistanceFromBottom = element.scrollHeight - element.scrollTop;
        }
        this.messages.update((messages) =>
          mergeMessages(messages, [...page].reverse().map(dmToChatMessage)),
        );
        this.hasOlder.set(page.length === PAGE_SIZE);
        this.loadingOlder.set(false);
      },
      error: () => this.loadingOlder.set(false),
    });
  }

  // ---------- search ----------

  protected openSearch(user: UserSummary): void {
    const data: SearchDialogData = {
      title: `Search messages with ${user.username}`,
      search: (term) =>
        this.dmApi.search(user.id, term).pipe(map((hits) => hits.map(dmToChatMessage))),
    };
    this.dialog.open(SearchDialog, { data, width: '600px', maxHeight: '85vh' });
  }

  // ---------- typing indicator ----------

  /** From the composer: tell the other person we started or stopped typing. */
  protected onTyping(typing: boolean): void {
    const recipientId = typing ? (this.user()?.id ?? null) : this.typingTo;
    if (recipientId === null) {
      return;
    }
    this.realtime.publish('/app/dm.typing', { recipientId, typing });
    this.typingTo = typing ? recipientId : null;
  }
}

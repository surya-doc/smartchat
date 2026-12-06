import { HttpErrorResponse } from '@angular/common/http';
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
import { MatIconModule } from '@angular/material/icon';
import { MatButtonModule } from '@angular/material/button';
import { MatProgressSpinnerModule } from '@angular/material/progress-spinner';
import { Title } from '@angular/platform-browser';
import { RouterLink } from '@angular/router';
import { catchError, filter, forkJoin, map, merge, of, switchMap, tap } from 'rxjs';
import { DmApi } from '../../core/api/dm-api';
import { ChatMessage, DirectMessage, UserSummary } from '../../core/api/models';
import { UsersApi } from '../../core/api/users-api';
import { AuthService } from '../../core/auth/auth.service';
import { problemMessage } from '../../core/http/problem-detail';
import { avatarHue, initials } from '../../core/ui/avatar';
import { Composer } from '../../shared/composer';
import { PresenceStore } from '../presence/presence-store';
import { MessageItemComponent } from '../rooms/message/message-item';
import { toMessageItems, upsertMessage } from '../rooms/message-list';
import { DmStore } from './dm-store';

/** Direct messages look like room messages, so they reuse the same list and item component. */
export function dmToChatMessage(dm: DirectMessage): ChatMessage {
  return {
    id: dm.id,
    content: dm.content,
    roomId: 0,
    senderUsername: dm.senderUsername,
    senderType: 'USER',
    sentAt: dm.sentAt,
    isEdited: false,
    isDeleted: false,
    replyToId: null,
    replyToContent: null,
    replyToSenderUsername: null,
    reactions: null,
  };
}

type LoadState =
  | { status: 'loading' }
  | { status: 'ready'; user: UserSummary }
  | { status: 'error'; message: string };

/** A one-to-one conversation at /dm/:userId. */
@Component({
  selector: 'app-dm-page',
  imports: [
    RouterLink,
    MatButtonModule,
    MatIconModule,
    MatProgressSpinnerModule,
    Composer,
    MessageItemComponent,
  ],
  templateUrl: './dm-page.html',
  styleUrl: './dm-page.scss',
})
export class DmPage {
  private readonly dmApi = inject(DmApi);
  private readonly usersApi = inject(UsersApi);
  private readonly store = inject(DmStore);
  private readonly auth = inject(AuthService);
  private readonly title = inject(Title);
  protected readonly presence = inject(PresenceStore);

  /** The :userId route param. */
  readonly userId = input.required<string>();

  protected readonly state = signal<LoadState>({ status: 'loading' });
  protected readonly user = computed(() => {
    const state = this.state();
    return state.status === 'ready' ? state.user : null;
  });
  protected readonly errorMessage = computed(() => {
    const state = this.state();
    return state.status === 'error' ? state.message : null;
  });
  private readonly messages = signal<ChatMessage[]>([]);
  protected readonly items = computed(() => toMessageItems(this.messages()));
  protected readonly me = computed(() => this.auth.session()?.username);
  protected readonly sending = signal(false);
  protected readonly initials = initials;
  protected readonly avatarHue = avatarHue;

  private readonly composer = viewChild(Composer);
  private readonly scroller = viewChild<ElementRef<HTMLElement>>('scroller');
  private pinnedToBottom = true;

  constructor() {
    toObservable(this.userId)
      .pipe(
        map(Number),
        tap((userId) => {
          this.state.set({ status: 'loading' });
          this.messages.set([]);
          this.pinnedToBottom = true;
          this.composer()?.reset();
          this.store.setActive(userId);
        }),
        switchMap((userId) =>
          forkJoin({ user: this.usersApi.get(userId), history: this.dmApi.history(userId) }).pipe(
            switchMap(({ user, history }) =>
              merge(
                of({ user, messages: history }),
                // New messages in this conversation, from either side (and our other tabs).
                this.store.incoming.pipe(
                  filter((dm) => dm.senderId === userId || dm.receiverId === userId),
                  map((dm) => ({ user, messages: [dm] })),
                ),
              ),
            ),
            catchError((error: unknown) => of({ error })),
          ),
        ),
        takeUntilDestroyed(),
      )
      .subscribe((result) => {
        if ('error' in result) {
          const notFound = result.error instanceof HttpErrorResponse && result.error.status === 404;
          this.state.set({
            status: 'error',
            message: notFound ? 'This user does not exist.' : problemMessage(result.error),
          });
          return;
        }
        this.messages.update((current) =>
          result.messages.map(dmToChatMessage).reduce(upsertMessage, current),
        );
        if (this.state().status === 'loading') {
          this.title.setTitle(`${result.user.username} · SmartChat`);
          this.state.set({ status: 'ready', user: result.user });
        }
      });

    afterRenderEffect({
      write: () => {
        this.items();
        const element = this.scroller()?.nativeElement;
        if (element && this.pinnedToBottom) {
          element.scrollTop = element.scrollHeight;
        }
      },
    });

    inject(DestroyRef).onDestroy(() => this.store.setActive(null));
  }

  protected onScroll(element: HTMLElement): void {
    this.pinnedToBottom = element.scrollHeight - element.scrollTop - element.clientHeight < 80;
  }

  protected send(content: string): void {
    const user = this.user();
    if (!user || this.sending()) {
      return;
    }
    this.sending.set(true);
    this.dmApi.send(user.id, content).subscribe({
      next: (dm) => {
        this.sending.set(false);
        this.composer()?.reset();
        this.pinnedToBottom = true;
        this.messages.update((messages) => upsertMessage(messages, dmToChatMessage(dm)));
      },
      error: () => this.sending.set(false),
    });
  }
}

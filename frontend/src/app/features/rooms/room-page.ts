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
import { catchError, forkJoin, map, of, switchMap, tap } from 'rxjs';
import { ChatMessage, Room } from '../../core/api/models';
import { RoomsApi } from '../../core/api/rooms-api';
import { AuthService } from '../../core/auth/auth.service';
import { problemMessage } from '../../core/http/problem-detail';
import { avatarHue, initials } from '../../core/ui/avatar';
import { Notifier } from '../../core/ui/notifier';
import { toMessageItems } from './message-list';
import { RoomStore } from './room-store';

const MAX_MESSAGE_LENGTH = 4000; // MessageLimits.MAX_CONTENT_LENGTH on the backend

type LoadState =
  { status: 'loading' } | { status: 'ready'; room: Room } | { status: 'error'; message: string };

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
  private readonly notifier = inject(Notifier);
  private readonly clipboard = inject(Clipboard);
  private readonly title = inject(Title);
  private readonly auth = inject(AuthService);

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
  private readonly messages = signal<ChatMessage[]>([]);
  protected readonly items = computed(() => toMessageItems(this.messages()));
  protected readonly me = computed(() => this.auth.session()?.username);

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
    // switchMap: if the user clicks another room before this one loads, the old requests
    // are cancelled and can't overwrite the new room's messages.
    toObservable(this.roomId)
      .pipe(
        map(Number),
        tap((roomId) => {
          this.state.set({ status: 'loading' });
          this.messages.set([]);
          this.draft.reset();
          this.pinnedToBottom = true;
          this.store.setActiveRoom(roomId);
        }),
        switchMap((roomId) =>
          forkJoin({
            room: this.api.room(roomId, { quiet: true }),
            messages: this.api.messages(roomId, { quiet: true }),
          }).pipe(
            map(({ room, messages }) => ({ room, messages, error: null })),
            catchError((error: unknown) => of({ room: null, messages: [], error })),
          ),
        ),
        takeUntilDestroyed(),
      )
      .subscribe(({ room, messages, error }) => {
        if (room) {
          this.title.setTitle(`${room.name} · SmartChat`);
          // The API returns the newest 50 first; the list reads top to bottom, oldest first.
          this.messages.set([...messages].reverse());
          this.state.set({ status: 'ready', room });
        } else {
          this.state.set({ status: 'error', message: problemMessage(error) });
        }
      });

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

    inject(DestroyRef).onDestroy(() => this.store.setActiveRoom(null));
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
    this.api.postMessage(room.id, content).subscribe({
      next: (message) => {
        this.sending.set(false);
        this.draft.reset();
        this.pinnedToBottom = true;
        this.addMessage(message);
      },
      // The error interceptor already shows why (for example the 429 rate limit); keep the draft.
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

  /**
   * Skips a message that is already listed, so a message that arrives twice
   * (the REST response and the WebSocket broadcast) is shown once.
   */
  private addMessage(message: ChatMessage): void {
    this.messages.update((messages) =>
      messages.some((m) => m.id === message.id) ? messages : [...messages, message],
    );
  }
}

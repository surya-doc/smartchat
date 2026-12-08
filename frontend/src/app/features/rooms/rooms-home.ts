import { DatePipe } from '@angular/common';
import { Component, Injector, computed, inject } from '@angular/core';
import { MatButtonModule } from '@angular/material/button';
import { MatDialog } from '@angular/material/dialog';
import { MatIconModule } from '@angular/material/icon';
import { MatProgressSpinnerModule } from '@angular/material/progress-spinner';
import { MatTooltipModule } from '@angular/material/tooltip';
import { Router, RouterLink } from '@angular/router';
import { Conversation } from '../../core/api/models';
import { AuthService } from '../../core/auth/auth.service';
import { avatarHue } from '../../core/ui/avatar';
import { timeAgo } from '../../core/ui/time';
import { BotFace } from '../../shared/bot-face';
import { UserAvatar } from '../../shared/user-avatar';
import { AssistantStore } from '../assistant/assistant-store';
import { AssistantWidget } from '../assistant/assistant-widget';
import { DmStore } from '../dm/dm-store';
import { startDirectMessage } from '../dm/new-dm-dialog';
import { PresenceStore } from '../presence/presence-store';
import { ProfileStore } from '../profile/profile-store';
import { RoomDialogs } from './room-dialogs';
import { RoomStore } from './room-store';

/** Shown at /rooms when no room is open: what's new, your rooms and people, and SmartBot. */
@Component({
  selector: 'app-rooms-home',
  host: { class: 'page' },
  imports: [
    BotFace,
    DatePipe,
    RouterLink,
    MatButtonModule,
    MatIconModule,
    MatProgressSpinnerModule,
    MatTooltipModule,
    UserAvatar,
  ],
  templateUrl: './rooms-home.html',
  styleUrl: './rooms-home.scss',
})
export class RoomsHome {
  protected readonly store = inject(RoomStore);
  protected readonly dialogs = inject(RoomDialogs);
  protected readonly dms = inject(DmStore);
  protected readonly assistant = inject(AssistantStore);
  /** The ideas open the floating SmartBot chat with the question typed in. */
  protected readonly widget = inject(AssistantWidget);
  protected readonly presence = inject(PresenceStore);
  protected readonly profile = inject(ProfileStore);
  private readonly auth = inject(AuthService);
  private readonly dialog = inject(MatDialog);
  private readonly injector = inject(Injector);
  private readonly router = inject(Router);

  protected readonly hue = avatarHue;
  protected readonly timeAgo = timeAgo;

  /** Clicking one opens the floating SmartBot chat with the question already in the box. */
  protected readonly ideas = [
    'Summarize a PDF for me',
    'Help me reply politely to a message',
    'Quiz me on Java collections',
  ];

  protected readonly username = computed(() => this.auth.session()?.username ?? '');

  protected readonly greeting = computed(() => {
    const hour = new Date().getHours();
    return hour < 5
      ? 'Hello'
      : hour < 12
        ? 'Good morning'
        : hour < 17
          ? 'Good afternoon'
          : 'Good evening';
  });

  /** Conversations with people (SmartBot has its own panel), newest first. */
  protected readonly people = computed(() =>
    this.dms
      .conversations()
      .filter((c) => !c.bot && !this.assistant.isBot(c.userId))
      .slice(0, 5),
  );

  protected readonly onlinePeople = computed(() =>
    this.dms
      .conversations()
      .filter((c) => !c.bot && !this.assistant.isBot(c.userId))
      .filter((c) => this.presence.isOnline(c.username)),
  );

  /** "alice and meera are online", "alice, meera and 2 others are online". */
  protected readonly onlineLabel = computed(() => {
    const names = this.onlinePeople().map((c) => c.username);
    if (names.length === 1) {
      return `${names[0]} is online`;
    }
    if (names.length <= 3) {
      return `${names.slice(0, -1).join(', ')} and ${names.at(-1)} are online`;
    }
    return `${names.slice(0, 2).join(', ')} and ${names.length - 2} others are online`;
  });

  /** One sentence about what's waiting, e.g. "15 unread in launch-team and design-crit, plus 2 direct messages." */
  protected readonly summary = computed(() => {
    if (this.store.loading()) {
      return 'Catching up on your rooms…';
    }
    const busy = this.store.rooms().filter((room) => this.store.unreadFor(room.id) > 0);
    const roomUnread = busy.reduce((sum, room) => sum + this.store.unreadFor(room.id), 0);
    const dmUnread = this.dms.totalUnread();
    if (roomUnread === 0 && dmUnread === 0) {
      return this.store.rooms().length
        ? "You're all caught up."
        : "You're not in any rooms yet. Start one, or find a public room to join.";
    }
    const dmText = `${dmUnread} unread direct message${dmUnread === 1 ? '' : 's'}`;
    if (roomUnread === 0) {
      return `${dmText}.`;
    }
    const names = busy.map((room) => room.name);
    const where =
      names.length <= 2
        ? names.join(' and ')
        : `${names.slice(0, 2).join(', ')} and ${names.length - 2} more`;
    const rooms = `${roomUnread} unread in ${where}`;
    return dmUnread ? `${rooms}, plus ${dmText}.` : `${rooms}.`;
  });

  /** Under SmartBot's name. */
  protected readonly botStatus = computed(() => {
    const info = this.assistant.info();
    if (!info?.connected) {
      return 'Not connected to an AI model yet';
    }
    return `${this.assistant.remaining()} of ${info.dailyLimit} questions left today`;
  });

  protected preview(conversation: Conversation): string {
    const text = conversation.lastMessage || 'Sent a file';
    return conversation.lastFromMe ? `You: ${text}` : text;
  }

  protected newMessage(): void {
    startDirectMessage(this.dialog, this.injector, this.router);
  }
}

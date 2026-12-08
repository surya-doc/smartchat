import { BreakpointObserver } from '@angular/cdk/layout';
import { DatePipe } from '@angular/common';
import { Component, Injector, computed, inject, viewChild } from '@angular/core';
import { takeUntilDestroyed, toSignal } from '@angular/core/rxjs-interop';
import { MatButtonModule } from '@angular/material/button';
import { MatDialog } from '@angular/material/dialog';
import { MatIconModule } from '@angular/material/icon';
import { MatListModule } from '@angular/material/list';
import { MatMenuModule } from '@angular/material/menu';
import { MatProgressBarModule } from '@angular/material/progress-bar';
import { MatSidenav, MatSidenavModule } from '@angular/material/sidenav';
import { MatToolbarModule } from '@angular/material/toolbar';
import { MatTooltipModule } from '@angular/material/tooltip';
import { NavigationEnd, Router, RouterLink, RouterLinkActive, RouterOutlet } from '@angular/router';
import { filter, map } from 'rxjs';
import { Conversation } from '../../core/api/models';
import { AuthService } from '../../core/auth/auth.service';
import { RealtimeService } from '../../core/realtime/realtime.service';
import { avatarHue } from '../../core/ui/avatar';
import { THEME_OPTIONS, ThemeService } from '../../core/ui/theme';
import { ThemeToggle } from '../../shared/theme-toggle';
import { UserAvatar } from '../../shared/user-avatar';
import { BotFace } from '../../shared/bot-face';
import { AssistantLauncher } from '../assistant/assistant-launcher';
import { AssistantStore } from '../assistant/assistant-store';
import { AssistantWidget } from '../assistant/assistant-widget';
import { DmStore } from '../dm/dm-store';
import { startDirectMessage } from '../dm/new-dm-dialog';
import { NotificationBell } from '../notifications/notification-bell';
import { NotificationStore } from '../notifications/notification-store';
import { PresenceStore } from '../presence/presence-store';
import { ProfileStore } from '../profile/profile-store';
import { RoomDialogs } from '../rooms/room-dialogs';
import { RoomStore } from '../rooms/room-store';

/** The logged-in layout: rooms sidebar on the left, the current page on the right. */
@Component({
  selector: 'app-shell',
  imports: [
    AssistantLauncher,
    BotFace,
    NotificationBell,
    ThemeToggle,
    UserAvatar,
    RouterLink,
    RouterLinkActive,
    RouterOutlet,
    MatButtonModule,
    MatIconModule,
    MatListModule,
    MatMenuModule,
    MatProgressBarModule,
    MatSidenavModule,
    MatToolbarModule,
    MatTooltipModule,
  ],
  // One of each per login: created when the shell appears after sign-in, destroyed at logout
  // (which also closes the WebSocket). Child pages and dialogs opened from here share them.
  providers: [
    RealtimeService,
    RoomStore,
    DmStore,
    AssistantStore,
    AssistantWidget,
    PresenceStore,
    NotificationStore,
    ProfileStore,
    RoomDialogs,
    DatePipe,
  ],
  templateUrl: './shell.html',
  styleUrl: './shell.scss',
})
export class Shell {
  protected readonly auth = inject(AuthService);
  protected readonly store = inject(RoomStore);
  protected readonly dialogs = inject(RoomDialogs);
  protected readonly realtime = inject(RealtimeService);
  protected readonly dms = inject(DmStore);
  protected readonly assistant = inject(AssistantStore);
  /** SmartBot is pinned above the list, so it's left out of it. */
  protected readonly peopleConversations = computed(() =>
    this.dms.conversations().filter((c) => !c.bot && !this.assistant.isBot(c.userId)),
  );
  protected readonly assistantWidget = inject(AssistantWidget);
  protected readonly theme = inject(ThemeService);
  protected readonly themeOptions = THEME_OPTIONS;
  /** Each room keeps the same colour everywhere, like the avatars. */
  protected readonly hue = avatarHue;
  protected readonly presence = inject(PresenceStore);
  protected readonly profile = inject(ProfileStore);
  private readonly datePipe = inject(DatePipe);
  private readonly dialog = inject(MatDialog);
  private readonly injector = inject(Injector);
  private readonly router = inject(Router);

  protected readonly isHandset = toSignal(
    inject(BreakpointObserver)
      .observe('(max-width: 768px)')
      .pipe(map((state) => state.matches)),
    { initialValue: false },
  );
  protected readonly username = computed(() => this.auth.session()?.username ?? '');
  /** "Premium until 5 Jan 2027" or "Free plan". The profile knows when Premium ends; the session doesn't. */
  protected readonly planLabel = computed(() => {
    const me = this.profile.me();
    if (me?.tier === 'PREMIUM' && me.premiumUntil) {
      return `Premium until ${this.datePipe.transform(me.premiumUntil, 'd MMM yyyy')}`;
    }
    return me
      ? 'Free plan'
      : `${this.auth.session()?.tier === 'PREMIUM' ? 'Premium' : 'Free'} plan`;
  });

  private readonly sidenav = viewChild.required(MatSidenav);

  constructor() {
    this.store.load();

    // On phones the sidebar covers the page, so close it once the user picks something.
    this.router.events
      .pipe(
        filter((event) => event instanceof NavigationEnd),
        takeUntilDestroyed(),
      )
      .subscribe(() => {
        if (this.isHandset()) {
          void this.sidenav().close();
        }
      });
  }

  /** The second line of a conversation in the sidebar. */
  protected preview(conversation: Conversation): string {
    const text = conversation.lastMessage || 'Sent a file';
    return conversation.lastFromMe ? `You: ${text}` : text;
  }

  protected openNewDm(): void {
    startDirectMessage(this.dialog, this.injector, this.router);
  }
}

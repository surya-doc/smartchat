import { BreakpointObserver } from '@angular/cdk/layout';
import { TitleCasePipe } from '@angular/common';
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
import { UserSummary } from '../../core/api/models';
import { AuthService } from '../../core/auth/auth.service';
import { RealtimeService } from '../../core/realtime/realtime.service';
import { avatarHue, initials } from '../../core/ui/avatar';
import { DmStore } from '../dm/dm-store';
import { NewDmDialog } from '../dm/new-dm-dialog';
import { NotificationBell } from '../notifications/notification-bell';
import { NotificationStore } from '../notifications/notification-store';
import { PresenceStore } from '../presence/presence-store';
import { RoomDialogs } from '../rooms/room-dialogs';
import { RoomStore } from '../rooms/room-store';

/** The logged-in layout: rooms sidebar on the left, the current page on the right. */
@Component({
  selector: 'app-shell',
  imports: [
    NotificationBell,
    TitleCasePipe,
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
  providers: [RealtimeService, RoomStore, DmStore, PresenceStore, NotificationStore, RoomDialogs],
  templateUrl: './shell.html',
  styleUrl: './shell.scss',
})
export class Shell {
  protected readonly auth = inject(AuthService);
  protected readonly store = inject(RoomStore);
  protected readonly dialogs = inject(RoomDialogs);
  protected readonly realtime = inject(RealtimeService);
  protected readonly dms = inject(DmStore);
  protected readonly presence = inject(PresenceStore);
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
  protected readonly initials = computed(() => initials(this.username()));
  protected readonly avatarHue = computed(() => avatarHue(this.username()));
  protected readonly initialsOf = initials;
  protected readonly hueOf = avatarHue;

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

  protected openNewDm(): void {
    this.dialog
      // The shell's injector, so the dialog can use the per-login stores (online status).
      .open<NewDmDialog, void, UserSummary>(NewDmDialog, {
        width: '440px',
        injector: this.injector,
      })
      .afterClosed()
      .subscribe((user) => {
        if (user) {
          void this.router.navigate(['/dm', user.id]);
        }
      });
  }
}

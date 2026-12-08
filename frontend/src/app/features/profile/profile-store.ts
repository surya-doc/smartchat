import { Injectable, computed, inject, signal } from '@angular/core';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { filter } from 'rxjs';
import { UserProfile } from '../../core/api/models';
import { UsersApi } from '../../core/api/users-api';
import { NotificationStore } from '../notifications/notification-store';

/**
 * The signed-in user's profile (avatar, bio, plan, upload limit). Provided by the Shell, one per
 * login. It reloads when a Premium payment completes, since that changes the plan and the limit.
 */
@Injectable()
export class ProfileStore {
  private readonly api = inject(UsersApi);

  private readonly _me = signal<UserProfile | null>(null);
  readonly me = this._me.asReadonly();
  readonly isPremium = computed(() => this._me()?.tier === 'PREMIUM');

  constructor() {
    this.load();
    inject(NotificationStore)
      .incoming.pipe(
        filter((notification) => notification.type === 'PAYMENT_SUCCEEDED'),
        takeUntilDestroyed(),
      )
      .subscribe(() => this.load());
  }

  load(): void {
    this.api.me().subscribe((me) => this._me.set(me));
  }

  /** After an update the API returns the new profile; no need to fetch it again. */
  set(me: UserProfile): void {
    this._me.set(me);
  }
}

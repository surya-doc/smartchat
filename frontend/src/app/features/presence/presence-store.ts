import { Injectable, inject, signal } from '@angular/core';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { UsersApi } from '../../core/api/users-api';
import { PresenceEvent } from '../../core/api/models';
import { RealtimeService } from '../../core/realtime/realtime.service';

/** Who is online: a snapshot from the API, kept current by /topic/presence. Provided by the Shell. */
@Injectable()
export class PresenceStore {
  private readonly api = inject(UsersApi);
  private readonly online = signal<ReadonlySet<string>>(new Set());

  constructor() {
    const realtime = inject(RealtimeService);
    this.load();
    realtime
      .watch<PresenceEvent>('/topic/presence')
      .pipe(takeUntilDestroyed())
      .subscribe((event) => this.apply(event));
    // Events sent while we were disconnected are lost, so start again from a fresh snapshot.
    realtime.reconnected.pipe(takeUntilDestroyed()).subscribe(() => this.load());
  }

  isOnline(username: string | null | undefined): boolean {
    return !!username && this.online().has(username);
  }

  apply({ username, online }: PresenceEvent): void {
    this.online.update((current) => {
      const next = new Set(current);
      if (online) {
        next.add(username);
      } else {
        next.delete(username);
      }
      return next;
    });
  }

  private load(): void {
    this.api.online().subscribe((usernames) => this.online.set(new Set(usernames)));
  }
}

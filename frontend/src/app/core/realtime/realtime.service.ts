import { DestroyRef, Injectable, inject, signal } from '@angular/core';
import { Client, IMessage, StompSubscription } from '@stomp/stompjs';
import { Observable, Subject } from 'rxjs';
import { websocketUrl } from '../api/api-url';
import { AuthService } from '../auth/auth.service';

export type ConnectionState = 'connecting' | 'online' | 'reconnecting';

interface Watcher {
  destination: string;
  onMessage: (message: IMessage) => void;
  subscription?: StompSubscription;
}

/**
 * One STOMP connection for the logged-in user. Provided by the Shell, so it opens at login and
 * closes at logout.
 *
 * Components call `watch(destination)` and get an Observable. The service remembers every active
 * watch, so after a dropped connection it re-subscribes all of them automatically; callers never
 * deal with reconnects (they can listen to `reconnected` to reload anything they missed).
 */
@Injectable()
export class RealtimeService {
  private readonly auth = inject(AuthService);
  private readonly watchers = new Set<Watcher>();
  private readonly _state = signal<ConnectionState>('connecting');
  private readonly _reconnected = new Subject<void>();
  private hasConnected = false;

  readonly state = this._state.asReadonly();
  /** Fires after the connection comes back, so pages can reload what happened meanwhile. */
  readonly reconnected = this._reconnected.asObservable();

  private readonly client = new Client({
    brokerURL: websocketUrl(),
    reconnectDelay: 3000,
    // Read the token on every attempt: it may have changed since the last one.
    beforeConnect: async () => {
      this.client.connectHeaders = { Authorization: `Bearer ${this.auth.token() ?? ''}` };
    },
    onConnect: () => {
      for (const watcher of this.watchers) {
        watcher.subscription = this.client.subscribe(watcher.destination, watcher.onMessage);
      }
      this._state.set('online');
      if (this.hasConnected) {
        this._reconnected.next();
      }
      this.hasConnected = true;
    },
    onWebSocketClose: () => {
      this._state.set(this.hasConnected ? 'reconnecting' : 'connecting');
    },
  });

  constructor() {
    this.client.activate();
    inject(DestroyRef).onDestroy(() => {
      this._reconnected.complete();
      void this.client.deactivate();
    });
  }

  /** Messages sent to `destination`, parsed from JSON. Unsubscribing stops the STOMP subscription. */
  watch<T>(destination: string): Observable<T> {
    return new Observable<T>((subscriber) => {
      const watcher: Watcher = {
        destination,
        onMessage: (message) => {
          try {
            subscriber.next(JSON.parse(message.body) as T);
          } catch {
            // Not JSON: nothing we can show.
          }
        },
      };
      this.watchers.add(watcher);
      if (this.client.connected) {
        watcher.subscription = this.client.subscribe(destination, watcher.onMessage);
      }
      return () => {
        this.watchers.delete(watcher);
        if (this.client.connected) {
          watcher.subscription?.unsubscribe();
        }
      };
    });
  }

  /** Sends to an /app/... destination. Returns false (and drops the message) while offline. */
  publish(destination: string, body: unknown): boolean {
    if (!this.client.connected) {
      return false;
    }
    this.client.publish({ destination, body: JSON.stringify(body) });
    return true;
  }
}

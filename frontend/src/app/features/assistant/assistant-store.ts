import { DestroyRef, Injectable, computed, inject, signal } from '@angular/core';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { AssistantApi } from '../../core/api/assistant-api';
import { AssistantInfo, AssistantStreamEvent } from '../../core/api/models';
import { RealtimeService } from '../../core/realtime/realtime.service';

/** An answer SmartBot is still writing. */
export interface AssistantDraft {
  /** The question being answered. */
  requestId: number;
  text: string;
}

/**
 * SmartBot, the AI assistant: who it is, today's question allowance, and the answers it is
 * writing right now (streamed over /user/queue/assistant). Provided by the Shell (one per login).
 * Finished answers arrive as normal DMs, so they need nothing special here.
 */
@Injectable()
export class AssistantStore {
  private readonly api = inject(AssistantApi);

  private readonly _info = signal<AssistantInfo | null>(null);
  private readonly _drafts = signal<AssistantDraft[]>([]);

  readonly info = this._info.asReadonly();
  readonly drafts = this._drafts.asReadonly();
  readonly botId = computed(() => this._info()?.botUserId ?? null);
  /** Questions left today, or null until loaded. */
  readonly remaining = computed(() => {
    const info = this._info();
    return info ? Math.max(0, info.dailyLimit - info.usedToday) : null;
  });

  constructor() {
    const realtime = inject(RealtimeService);
    this.refresh();
    realtime
      .watch<AssistantStreamEvent>('/user/queue/assistant')
      .pipe(takeUntilDestroyed())
      .subscribe((event) => this.onStream(event));
    // Text streamed while we were offline is lost; the finished reply is in the history.
    realtime.reconnected.pipe(takeUntilDestroyed()).subscribe(() => {
      this._drafts.set([]);
      this.refresh();
    });
    inject(DestroyRef).onDestroy(() => this._drafts.set([]));
  }

  refresh(): void {
    this.api.info().subscribe({
      next: (info) => this._info.set(info),
      error: () => undefined, // no assistant: the UI simply doesn't show it
    });
  }

  isBot(userId: number | null | undefined): boolean {
    return userId != null && userId === this.botId();
  }

  onStream(event: AssistantStreamEvent): void {
    if (event.done) {
      this._drafts.update((drafts) => drafts.filter((d) => d.requestId !== event.requestMessageId));
      return;
    }
    const text = event.text ?? '';
    this._drafts.update((drafts) => {
      const existing = drafts.find((d) => d.requestId === event.requestMessageId);
      return existing
        ? drafts.map((d) => (d === existing ? { ...d, text: d.text + text } : d))
        : [...drafts, { requestId: event.requestMessageId, text }];
    });
  }

  /** A reply arrived as a DM: drafts it replaces are no longer needed (in case "done" was missed). */
  clearDrafts(): void {
    this._drafts.set([]);
  }
}

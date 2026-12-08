import { Component, computed, effect, inject } from '@angular/core';
import { toSignal } from '@angular/core/rxjs-interop';
import { MatButtonModule } from '@angular/material/button';
import { MatIconModule } from '@angular/material/icon';
import { MatTooltipModule } from '@angular/material/tooltip';
import { NavigationEnd, Router } from '@angular/router';
import { filter, map } from 'rxjs';
import { BotFace } from '../../shared/bot-face';
import { DmPage } from '../dm/dm-page';
import { DmStore } from '../dm/dm-store';
import { AssistantStore } from './assistant-store';
import { AssistantWidget } from './assistant-widget';

/**
 * SmartBot's round button in the bottom-right corner, and the floating chat it opens. The chat is
 * the normal SmartBot conversation (DmPage, embedded); "Open as a full chat" moves it to its page.
 * On phones the button is in the top bar instead (see the Shell) and the chat fills the screen.
 */
@Component({
  selector: 'app-assistant-launcher',
  imports: [BotFace, DmPage, MatButtonModule, MatIconModule, MatTooltipModule],
  templateUrl: './assistant-launcher.html',
  styleUrl: './assistant-launcher.scss',
})
export class AssistantLauncher {
  protected readonly widget = inject(AssistantWidget);
  protected readonly assistant = inject(AssistantStore);
  private readonly dms = inject(DmStore);
  private readonly router = inject(Router);

  private readonly url = toSignal(
    this.router.events.pipe(
      filter((event) => event instanceof NavigationEnd),
      map((event) => event.urlAfterRedirects),
    ),
    { initialValue: this.router.url },
  );

  protected readonly botId = computed(() => this.assistant.botId());
  /** SmartBot's full-page chat is already on screen: no need for the floating one. */
  private readonly onBotPage = computed(() => this.url().split('?')[0] === `/dm/${this.botId()}`);
  protected readonly available = computed(() => !!this.assistant.info() && !this.onBotPage());
  protected readonly unread = computed(() => {
    const id = this.botId();
    return id === null ? 0 : this.dms.unreadFor(id);
  });

  /** Under SmartBot's name in the panel. */
  protected readonly status = computed(() => {
    const info = this.assistant.info();
    if (!info?.connected) {
      return 'Not connected to an AI model yet';
    }
    return `${this.assistant.remaining()} of ${info.dailyLimit} questions left today`;
  });

  constructor() {
    effect(() => {
      if (this.onBotPage()) {
        this.widget.close();
      }
    });
  }

  protected expand(): void {
    const id = this.botId();
    if (id !== null) {
      this.widget.close();
      void this.router.navigate(['/dm', id]);
    }
  }

  /** Esc closes the chat, unless something inside used it (e.g. cancelling an edit). */
  protected onEscape(event: Event): void {
    if (!event.defaultPrevented) {
      this.widget.close();
    }
  }
}

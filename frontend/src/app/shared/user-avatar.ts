import { Component, computed, input, linkedSignal } from '@angular/core';
import { avatarHue, initials } from '../core/ui/avatar';
import { fileUrl } from '../core/ui/files';
import { BotFace } from './bot-face';

/**
 * A round avatar: the user's photo when they have one, otherwise their initials on a colour that
 * stays the same for each name (SmartBot's robot face for the AI assistant). The host element carries the global `.avatar` class, so pages can
 * size it with their own CSS exactly like the plain initials avatars.
 */
@Component({
  selector: 'app-avatar',
  imports: [BotFace],
  template: `
    @if (src(); as url) {
      <img [src]="url" alt="" (error)="failed.set(true)" />
    } @else if (bot()) {
      <app-bot-face />
    } @else {
      {{ letters() }}
    }
  `,
  styles: `
    app-bot-face {
      width: 100%;
      height: 100%;
      background: none;
    }

    img {
      display: block;
      width: 100%;
      height: 100%;
      border-radius: 50%;
      object-fit: cover;
    }
  `,
  host: {
    class: 'avatar',
    '[class.has-photo]': '!!src()',
    '[class.is-bot]': 'bot()',
    '[style.--hue]': 'bot() ? 190 : hue()',
    'aria-hidden': 'true',
  },
})
export class UserAvatar {
  readonly name = input<string | null | undefined>('');
  /** Signed, relative avatar URL from the API. */
  readonly url = input<string | null | undefined>(null);
  /** SmartBot: a robot instead of initials. */
  readonly bot = input(false);

  /** An expired link or a deleted photo falls back to initials; a new URL tries again. */
  protected readonly failed = linkedSignal({ source: this.url, computation: () => false });
  protected readonly src = computed(() => (this.failed() ? null : fileUrl(this.url())));
  protected readonly letters = computed(() => initials(this.name()));
  protected readonly hue = computed(() => avatarHue(this.name()));
}

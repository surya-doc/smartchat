import { Component, input } from '@angular/core';

/**
 * The "Alice is typing…" line under a conversation. It keeps its height when empty, so the
 * messages above don't jump when it appears.
 */
@Component({
  selector: 'app-typing-indicator',
  template: `
    @if (text(); as label) {
      <span class="typing-dots" aria-hidden="true"><span></span><span></span><span></span></span>
      {{ label }}
    }
  `,
  styleUrl: './typing-indicator.scss',
  host: { 'aria-live': 'polite' },
})
export class TypingIndicator {
  /** e.g. "Alice is typing…"; null hides it. */
  readonly text = input<string | null>(null);
}

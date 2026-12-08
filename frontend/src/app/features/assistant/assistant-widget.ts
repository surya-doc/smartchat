import { Injectable, signal } from '@angular/core';

/**
 * The floating SmartBot chat: whether it's open, and a question waiting to go in its message box
 * (from the home page's ideas). Provided by the Shell, so any page can open it.
 */
@Injectable()
export class AssistantWidget {
  private readonly _open = signal(false);
  private readonly _prompt = signal<string | null>(null);

  readonly isOpen = this._open.asReadonly();
  readonly prompt = this._prompt.asReadonly();

  /** Opens the chat, optionally with a question typed in, ready to send. */
  open(prompt?: string): void {
    if (prompt) {
      this._prompt.set(prompt);
    }
    this._open.set(true);
  }

  close(): void {
    this._open.set(false);
    this._prompt.set(null);
  }

  toggle(): void {
    if (this._open()) {
      this.close();
    } else {
      this.open();
    }
  }

  /** The question is in the message box now. */
  promptUsed(): void {
    this._prompt.set(null);
  }
}

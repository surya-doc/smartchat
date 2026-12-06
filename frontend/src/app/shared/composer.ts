import { TextFieldModule } from '@angular/cdk/text-field';
import { Component, DestroyRef, ElementRef, inject, input, output, viewChild } from '@angular/core';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { FormControl, ReactiveFormsModule, Validators } from '@angular/forms';
import { MatButtonModule } from '@angular/material/button';
import { MatIconModule } from '@angular/material/icon';

const MAX_MESSAGE_LENGTH = 4000; // MessageLimits.MAX_CONTENT_LENGTH on the backend
const TYPING_RESEND_MS = 3000; // while the user keeps typing, say so again every 3 s
const TYPING_IDLE_MS = 4000; // no keystroke for 4 s: "stopped typing"

/** Shown above the box while replying to a message. */
export interface ReplyTarget {
  username: string;
  content: string;
}

/**
 * The message box used by rooms and direct messages. Enter sends, Shift+Enter adds a line.
 * The parent does the sending and calls `reset()` once it succeeded, so a failed send keeps the text.
 * `typing` reports true while the user is typing (repeated every few seconds) and false when they stop.
 */
@Component({
  selector: 'app-composer',
  imports: [ReactiveFormsModule, TextFieldModule, MatButtonModule, MatIconModule],
  templateUrl: './composer.html',
  styleUrl: './composer.scss',
})
export class Composer {
  readonly placeholder = input('Write a message');
  readonly sending = input(false);
  readonly replyTo = input<ReplyTarget | null>(null);

  readonly send = output<string>();
  readonly typing = output<boolean>();
  readonly cancelReply = output<void>();

  protected readonly draft = new FormControl('', {
    nonNullable: true,
    validators: Validators.maxLength(MAX_MESSAGE_LENGTH),
  });
  protected readonly maxLength = MAX_MESSAGE_LENGTH;

  private readonly textarea = viewChild<ElementRef<HTMLTextAreaElement>>('box');
  private typingSentAt = 0;
  private isTyping = false;
  private idleTimer?: ReturnType<typeof setTimeout>;

  constructor() {
    this.draft.valueChanges.pipe(takeUntilDestroyed()).subscribe((value) => this.onChange(value));
    inject(DestroyRef).onDestroy(() => this.stopTyping());
  }

  /** Clears the box after a successful send (and says we stopped typing). */
  reset(): void {
    this.draft.reset();
    this.stopTyping();
  }

  focus(): void {
    this.textarea()?.nativeElement.focus();
  }

  protected onKeydown(event: KeyboardEvent): void {
    if (event.key === 'Enter' && !event.shiftKey && !event.isComposing) {
      event.preventDefault();
      this.submit();
    } else if (event.key === 'Escape' && this.replyTo()) {
      this.cancelReply.emit();
    }
  }

  /**
   * The send button submits the form. Without NgForm or [formGroup] on it, Angular doesn't cancel
   * the browser's own submit (and never fires ngSubmit), so the page would reload.
   */
  protected onSubmit(event: Event): void {
    event.preventDefault();
    this.submit();
    this.focus(); // clicking moved focus to the send button, which is now disabled
  }

  protected submit(): void {
    const content = this.draft.value.trim();
    if (content && this.draft.valid && !this.sending()) {
      this.send.emit(content);
    }
  }

  private onChange(value: string): void {
    if (!value.trim()) {
      this.stopTyping();
      return;
    }
    if (Date.now() - this.typingSentAt > TYPING_RESEND_MS) {
      this.isTyping = true;
      this.typingSentAt = Date.now();
      this.typing.emit(true);
    }
    clearTimeout(this.idleTimer);
    this.idleTimer = setTimeout(() => this.stopTyping(), TYPING_IDLE_MS);
  }

  private stopTyping(): void {
    clearTimeout(this.idleTimer);
    this.typingSentAt = 0;
    if (this.isTyping) {
      this.isTyping = false;
      this.typing.emit(false);
    }
  }
}

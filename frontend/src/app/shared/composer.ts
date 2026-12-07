import { TextFieldModule } from '@angular/cdk/text-field';
import { HttpEventType } from '@angular/common/http';
import {
  Component,
  DestroyRef,
  ElementRef,
  computed,
  inject,
  input,
  output,
  signal,
  viewChild,
} from '@angular/core';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { FormControl, ReactiveFormsModule, Validators } from '@angular/forms';
import { MatButtonModule } from '@angular/material/button';
import { MatIconModule } from '@angular/material/icon';
import { MatProgressBarModule } from '@angular/material/progress-bar';
import { MatTooltipModule } from '@angular/material/tooltip';
import { Subscription } from 'rxjs';
import { FilesApi } from '../core/api/files-api';
import { Attachment } from '../core/api/models';
import { problemMessage } from '../core/http/problem-detail';
import { fileIcon, formatBytes } from '../core/ui/files';

const MAX_MESSAGE_LENGTH = 4000; // MessageLimits.MAX_CONTENT_LENGTH on the backend
const TYPING_RESEND_MS = 3000; // while the user keeps typing, say so again every 3 s
const TYPING_IDLE_MS = 4000; // no keystroke for 4 s: "stopped typing"

/** The file types the server accepts (it checks the bytes; this only filters the file picker). */
export const ACCEPTED_FILES = 'image/*,.pdf,.docx,.xlsx,.pptx,.zip,.txt,.md,.csv,.log,.json';

/** Shown above the box while replying to a message. */
export interface ReplyTarget {
  username: string;
  content: string;
}

/** What the composer asks the page to send: text, an uploaded file, or both. */
export interface ComposerMessage {
  content: string;
  attachmentId: number | null;
}

/** A file being uploaded (or uploaded) to attach to the next message. */
interface PendingFile {
  name: string;
  size: number;
  type: string;
  /** Local preview for images, revoked when the file is removed or sent. */
  previewUrl: string | null;
  /** 0-100 while uploading. */
  progress: number;
  attachment: Attachment | null;
  error: string | null;
}

/**
 * The message box used by rooms and direct messages. Enter sends, Shift+Enter adds a line.
 * Files can be attached with the paperclip, pasted (screenshots) or dropped on the box; they upload
 * straight away so sending is instant. The parent does the sending and calls `reset()` once it
 * succeeded, so a failed send keeps the text and the file.
 * `typing` reports true while the user is typing (repeated every few seconds) and false when they stop.
 */
@Component({
  selector: 'app-composer',
  imports: [
    ReactiveFormsModule,
    TextFieldModule,
    MatButtonModule,
    MatIconModule,
    MatProgressBarModule,
    MatTooltipModule,
  ],
  templateUrl: './composer.html',
  styleUrl: './composer.scss',
})
export class Composer {
  private readonly files = inject(FilesApi);

  readonly placeholder = input('Write a message');
  readonly sending = input(false);
  readonly replyTo = input<ReplyTarget | null>(null);
  /** The user's upload limit, checked before uploading so a too-big file fails at once. */
  readonly maxFileBytes = input<number | null>(null);

  readonly send = output<ComposerMessage>();
  readonly typing = output<boolean>();
  readonly cancelReply = output<void>();

  protected readonly draft = new FormControl('', {
    nonNullable: true,
    validators: Validators.maxLength(MAX_MESSAGE_LENGTH),
  });
  protected readonly maxLength = MAX_MESSAGE_LENGTH;
  protected readonly accepted = ACCEPTED_FILES;
  protected readonly fileIcon = fileIcon;
  protected readonly formatBytes = formatBytes;

  protected readonly pending = signal<PendingFile | null>(null);
  protected readonly dragging = signal(false);
  private readonly text = signal('');
  protected readonly uploading = computed(() => {
    const file = this.pending();
    return !!file && !file.attachment && !file.error;
  });
  /** Text, or a finished upload, and nothing still uploading. */
  protected readonly canSend = computed(() => {
    const file = this.pending();
    if (this.sending() || this.uploading() || file?.error) {
      return false;
    }
    return !!this.text().trim() || !!file?.attachment;
  });

  private readonly textarea = viewChild<ElementRef<HTMLTextAreaElement>>('box');
  private readonly fileInput = viewChild<ElementRef<HTMLInputElement>>('fileInput');
  private uploadSubscription?: Subscription;
  private typingSentAt = 0;
  private isTyping = false;
  private idleTimer?: ReturnType<typeof setTimeout>;

  constructor() {
    this.draft.valueChanges.pipe(takeUntilDestroyed()).subscribe((value) => {
      this.text.set(value);
      this.onChange(value);
    });
    inject(DestroyRef).onDestroy(() => {
      this.stopTyping();
      this.removeFile();
    });
  }

  /** Clears the box and the attached file after a successful send (and says we stopped typing). */
  reset(): void {
    this.draft.reset();
    this.stopTyping();
    this.clearFile();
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
    if (!this.canSend() || this.draft.invalid) {
      return;
    }
    this.send.emit({
      content: this.draft.value.trim(),
      attachmentId: this.pending()?.attachment?.id ?? null,
    });
  }

  // ---------- files ----------

  protected chooseFile(): void {
    this.fileInput()?.nativeElement.click();
  }

  protected onFileChosen(event: Event): void {
    const input = event.target as HTMLInputElement;
    const file = input.files?.[0];
    input.value = ''; // choosing the same file again should fire "change" again
    if (file) {
      this.attach(file);
    }
  }

  /** Pasting a screenshot attaches it; pasting text works as usual. */
  protected onPaste(event: ClipboardEvent): void {
    const file = event.clipboardData?.files?.[0];
    if (file) {
      event.preventDefault();
      this.attach(file);
    }
  }

  protected onDragOver(event: DragEvent): void {
    if (event.dataTransfer?.types.includes('Files')) {
      event.preventDefault();
      this.dragging.set(true);
    }
  }

  protected onDrop(event: DragEvent): void {
    this.dragging.set(false);
    const file = event.dataTransfer?.files?.[0];
    if (file) {
      event.preventDefault();
      this.attach(file);
    }
  }

  /** Uploads at once, replacing any file already attached. */
  attach(file: File): void {
    this.clearFile();
    const pending: PendingFile = {
      name: file.name || 'pasted image',
      size: file.size,
      type: file.type,
      previewUrl: file.type.startsWith('image/') ? URL.createObjectURL(file) : null,
      progress: 0,
      attachment: null,
      error: null,
    };
    const limit = this.maxFileBytes();
    if (limit && file.size > limit) {
      this.pending.set({
        ...pending,
        error: `Too large. Files can be up to ${formatBytes(limit)}.`,
      });
      return;
    }
    this.pending.set(pending);

    this.uploadSubscription = this.files.upload(file).subscribe({
      next: (event) => {
        if (event.type === HttpEventType.UploadProgress && event.total) {
          const progress = Math.round((100 * event.loaded) / event.total);
          this.pending.update((current) => current && { ...current, progress });
        } else if (event.type === HttpEventType.Response && event.body) {
          const attachment = event.body;
          this.pending.update((current) => current && { ...current, progress: 100, attachment });
        }
      },
      error: (error: unknown) => {
        this.pending.update((current) => current && { ...current, error: problemMessage(error) });
      },
    });
  }

  /** The X on the file chip: cancels an upload in progress too. */
  protected removeFile(): void {
    this.clearFile();
    this.focus();
  }

  private clearFile(): void {
    this.uploadSubscription?.unsubscribe();
    const previewUrl = this.pending()?.previewUrl;
    if (previewUrl) {
      URL.revokeObjectURL(previewUrl);
    }
    this.pending.set(null);
  }

  // ---------- typing ----------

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

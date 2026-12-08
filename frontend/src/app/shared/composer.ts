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
import { MatMenuModule } from '@angular/material/menu';
import { MatProgressBarModule } from '@angular/material/progress-bar';
import { MatTooltipModule } from '@angular/material/tooltip';
import { EMPTY, Observable, Subscription, switchMap } from 'rxjs';
import { ConversionsApi } from '../core/api/conversions-api';
import { FilesApi } from '../core/api/files-api';
import { Attachment, ConversionJob, ConversionQuality, ConversionTarget } from '../core/api/models';
import { problemMessage } from '../core/http/problem-detail';
import { RealtimeService } from '../core/realtime/realtime.service';
import { fileIcon, fileUrl, formatBytes } from '../core/ui/files';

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

/** One preset in a format's submenu, e.g. "Small file (up to 1280 px)". */
export interface ConversionChoice {
  label: string;
  hint: string | null;
  maxDimension: number | null;
  quality: ConversionQuality | null;
}

/** Size and quality presets for a format; an empty list means it converts with one click. */
export function conversionChoices(target: ConversionTarget): ConversionChoice[] {
  if (target.quality) {
    return [
      { label: 'Best quality', hint: 'original size', maxDimension: null, quality: 'high' },
      { label: 'Balanced', hint: 'up to 1920 px', maxDimension: 1920, quality: 'high' },
      { label: 'Small file', hint: 'up to 1280 px', maxDimension: 1280, quality: 'medium' },
      { label: 'Smallest', hint: 'up to 800 px', maxDimension: 800, quality: 'low' },
    ];
  }
  if (target.resize) {
    return [
      { label: 'Original size', hint: null, maxDimension: null, quality: null },
      { label: 'Large', hint: 'up to 2048 px', maxDimension: 2048, quality: null },
      { label: 'Medium', hint: 'up to 1280 px', maxDimension: 1280, quality: null },
      { label: 'Small', hint: 'up to 640 px', maxDimension: 640, quality: null },
    ];
  }
  return [];
}

/** What the chip shows for one version of the file (the upload, or a conversion of it). */
interface FileVersion {
  name: string;
  size: number;
  type: string;
  /** For images: a local object URL for the upload, the signed URL for a converted file. */
  previewUrl: string | null;
  attachment: Attachment | null;
}

/** A file being uploaded (or uploaded) to attach to the next message. */
interface PendingFile extends FileVersion {
  /** 0-100 while uploading. */
  progress: number;
  /** The upload failed: nothing can be sent. */
  error: string | null;
  /** What the upload can be converted to (asked once it's uploaded). */
  targets: ConversionTarget[];
  /** The format being converted to, e.g. "JPEG image", while converting. */
  converting: string | null;
  /** The upload as it was before converting (so Undo can go back); null if not converted. */
  original: FileVersion | null;
  /** The last conversion failed; the current file can still be sent. */
  conversionError: string | null;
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
    MatMenuModule,
    MatProgressBarModule,
    MatTooltipModule,
  ],
  templateUrl: './composer.html',
  styleUrl: './composer.scss',
})
export class Composer {
  private readonly files = inject(FilesApi);
  private readonly conversions = inject(ConversionsApi);
  /** Conversion results are pushed here; without a connection (e.g. in tests) they're polled. */
  private readonly liveConversions: Observable<ConversionJob> =
    inject(RealtimeService, { optional: true })?.watch<ConversionJob>('/user/queue/conversions') ??
    EMPTY;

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
  protected readonly choicesFor = conversionChoices;

  protected readonly pending = signal<PendingFile | null>(null);
  protected readonly dragging = signal(false);
  private readonly text = signal('');
  /** Uploading, or converting: either way the file isn't ready to send yet. */
  protected readonly uploading = computed(() => {
    const file = this.pending();
    return !!file && ((!file.attachment && !file.error) || !!file.converting);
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
  private conversionSubscription?: Subscription;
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

  /** Puts text in the box (a suggested question), replacing what was there, and focuses it. */
  prefill(text: string): void {
    this.draft.setValue(text);
    this.focus();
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
      targets: [],
      converting: null,
      original: null,
      conversionError: null,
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
          // The server's detected type and size are the truth (the browser may not know the type).
          this.pending.update(
            (current) =>
              current && {
                ...current,
                progress: 100,
                attachment,
                type: attachment.contentType,
                size: attachment.size,
              },
          );
          this.loadTargets(attachment.id);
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
    this.conversionSubscription?.unsubscribe();
    const file = this.pending();
    for (const url of [file?.previewUrl, file?.original?.previewUrl]) {
      if (url?.startsWith('blob:')) {
        URL.revokeObjectURL(url);
      }
    }
    this.pending.set(null);
  }

  // ---------- converting ----------

  private loadTargets(fileId: number): void {
    this.conversions.targets(fileId).subscribe({
      next: (targets) => {
        this.pending.update((current) =>
          current?.attachment?.id === fileId ? { ...current, targets } : current,
        );
      },
      error: () => undefined, // no Convert button, nothing else lost
    });
  }

  /**
   * Converts the uploaded file (always the original upload, so converting twice doesn't lose
   * quality) and, when done, attaches the result instead. The original stays for Undo.
   */
  protected convert(target: ConversionTarget, choice: ConversionChoice | null): void {
    const file = this.pending();
    const source = file?.original?.attachment ?? file?.attachment;
    if (!file || !source || file.converting) {
      return;
    }
    this.pending.set({ ...file, converting: target.label, conversionError: null });

    this.conversionSubscription?.unsubscribe();
    this.conversionSubscription = this.conversions
      .start(source.id, {
        target: target.format,
        maxDimension: choice?.maxDimension ?? null,
        quality: choice?.quality ?? null,
      })
      .pipe(switchMap((job) => this.conversions.follow(job, this.liveConversions)))
      .subscribe({
        next: (job) => {
          if (job.status === 'DONE' && job.result) {
            this.useConverted(job.result);
          } else {
            this.conversionFailed(job.error ?? "This file couldn't be converted.");
          }
        },
        error: (error: unknown) => this.conversionFailed(problemMessage(error)),
      });
  }

  /** Puts the original upload back. */
  protected undoConversion(): void {
    const file = this.pending();
    if (!file?.original || file.converting) {
      return;
    }
    this.pending.set({ ...file, ...file.original, original: null, conversionError: null });
  }

  private useConverted(result: Attachment): void {
    this.pending.update((current) => {
      if (!current) {
        return current;
      }
      const original: FileVersion = current.original ?? {
        name: current.name,
        size: current.size,
        type: current.type,
        previewUrl: current.previewUrl,
        attachment: current.attachment,
      };
      return {
        ...current,
        name: result.name,
        size: result.size,
        type: result.contentType,
        previewUrl: result.image ? fileUrl(result.url) : null,
        attachment: result,
        original,
        converting: null,
        conversionError: null,
      };
    });
  }

  private conversionFailed(message: string): void {
    this.pending.update(
      (current) => current && { ...current, converting: null, conversionError: message },
    );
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

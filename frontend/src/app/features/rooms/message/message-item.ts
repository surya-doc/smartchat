import { TextFieldModule } from '@angular/cdk/text-field';
import { DatePipe, KeyValuePipe } from '@angular/common';
import {
  Component,
  ElementRef,
  Injector,
  afterNextRender,
  computed,
  inject,
  input,
  output,
  signal,
  viewChild,
} from '@angular/core';
import { FormControl, ReactiveFormsModule, Validators } from '@angular/forms';
import { MatButtonModule } from '@angular/material/button';
import { MatIconModule } from '@angular/material/icon';
import { MatMenuModule } from '@angular/material/menu';
import { MatTooltipModule } from '@angular/material/tooltip';
import { ChatMessage } from '../../../core/api/models';
import { avatarHue } from '../../../core/ui/avatar';
import { fileIcon, fileUrl, formatBytes } from '../../../core/ui/files';
import { MarkdownView } from '../../../shared/markdown';
import { UserAvatar } from '../../../shared/user-avatar';
import { MessageItem as Item } from '../message-list';

export const QUICK_REACTIONS = ['👍', '❤️', '😂', '🎉', '😮', '😢'];
const MAX_MESSAGE_LENGTH = 4000;

/**
 * One message in a list: avatar, name, time, text, reply quote and reactions, plus a small
 * toolbar (react, reply, edit, delete) that appears on hover or focus. It only reports what the
 * user wants to do; the page makes the API calls.
 */
@Component({
  selector: 'app-message-item',
  imports: [
    DatePipe,
    KeyValuePipe,
    ReactiveFormsModule,
    TextFieldModule,
    MatButtonModule,
    MatIconModule,
    MatMenuModule,
    MatTooltipModule,
    MarkdownView,
    UserAvatar,
  ],
  templateUrl: './message-item.html',
  styleUrl: './message-item.scss',
})
export class MessageItemComponent {
  readonly item = input.required<Item>();
  /** The signed-in user's name, to decide what they may edit or delete. */
  readonly me = input<string | undefined>();
  /** Room admins may delete other people's messages. */
  readonly canModerate = input(false);
  readonly online = input(false);

  readonly reply = output<ChatMessage>();
  readonly react = output<{ message: ChatMessage; emoji: string }>();
  readonly edit = output<{ message: ChatMessage; content: string }>();
  readonly remove = output<ChatMessage>();
  /** The sender's name or avatar was clicked: show their profile. */
  readonly viewProfile = output<number>();

  protected readonly message = computed(() => this.item().message);
  protected readonly mine = computed(() => this.message().senderUsername === this.me());
  /** The sender's name in their avatar colour. */
  protected readonly senderHue = computed(() => avatarHue(this.message().senderUsername));
  /** SmartBot's answers are Markdown and get an "AI" badge. */
  protected readonly isBot = computed(() => this.message().senderType === 'BOT');
  protected readonly copied = signal(false);
  protected readonly editing = signal(false);
  protected readonly editDraft = new FormControl('', {
    nonNullable: true,
    validators: [Validators.required, Validators.maxLength(MAX_MESSAGE_LENGTH)],
  });

  private readonly injector = inject(Injector);
  private readonly editBox = viewChild<ElementRef<HTMLTextAreaElement>>('editBox');

  protected readonly quickReactions = QUICK_REACTIONS;
  protected readonly fileUrl = fileUrl;
  protected readonly fileIcon = fileIcon;
  protected readonly formatBytes = formatBytes;

  /** Shown inline at most 320 x 240, keeping the aspect ratio, so the list doesn't jump while it loads. */
  protected readonly imageSize = computed(() => {
    const attachment = this.message().attachment;
    if (!attachment?.width || !attachment.height) {
      return null;
    }
    const scale = Math.min(1, 320 / attachment.width, 240 / attachment.height);
    return {
      width: Math.round(attachment.width * scale),
      height: Math.round(attachment.height * scale),
    };
  });

  protected openProfile(): void {
    const senderId = this.message().senderId;
    if (senderId) {
      this.viewProfile.emit(senderId);
    }
  }

  /** Copies an answer's text (the Markdown source, which pastes well anywhere). */
  protected copy(): void {
    void navigator.clipboard?.writeText(this.message().content).then(() => {
      this.copied.set(true);
      setTimeout(() => this.copied.set(false), 2000);
    });
  }

  protected startEdit(): void {
    this.editDraft.setValue(this.message().content);
    this.editing.set(true);
    // Once the box is on screen, put the cursor at the end of the text.
    afterNextRender(
      () => {
        const box = this.editBox()?.nativeElement;
        box?.focus();
        box?.setSelectionRange(box.value.length, box.value.length);
      },
      { injector: this.injector },
    );
  }

  protected cancelEdit(): void {
    this.editing.set(false);
  }

  protected saveEdit(): void {
    const content = this.editDraft.value.trim();
    if (!content || this.editDraft.invalid) {
      return;
    }
    if (content !== this.message().content) {
      this.edit.emit({ message: this.message(), content });
    }
    this.editing.set(false);
  }

  /** Enter saves, Shift+Enter adds a line, Escape cancels. */
  protected onEditKeydown(event: KeyboardEvent): void {
    if (event.key === 'Escape') {
      event.preventDefault();
      this.cancelEdit();
    } else if (event.key === 'Enter' && !event.shiftKey && !event.isComposing) {
      event.preventDefault();
      this.saveEdit();
    }
  }
}

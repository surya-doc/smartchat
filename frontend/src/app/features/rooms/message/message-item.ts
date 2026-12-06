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
import { avatarHue, initials } from '../../../core/ui/avatar';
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
  /** False for direct messages, which have no reactions, replies or editing. */
  readonly actions = input(true);

  readonly reply = output<ChatMessage>();
  readonly react = output<{ message: ChatMessage; emoji: string }>();
  readonly edit = output<{ message: ChatMessage; content: string }>();
  readonly remove = output<ChatMessage>();

  protected readonly message = computed(() => this.item().message);
  protected readonly mine = computed(() => this.message().senderUsername === this.me());
  protected readonly editing = signal(false);
  protected readonly editDraft = new FormControl('', {
    nonNullable: true,
    validators: [Validators.required, Validators.maxLength(MAX_MESSAGE_LENGTH)],
  });

  private readonly injector = inject(Injector);
  private readonly editBox = viewChild<ElementRef<HTMLTextAreaElement>>('editBox');

  protected readonly quickReactions = QUICK_REACTIONS;
  protected readonly initials = initials;
  protected readonly avatarHue = avatarHue;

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

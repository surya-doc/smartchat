import { Component, computed, inject, input, output } from '@angular/core';
import { MatIconModule } from '@angular/material/icon';
import { ChatMessage } from '../core/api/models';
import { fileIcon, fileUrl, formatBytes } from '../core/ui/files';
import { PresenceStore } from '../features/presence/presence-store';
import { UserAvatar } from './user-avatar';

/**
 * The panel beside a conversation on wide screens: the page's own "about" card (projected), then
 * who has been talking and the files shared, both taken from the messages already loaded.
 */
@Component({
  selector: 'app-chat-details',
  imports: [MatIconModule, UserAvatar],
  host: { class: 'chat-details', role: 'complementary' },
  template: `
    <ng-content />

    @if (showPeople() && people().length) {
      <section>
        <h3>Talking here</h3>
        <ul class="people">
          @for (person of people(); track person.username) {
            <li>
              <button type="button" (click)="viewProfile.emit(person.id)">
                <span class="avatar-wrap" aria-hidden="true">
                  <app-avatar
                    [name]="person.username"
                    [url]="person.avatarUrl"
                    [bot]="person.bot"
                  />
                  @if (presence.isOnline(person.username)) {
                    <span class="online-dot"></span>
                  }
                </span>
                <span class="name">{{ person.username }}</span>
                <span class="state">{{
                  person.bot ? 'AI' : presence.isOnline(person.username) ? 'Online' : ''
                }}</span>
              </button>
            </li>
          }
        </ul>
      </section>
    }

    <section>
      <h3>Shared files</h3>
      @for (file of files(); track file.id) {
        <a class="file" [href]="fileUrl(file.url)" [attr.download]="file.name">
          <span class="file-icon" aria-hidden="true"
            ><mat-icon>{{ fileIcon(file.contentType) }}</mat-icon></span
          >
          <span class="file-text">
            <span class="file-name">{{ file.name }}</span>
            <span class="file-size">{{ formatBytes(file.size) }}</span>
          </span>
        </a>
      } @empty {
        <p class="none">Files sent here show up in this list.</p>
      }
    </section>
  `,
  styleUrl: './chat-details.scss',
})
export class ChatDetails {
  protected readonly presence = inject(PresenceStore);

  /** The conversation's loaded messages, oldest first. */
  readonly messages = input.required<ChatMessage[]>();
  /** The signed-in user, left out of the people list. */
  readonly me = input<string | null | undefined>();
  /** A one-to-one chat already shows the other person in its about card. */
  readonly showPeople = input(true);
  readonly viewProfile = output<number>();

  protected readonly fileUrl = fileUrl;
  protected readonly fileIcon = fileIcon;
  protected readonly formatBytes = formatBytes;

  /** Everyone who wrote in the loaded messages, most recent first. */
  protected readonly people = computed(() => {
    const seen = new Map<
      string,
      { id: number; username: string; avatarUrl: string | null; bot: boolean }
    >();
    for (const message of [...this.messages()].reverse()) {
      const name = message.senderUsername;
      if (name !== this.me() && message.senderId != null && !seen.has(name)) {
        seen.set(name, {
          id: message.senderId,
          username: name,
          avatarUrl: message.senderAvatarUrl ?? null,
          bot: message.senderType === 'BOT',
        });
      }
    }
    return [...seen.values()].slice(0, 8);
  });

  /** Newest first. */
  protected readonly files = computed(() =>
    this.messages()
      .filter((message) => message.attachment && !message.isDeleted)
      .map((message) => message.attachment!)
      .reverse()
      .slice(0, 8),
  );
}

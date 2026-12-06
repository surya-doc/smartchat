import { HttpClient } from '@angular/common/http';
import { Injectable, inject } from '@angular/core';
import { Observable } from 'rxjs';
import { apiUrl } from './api-url';
import { ChatMessage } from './models';

/**
 * Changes to an existing message. Each call returns the updated message, and the server also
 * broadcasts it to the room, so every open window shows the change.
 */
@Injectable({ providedIn: 'root' })
export class MessagesApi {
  private readonly http = inject(HttpClient);
  private readonly baseUrl = apiUrl('/api/messages');

  edit(messageId: number, content: string): Observable<ChatMessage> {
    return this.http.put<ChatMessage>(`${this.baseUrl}/${messageId}`, { content });
  }

  delete(messageId: number): Observable<ChatMessage> {
    return this.http.delete<ChatMessage>(`${this.baseUrl}/${messageId}`);
  }

  /** Adds the reaction, or removes it if this user already reacted with that emoji. */
  toggleReaction(messageId: number, emoji: string): Observable<ChatMessage> {
    return this.http.post<ChatMessage>(`${this.baseUrl}/${messageId}/reactions`, { emoji });
  }
}

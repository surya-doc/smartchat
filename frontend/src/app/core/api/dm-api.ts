import { HttpClient } from '@angular/common/http';
import { Injectable, inject } from '@angular/core';
import { Observable } from 'rxjs';
import { skipErrorToast } from '../http/http-context';
import { apiUrl } from './api-url';
import { Conversation, DirectMessage } from './models';

@Injectable({ providedIn: 'root' })
export class DmApi {
  private readonly http = inject(HttpClient);
  private readonly baseUrl = apiUrl('/api/dm');

  /** Everyone the user has talked to, most recent first. */
  conversations(): Observable<Conversation[]> {
    return this.http.get<Conversation[]>(this.baseUrl);
  }

  /**
   * One page (50) of the conversation, newest first; `before` (a message id) fetches the page
   * of older messages. quiet: the caller shows the error itself.
   */
  history(
    userId: number,
    options: { quiet?: boolean; before?: number } = {},
  ): Observable<DirectMessage[]> {
    return this.http.get<DirectMessage[]>(`${this.baseUrl}/${userId}`, {
      context: options.quiet ? skipErrorToast() : undefined,
      params: options.before ? { before: options.before } : {},
    });
  }

  search(userId: number, query: string): Observable<DirectMessage[]> {
    return this.http.get<DirectMessage[]>(`${this.baseUrl}/${userId}/search`, {
      params: { q: query },
      context: skipErrorToast(),
    });
  }

  /** Text, a file (`attachmentId` from FilesApi.upload), or both. */
  send(
    receiverId: number,
    content: string,
    replyToId?: number | null,
    attachmentId?: number | null,
  ): Observable<DirectMessage> {
    return this.http.post<DirectMessage>(this.baseUrl, {
      receiverId,
      content,
      replyToId: replyToId ?? null,
      attachmentId: attachmentId ?? null,
    });
  }

  markRead(userId: number): Observable<void> {
    return this.http.post<void>(`${this.baseUrl}/${userId}/read`, null, {
      context: skipErrorToast(),
    });
  }

  // Each change returns the updated message; the server also pushes it to both people.

  edit(messageId: number, content: string): Observable<DirectMessage> {
    return this.http.put<DirectMessage>(`${this.baseUrl}/messages/${messageId}`, { content });
  }

  delete(messageId: number): Observable<DirectMessage> {
    return this.http.delete<DirectMessage>(`${this.baseUrl}/messages/${messageId}`);
  }

  /** Adds the reaction, or removes it if this user already reacted with that emoji. */
  toggleReaction(messageId: number, emoji: string): Observable<DirectMessage> {
    return this.http.post<DirectMessage>(`${this.baseUrl}/messages/${messageId}/reactions`, {
      emoji,
    });
  }
}

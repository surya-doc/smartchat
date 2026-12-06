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

  /** The whole conversation with one user, oldest first. */
  history(userId: number): Observable<DirectMessage[]> {
    return this.http.get<DirectMessage[]>(`${this.baseUrl}/${userId}`, {
      context: skipErrorToast(),
    });
  }

  send(receiverId: number, content: string): Observable<DirectMessage> {
    return this.http.post<DirectMessage>(this.baseUrl, { receiverId, content });
  }

  markRead(userId: number): Observable<void> {
    return this.http.post<void>(`${this.baseUrl}/${userId}/read`, null, {
      context: skipErrorToast(),
    });
  }
}

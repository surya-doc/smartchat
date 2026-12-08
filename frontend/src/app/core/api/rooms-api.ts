import { HttpClient, HttpContext } from '@angular/common/http';
import { Injectable, inject } from '@angular/core';
import { Observable } from 'rxjs';
import { skipErrorToast } from '../http/http-context';
import { apiUrl } from './api-url';
import {
  ChatMessage,
  CreateRoomRequest,
  InviteLink,
  JoinRequest,
  JoinRoomResponse,
  Room,
  UnreadCounts,
} from './models';

/** Thin HTTP client for /api/rooms. No state here; see RoomStore for that. */
@Injectable({ providedIn: 'root' })
export class RoomsApi {
  private readonly http = inject(HttpClient);
  private readonly baseUrl = apiUrl('/api/rooms');

  myRooms(): Observable<Room[]> {
    return this.http.get<Room[]>(`${this.baseUrl}/mine`);
  }

  publicRooms(): Observable<Room[]> {
    return this.http.get<Room[]>(this.baseUrl);
  }

  room(roomId: number, options: { quiet?: boolean } = {}): Observable<Room> {
    return this.http.get<Room>(`${this.baseUrl}/${roomId}`, { context: contextFor(options) });
  }

  create(request: CreateRoomRequest): Observable<Room> {
    return this.http.post<Room>(this.baseUrl, request, { context: skipErrorToast() });
  }

  join(roomId: number): Observable<JoinRoomResponse> {
    return this.http.post<JoinRoomResponse>(`${this.baseUrl}/${roomId}/join`, null);
  }

  /** Newest first, 50 at a time; `before` (a message id) fetches the page of older messages. */
  messages(
    roomId: number,
    options: { quiet?: boolean; before?: number } = {},
  ): Observable<ChatMessage[]> {
    return this.http.get<ChatMessage[]>(`${this.baseUrl}/${roomId}/messages`, {
      context: contextFor(options),
      params: options.before ? { before: options.before } : {},
    });
  }

  search(roomId: number, query: string): Observable<ChatMessage[]> {
    return this.http.get<ChatMessage[]>(`${this.baseUrl}/${roomId}/messages/search`, {
      params: { q: query },
      context: skipErrorToast(),
    });
  }

  unreadCounts(): Observable<UnreadCounts> {
    return this.http.get<UnreadCounts>(`${this.baseUrl}/unread`);
  }

  /** Quiet: failing to clear a badge isn't worth interrupting the user. */
  markRead(roomId: number): Observable<void> {
    return this.http.post<void>(`${this.baseUrl}/${roomId}/read`, null, {
      context: skipErrorToast(),
    });
  }

  /** Text, a file (`attachmentId` from FilesApi.upload), or both. */
  postMessage(
    roomId: number,
    content: string,
    replyToId?: number | null,
    attachmentId?: number | null,
  ): Observable<ChatMessage> {
    return this.http.post<ChatMessage>(`${this.baseUrl}/${roomId}/messages`, {
      content,
      replyToId: replyToId ?? null,
      attachmentId: attachmentId ?? null,
    });
  }

  /** Quiet: the caller decides what to show (JOINED, REQUESTED or an error message). */
  requestToJoin(roomId: number): Observable<JoinRoomResponse> {
    return this.http.post<JoinRoomResponse>(`${this.baseUrl}/${roomId}/join`, null, {
      context: skipErrorToast(),
    });
  }

  joinRequests(roomId: number): Observable<JoinRequest[]> {
    return this.http.get<JoinRequest[]>(`${this.baseUrl}/${roomId}/join-requests`, {
      context: skipErrorToast(),
    });
  }

  approveRequest(roomId: number, requestId: number): Observable<void> {
    return this.http.post<void>(
      `${this.baseUrl}/${roomId}/join-requests/${requestId}/approve`,
      null,
    );
  }

  rejectRequest(roomId: number, requestId: number): Observable<void> {
    return this.http.post<void>(
      `${this.baseUrl}/${roomId}/join-requests/${requestId}/reject`,
      null,
    );
  }

  createInvite(roomId: number): Observable<InviteLink> {
    return this.http.post<InviteLink>(`${this.baseUrl}/${roomId}/invites`, null);
  }

  acceptInvite(token: string): Observable<Room> {
    return this.http.post<Room>(`${this.baseUrl}/invites/${token}/accept`, null, {
      context: skipErrorToast(),
    });
  }
}

/** quiet: the caller shows the error itself. */
function contextFor(options: { quiet?: boolean }): HttpContext | undefined {
  return options.quiet ? skipErrorToast() : undefined;
}

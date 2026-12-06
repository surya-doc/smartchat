import { HttpClient } from '@angular/common/http';
import { Injectable, inject } from '@angular/core';
import { Observable } from 'rxjs';
import { skipErrorToast } from '../http/http-context';
import { apiUrl } from './api-url';
import { UserSummary } from './models';

@Injectable({ providedIn: 'root' })
export class UsersApi {
  private readonly http = inject(HttpClient);

  /** Usernames of everyone online right now. */
  online(): Observable<string[]> {
    return this.http.get<string[]>(apiUrl('/api/users/online'));
  }

  /** Up to 10 other users whose name contains `query`. */
  search(query: string): Observable<UserSummary[]> {
    return this.http.get<UserSummary[]>(apiUrl('/api/users/search'), { params: { q: query } });
  }

  get(userId: number): Observable<UserSummary> {
    return this.http.get<UserSummary>(apiUrl(`/api/users/${userId}`), {
      context: skipErrorToast(),
    });
  }
}

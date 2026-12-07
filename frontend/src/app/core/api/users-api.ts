import { HttpClient } from '@angular/common/http';
import { Injectable, inject } from '@angular/core';
import { Observable } from 'rxjs';
import { skipErrorToast } from '../http/http-context';
import { apiUrl } from './api-url';
import { UserProfile, UserSummary } from './models';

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

  me(): Observable<UserProfile> {
    return this.http.get<UserProfile>(apiUrl('/api/users/me'));
  }

  updateProfile(bio: string): Observable<UserProfile> {
    return this.http.put<UserProfile>(apiUrl('/api/users/me'), { bio });
  }

  uploadAvatar(file: File): Observable<UserProfile> {
    const form = new FormData();
    form.append('file', file, file.name);
    return this.http.post<UserProfile>(apiUrl('/api/users/me/avatar'), form);
  }

  removeAvatar(): Observable<UserProfile> {
    return this.http.delete<UserProfile>(apiUrl('/api/users/me/avatar'));
  }
}

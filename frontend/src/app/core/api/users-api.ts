import { HttpClient } from '@angular/common/http';
import { Injectable, inject } from '@angular/core';
import { Observable } from 'rxjs';
import { apiUrl } from './api-url';

@Injectable({ providedIn: 'root' })
export class UsersApi {
  private readonly http = inject(HttpClient);

  /** Usernames of everyone online right now. */
  online(): Observable<string[]> {
    return this.http.get<string[]>(apiUrl('/api/users/online'));
  }
}

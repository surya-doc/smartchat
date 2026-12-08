import { HttpClient } from '@angular/common/http';
import { Injectable, inject } from '@angular/core';
import { Observable } from 'rxjs';
import { skipErrorToast } from '../http/http-context';
import { apiUrl } from './api-url';
import { AssistantInfo } from './models';

@Injectable({ providedIn: 'root' })
export class AssistantApi {
  private readonly http = inject(HttpClient);

  /** Who SmartBot is (its user id) and how many of today's questions are left. */
  info(): Observable<AssistantInfo> {
    return this.http.get<AssistantInfo>(apiUrl('/api/assistant'), { context: skipErrorToast() });
  }
}

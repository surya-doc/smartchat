import { HttpClient, HttpEvent } from '@angular/common/http';
import { Injectable, inject } from '@angular/core';
import { Observable } from 'rxjs';
import { skipErrorToast } from '../http/http-context';
import { apiUrl } from './api-url';
import { Attachment } from './models';

@Injectable({ providedIn: 'root' })
export class FilesApi {
  private readonly http = inject(HttpClient);

  /**
   * Uploads a file to send in a message, reporting progress. Send the returned attachment's id as
   * `attachmentId`; a file that is never sent is deleted by the server after a day.
   */
  upload(file: File): Observable<HttpEvent<Attachment>> {
    const form = new FormData();
    form.append('file', file, file.name);
    return this.http.post<Attachment>(apiUrl('/api/files'), form, {
      reportProgress: true,
      observe: 'events',
      // The composer shows upload errors next to the file instead of as a toast.
      context: skipErrorToast(),
    });
  }
}

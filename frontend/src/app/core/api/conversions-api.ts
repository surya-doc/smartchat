import { HttpClient } from '@angular/common/http';
import { Injectable, inject } from '@angular/core';
import {
  EMPTY,
  Observable,
  catchError,
  filter,
  first,
  merge,
  of,
  switchMap,
  timeout,
  timer,
} from 'rxjs';
import { skipErrorToast } from '../http/http-context';
import { apiUrl } from './api-url';
import { ConversionJob, ConversionTarget, StartConversion } from './models';

const POLL_MS = 1500;
const GIVE_UP_MS = 120_000;

export function isFinished(job: ConversionJob): boolean {
  return job.status === 'DONE' || job.status === 'FAILED';
}

/** Converting an uploaded (not yet sent) file to another format, from the composer. */
@Injectable({ providedIn: 'root' })
export class ConversionsApi {
  private readonly http = inject(HttpClient);

  /** What this upload can be converted to; an empty list if nothing. */
  targets(fileId: number): Observable<ConversionTarget[]> {
    return this.http.get<ConversionTarget[]>(apiUrl(`/api/files/${fileId}/conversions`), {
      context: skipErrorToast(),
    });
  }

  /** Starts a conversion. The server answers at once with a PENDING job; see `follow`. */
  start(fileId: number, request: StartConversion): Observable<ConversionJob> {
    return this.http.post<ConversionJob>(apiUrl(`/api/files/${fileId}/conversions`), request, {
      // The composer shows the error next to the file instead of as a toast.
      context: skipErrorToast(),
    });
  }

  get(jobId: number): Observable<ConversionJob> {
    return this.http.get<ConversionJob>(apiUrl(`/api/conversions/${jobId}`), {
      context: skipErrorToast(),
    });
  }

  /**
   * Emits the job once it is DONE or FAILED, then completes. Takes the push from
   * /user/queue/conversions (`live`) when it arrives, and polls as a fallback, so a missed
   * WebSocket message never leaves the composer waiting forever.
   */
  follow(job: ConversionJob, live: Observable<ConversionJob> = EMPTY): Observable<ConversionJob> {
    if (isFinished(job)) {
      return of(job);
    }
    const polled = timer(POLL_MS, POLL_MS).pipe(
      switchMap(() => this.get(job.id).pipe(catchError(() => EMPTY))),
    );
    return merge(live.pipe(filter((update) => update.id === job.id)), polled).pipe(
      first(isFinished),
      timeout({
        first: GIVE_UP_MS,
        with: () =>
          of<ConversionJob>({
            ...job,
            status: 'FAILED',
            error: 'The conversion is taking too long. Try again.',
          }),
      }),
    );
  }
}

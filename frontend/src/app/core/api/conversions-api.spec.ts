import { provideHttpClient } from '@angular/common/http';
import { provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { Subject } from 'rxjs';
import { ConversionsApi } from './conversions-api';
import { ConversionJob } from './models';

describe('ConversionsApi.follow', () => {
  function job(id: number, status: ConversionJob['status']): ConversionJob {
    return {
      id,
      sourceFileId: 1,
      target: 'jpg',
      status,
      result: null,
      error: null,
      createdAt: '',
      finishedAt: null,
    };
  }

  function api() {
    TestBed.configureTestingModule({
      providers: [provideHttpClient(), provideHttpClientTesting()],
    });
    return TestBed.inject(ConversionsApi);
  }

  it('returns a job that is already finished straight away', () => {
    const results: ConversionJob[] = [];
    api()
      .follow(job(1, 'DONE'))
      .subscribe((j) => results.push(j));

    expect(results.map((j) => j.status)).toEqual(['DONE']);
  });

  it('waits for the live update that finishes this job, ignoring others', () => {
    const live = new Subject<ConversionJob>();
    const results: ConversionJob[] = [];
    let completed = false;
    api()
      .follow(job(1, 'PENDING'), live)
      .subscribe({ next: (j) => results.push(j), complete: () => (completed = true) });

    live.next(job(1, 'RUNNING'));
    live.next(job(2, 'DONE')); // someone else's... well, another of my conversions
    expect(results).toEqual([]);

    live.next(job(1, 'FAILED'));
    expect(results.map((j) => j.status)).toEqual(['FAILED']);
    expect(completed).toBe(true);
  });
});

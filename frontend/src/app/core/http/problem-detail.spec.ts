import { HttpErrorResponse } from '@angular/common/http';
import { fieldErrors, problemMessage } from './problem-detail';

describe('problem-detail helpers', () => {
  it('uses the detail sentence from the backend', () => {
    const error = new HttpErrorResponse({
      status: 409,
      error: { title: 'Conflict', detail: 'Email is already registered.' },
    });
    expect(problemMessage(error)).toBe('Email is already registered.');
  });

  it('explains a network failure', () => {
    expect(problemMessage(new HttpErrorResponse({ status: 0 }))).toContain(
      "Can't reach the server",
    );
  });

  it('returns field errors from a validation failure', () => {
    const error = new HttpErrorResponse({
      status: 400,
      error: { title: 'Validation failed', errors: { name: 'Room name is required' } },
    });
    expect(fieldErrors(error)).toEqual({ name: 'Room name is required' });
  });
});

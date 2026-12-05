import { HttpErrorResponse } from '@angular/common/http';

/** RFC 9457 error body returned by the backend's GlobalExceptionHandler. */
export interface ProblemDetail {
  type?: string;
  title?: string;
  status?: number;
  detail?: string;
  /** Present on 400 "Validation failed": field name -> message. */
  errors?: Record<string, string>;
}

function problemOf(error: unknown): ProblemDetail | null {
  if (error instanceof HttpErrorResponse && error.error && typeof error.error === 'object') {
    return error.error as ProblemDetail;
  }
  return null;
}

/** A sentence that is safe to show to the user for any failed request. */
export function problemMessage(error: unknown): string {
  if (error instanceof HttpErrorResponse && error.status === 0) {
    return "Can't reach the server. Check that the backend is running.";
  }
  const problem = problemOf(error);
  return problem?.detail ?? problem?.title ?? 'Something went wrong. Please try again.';
}

/** Field-level validation messages from a 400 response, or an empty object. */
export function fieldErrors(error: unknown): Record<string, string> {
  return problemOf(error)?.errors ?? {};
}

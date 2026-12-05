import { HttpErrorResponse, HttpInterceptorFn } from '@angular/common/http';
import { inject } from '@angular/core';
import { catchError, throwError } from 'rxjs';
import { Notifier } from '../ui/notifier';
import { SKIP_ERROR_TOAST } from './http-context';
import { problemMessage } from './problem-detail';

/**
 * One place that turns failed requests into a message for the user, using the
 * ProblemDetail "detail" text from the backend. 401 is left to the auth interceptor.
 */
export const errorInterceptor: HttpInterceptorFn = (req, next) => {
  const notifier = inject(Notifier);

  return next(req).pipe(
    catchError((error: unknown) => {
      const handledElsewhere =
        req.context.get(SKIP_ERROR_TOAST) ||
        (error instanceof HttpErrorResponse && error.status === 401);
      if (!handledElsewhere) {
        notifier.error(problemMessage(error));
      }
      return throwError(() => error);
    }),
  );
};

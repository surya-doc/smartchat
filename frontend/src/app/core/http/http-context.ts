import { HttpContext, HttpContextToken } from '@angular/common/http';

/**
 * Set on requests whose errors the calling component shows itself (for example inline
 * form errors), so the global error interceptor doesn't show a second message.
 */
export const SKIP_ERROR_TOAST = new HttpContextToken<boolean>(() => false);

export function skipErrorToast(): HttpContext {
  return new HttpContext().set(SKIP_ERROR_TOAST, true);
}

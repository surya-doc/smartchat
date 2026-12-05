/**
 * Only follow in-app paths after login. A crafted link like /login?returnUrl=//evil.com
 * must not send the user to another site (open redirect).
 */
export function safeReturnUrl(returnUrl: string | undefined | null): string {
  return returnUrl && returnUrl.startsWith('/') && !returnUrl.startsWith('//')
    ? returnUrl
    : '/rooms';
}

import { Injectable, signal } from '@angular/core';

const DETAILS_KEY = 'smartchat.details';

/**
 * Layout choices shared by every chat page. On wide screens a details panel (about, people,
 * shared files) sits beside the conversation; the user can hide it, and that choice is remembered.
 */
@Injectable({ providedIn: 'root' })
export class ChatLayout {
  private readonly _detailsOpen = signal(readDetailsOpen());
  readonly detailsOpen = this._detailsOpen.asReadonly();

  toggleDetails(): void {
    const open = !this._detailsOpen();
    this._detailsOpen.set(open);
    try {
      localStorage.setItem(DETAILS_KEY, open ? 'open' : 'closed');
    } catch {
      // Storage unavailable: the choice lasts until reload.
    }
  }
}

function readDetailsOpen(): boolean {
  try {
    return localStorage.getItem(DETAILS_KEY) !== 'closed';
  } catch {
    return true;
  }
}

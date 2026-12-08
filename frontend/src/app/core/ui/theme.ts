import { DOCUMENT } from '@angular/common';
import { Injectable, computed, inject, signal } from '@angular/core';

export type ThemeMode = 'system' | 'light' | 'dark';

export const THEME_STORAGE_KEY = 'smartchat.theme';

export const THEME_OPTIONS: readonly { mode: ThemeMode; label: string; icon: string }[] = [
  { mode: 'system', label: 'Same as device', icon: 'brightness_auto' },
  { mode: 'light', label: 'Light', icon: 'light_mode' },
  { mode: 'dark', label: 'Dark', icon: 'dark_mode' },
];

/** Where a theme switch starts from, in viewport pixels (usually the button that was clicked). */
export interface RevealOrigin {
  x: number;
  y: number;
}

/**
 * Light, dark, or whatever the device uses. The choice is a data-theme attribute on <html>, which
 * the styles turn into `color-scheme`; every colour is a light-dark() pair, so that's all it takes.
 * It's saved in localStorage, and index.html applies it before Angular starts (no flash of the
 * wrong theme on reload).
 */
@Injectable({ providedIn: 'root' })
export class ThemeService {
  private readonly document = inject(DOCUMENT);
  private readonly window = this.document.defaultView;
  private readonly deviceDark = this.window?.matchMedia?.('(prefers-color-scheme: dark)') ?? null;
  private readonly systemIsDark = signal(this.deviceDark?.matches ?? false);
  private readonly _mode = signal<ThemeMode>(readStoredMode());

  readonly mode = this._mode.asReadonly();
  /** What's on screen right now, whichever way it was chosen. */
  readonly dark = computed(() => isDark(this._mode(), this.systemIsDark()));

  constructor() {
    this.deviceDark?.addEventListener?.('change', (event) => this.systemIsDark.set(event.matches));
    this.apply(this._mode());
  }

  /** Light to dark or back. */
  toggle(from?: RevealOrigin): void {
    this.set(this.dark() ? 'light' : 'dark', from);
  }

  /**
   * Switches theme. When the colours actually change, the new theme spreads out in a circle from
   * `from` (a view transition), unless the browser can't or the user prefers reduced motion.
   */
  set(mode: ThemeMode, from?: RevealOrigin): void {
    const change = () => {
      this._mode.set(mode);
      this.apply(mode);
      saveMode(mode);
    };
    const view = this.window;
    const reduceMotion = view?.matchMedia?.('(prefers-reduced-motion: reduce)').matches ?? true;
    const visible = isDark(mode, this.systemIsDark()) !== this.dark();
    if (
      !view ||
      !visible ||
      reduceMotion ||
      typeof this.document.startViewTransition !== 'function'
    ) {
      change();
      return;
    }
    const x = from?.x ?? view.innerWidth / 2;
    const y = from?.y ?? view.innerHeight / 2;
    const radius = Math.hypot(Math.max(x, view.innerWidth - x), Math.max(y, view.innerHeight - y));
    const root = this.document.documentElement.style;
    root.setProperty('--sc-reveal-x', `${x}px`);
    root.setProperty('--sc-reveal-y', `${y}px`);
    root.setProperty('--sc-reveal-r', `${radius}px`);
    this.document.startViewTransition(change);
  }

  private apply(mode: ThemeMode): void {
    const root = this.document.documentElement;
    if (mode === 'system') {
      root.removeAttribute('data-theme');
    } else {
      root.setAttribute('data-theme', mode);
    }
  }
}

function isDark(mode: ThemeMode, systemIsDark: boolean): boolean {
  return mode === 'dark' || (mode === 'system' && systemIsDark);
}

function readStoredMode(): ThemeMode {
  try {
    const stored = localStorage.getItem(THEME_STORAGE_KEY);
    return stored === 'light' || stored === 'dark' ? stored : 'system';
  } catch {
    return 'system';
  }
}

function saveMode(mode: ThemeMode): void {
  try {
    if (mode === 'system') {
      localStorage.removeItem(THEME_STORAGE_KEY);
    } else {
      localStorage.setItem(THEME_STORAGE_KEY, mode);
    }
  } catch {
    // Storage unavailable (private mode): the choice lasts until reload.
  }
}

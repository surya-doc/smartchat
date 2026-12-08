import { Component, computed, inject } from '@angular/core';
import { MatButtonModule } from '@angular/material/button';
import { MatIconModule } from '@angular/material/icon';
import { MatTooltipModule } from '@angular/material/tooltip';
import { ThemeService } from '../core/ui/theme';

/** Sun/moon button: switches between light and dark, spreading the new theme from the button. */
@Component({
  selector: 'app-theme-toggle',
  imports: [MatButtonModule, MatIconModule, MatTooltipModule],
  template: `
    <button
      matIconButton
      type="button"
      class="theme-toggle"
      (click)="toggle($event)"
      [matTooltip]="label()"
      [attr.aria-label]="label()"
    >
      <mat-icon>{{ theme.dark() ? 'light_mode' : 'dark_mode' }}</mat-icon>
    </button>
  `,
  styles: `
    :host {
      display: inline-flex;
    }

    mat-icon {
      transition: transform 400ms cubic-bezier(0.2, 0.75, 0.2, 1);
    }

    .theme-toggle:hover mat-icon {
      transform: rotate(-30deg);
    }

    @media (prefers-reduced-motion: reduce) {
      mat-icon {
        transition: none;
      }
    }
  `,
})
export class ThemeToggle {
  protected readonly theme = inject(ThemeService);
  protected readonly label = computed(() =>
    this.theme.dark() ? 'Switch to light mode' : 'Switch to dark mode',
  );

  protected toggle(event: MouseEvent): void {
    // Spread from the button's centre (a keyboard "click" has no pointer position).
    const box = (event.currentTarget as HTMLElement).getBoundingClientRect();
    this.theme.toggle({ x: box.left + box.width / 2, y: box.top + box.height / 2 });
  }
}

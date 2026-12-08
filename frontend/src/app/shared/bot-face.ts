import { Component } from '@angular/core';

/**
 * SmartBot's face: a little robot on the brand gradient that blinks now and then. Sized by the
 * host element (width/height); purely decorative.
 */
@Component({
  selector: 'app-bot-face',
  host: { 'aria-hidden': 'true' },
  template: `
    <svg viewBox="0 0 32 32">
      <line x1="16" y1="5.5" x2="16" y2="9" class="antenna" />
      <circle cx="16" cy="4.5" r="2.1" class="tip" />
      <rect x="3.5" y="14" width="3" height="6.5" rx="1.5" class="head" />
      <rect x="25.5" y="14" width="3" height="6.5" rx="1.5" class="head" />
      <rect x="6" y="9" width="20" height="16.5" rx="7" class="head" />
      <g class="eyes">
        <ellipse cx="12" cy="16.4" rx="2" ry="2.5" />
        <ellipse cx="20" cy="16.4" rx="2" ry="2.5" />
      </g>
      <path d="M12.6 21.2q3.4 2.4 6.8 0" class="smile" />
    </svg>
  `,
  styles: `
    :host {
      display: inline-grid;
      place-items: center;
      flex: none;
      width: 40px;
      height: 40px;
      border-radius: 50%;
      background: var(--sc-voice);
    }

    svg {
      width: 72%;
      height: 72%;
      overflow: visible;
    }

    .head {
      fill: #fff;
    }

    .antenna {
      stroke: #fff;
      stroke-width: 2;
      stroke-linecap: round;
    }

    .tip {
      fill: #ffd166;
    }

    .eyes {
      fill: #2b1670;
      transform-box: fill-box;
      transform-origin: center;
    }

    .smile {
      fill: none;
      stroke: #2b1670;
      stroke-width: 1.6;
      stroke-linecap: round;
    }

    @media (prefers-reduced-motion: no-preference) {
      .eyes {
        animation: blink 7s infinite;
      }
    }

    @keyframes blink {
      0%,
      94%,
      100% {
        transform: scaleY(1);
      }
      96% {
        transform: scaleY(0.1);
      }
    }
  `,
})
export class BotFace {}

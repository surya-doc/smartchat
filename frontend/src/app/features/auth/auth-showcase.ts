import { Component } from '@angular/core';
import { MatIconModule } from '@angular/material/icon';

/**
 * The left half of the sign-in and sign-up pages on wide screens: what SmartChat does, shown as a
 * short made-up conversation. Hidden on phones, where the form needs the room.
 */
@Component({
  selector: 'app-auth-showcase',
  imports: [MatIconModule],
  template: `
    <div class="brand">
      <span class="brand-mark" aria-hidden="true"><mat-icon>forum</mat-icon></span>
      <span class="brand-name">SmartChat</span>
    </div>

    <div class="pitch">
      <h2>Chat in real time. Share files. Ask SmartBot.</h2>
      <p>
        Public and private rooms, direct messages, file conversion right in the message box, and an
        AI assistant when you need a hand.
      </p>
    </div>

    <div class="demo" aria-hidden="true">
      <div class="line">
        <span class="face" style="--hue: 150">ME</span>
        <p class="bubble">Can someone turn the mockup into a PDF before the review?</p>
      </div>
      <div class="line mine">
        <p class="bubble file">
          <mat-icon>picture_as_pdf</mat-icon>
          <span><strong>mockup.pdf</strong><small>Converted from PNG in the chat</small></span>
        </p>
      </div>
      <div class="line">
        <span class="face bot"><mat-icon>smart_toy</mat-icon></span>
        <p class="bubble ai">
          Summary: 3 screens changed, 2 open questions for design. Want a reply drafted?
        </p>
      </div>
      <div class="typing"><span></span><span></span><span></span></div>
    </div>
  `,
  host: { class: 'doodles' },
  styleUrl: './auth-showcase.scss',
})
export class AuthShowcase {}

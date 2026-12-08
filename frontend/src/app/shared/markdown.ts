import { Component, ViewEncapsulation, computed, input } from '@angular/core';
import { Marked } from 'marked';

function escapeHtml(text: string): string {
  return text
    .replace(/&/g, '&amp;')
    .replace(/</g, '&lt;')
    .replace(/>/g, '&gt;')
    .replace(/"/g, '&quot;');
}

const markdown = new Marked({
  gfm: true,
  breaks: true, // a single line break in a chat answer is a line break
  async: false,
  renderer: {
    // HTML in an answer is shown as text, never as markup. (Angular also sanitizes [innerHTML].)
    html: ({ text }) => escapeHtml(text),
    // No remote images: loading one would tell its host who read the answer.
    image: ({ text }) => escapeHtml(text),
  },
});

/** Markdown (from the AI assistant) to HTML. Links open in a new tab. */
export function renderMarkdown(text: string): string {
  const html = markdown.parse(text ?? '') as string;
  return html.replace(/<a /g, '<a target="_blank" rel="noopener noreferrer" ');
}

/**
 * Renders Markdown. The HTML is bound with [innerHTML], so Angular's sanitizer removes anything
 * dangerous (scripts, event handlers, javascript: links) on top of the escaping above.
 */
@Component({
  selector: 'app-markdown',
  template: `<div class="markdown" [class.streaming]="streaming()" [innerHTML]="html()"></div>`,
  styleUrl: './markdown.scss',
  // The rendered elements aren't part of this template, so its styles must not be scoped to it.
  encapsulation: ViewEncapsulation.None,
})
export class MarkdownView {
  readonly text = input('');
  /** Still being written: shows a blinking cursor at the end. */
  readonly streaming = input(false);
  protected readonly html = computed(() => renderMarkdown(this.text()));
}

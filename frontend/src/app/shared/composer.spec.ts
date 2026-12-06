import { TestBed } from '@angular/core/testing';
import { Composer } from './composer';

describe('Composer', () => {
  function setup() {
    const fixture = TestBed.createComponent(Composer);
    const sent: string[] = [];
    let cancelled = 0;
    fixture.componentInstance.send.subscribe((content) => sent.push(content));
    fixture.componentInstance.cancelReply.subscribe(() => cancelled++);
    fixture.detectChanges();
    const el: HTMLElement = fixture.nativeElement;

    const type = (text: string) => {
      const box = el.querySelector('textarea')!;
      box.value = text;
      box.dispatchEvent(new Event('input'));
      fixture.detectChanges();
    };
    return { fixture, el, sent, type, cancelled: () => cancelled };
  }

  it('sends when the send button is clicked, without the browser submitting the form', () => {
    const { el, sent, type } = setup();
    type('  hello  ');

    // Registered after Angular's own listener, so it sees whether Angular cancelled the submit.
    let nativeSubmitCancelled = false;
    el.querySelector('form')!.addEventListener('submit', (e) => {
      nativeSubmitCancelled = e.defaultPrevented;
    });
    el.querySelector<HTMLButtonElement>('button.send')!.click();

    expect(sent).toEqual(['hello']);
    expect(nativeSubmitCancelled).toBe(true); // otherwise the page reloads
    expect(document.activeElement).toBe(el.querySelector('textarea'));
  });

  it('sends on Enter but not on Shift+Enter', () => {
    const { el, sent, type } = setup();
    type('hi');
    const box = el.querySelector('textarea')!;

    box.dispatchEvent(new KeyboardEvent('keydown', { key: 'Enter', shiftKey: true }));
    expect(sent).toEqual([]);

    box.dispatchEvent(new KeyboardEvent('keydown', { key: 'Enter' }));
    expect(sent).toEqual(['hi']);
  });

  it('keeps the send button disabled while the box is blank', () => {
    const { el, type } = setup();
    type('   ');
    expect(el.querySelector<HTMLButtonElement>('button.send')!.disabled).toBe(true);
  });

  it('shows the reply bar and cancels the reply from its X', () => {
    const { fixture, el, cancelled } = setup();
    fixture.componentRef.setInput('replyTo', { username: 'bob', content: 'Kafka outbox' });
    fixture.detectChanges();

    expect(el.querySelector('.reply-bar')?.textContent).toContain('Replying to bob');
    el.querySelector<HTMLButtonElement>('button[aria-label="Cancel reply"]')!.click();
    expect(cancelled()).toBe(1);
  });
});

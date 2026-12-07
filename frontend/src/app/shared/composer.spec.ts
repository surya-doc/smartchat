import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { Attachment } from '../core/api/models';
import { Composer, ComposerMessage } from './composer';

describe('Composer', () => {
  function setup() {
    TestBed.configureTestingModule({
      providers: [provideHttpClient(), provideHttpClientTesting()],
    });
    const fixture = TestBed.createComponent(Composer);
    const sent: string[] = [];
    const messages: ComposerMessage[] = [];
    let cancelled = 0;
    fixture.componentInstance.send.subscribe((message) => {
      sent.push(message.content);
      messages.push(message);
    });
    fixture.componentInstance.cancelReply.subscribe(() => cancelled++);
    fixture.detectChanges();
    const el: HTMLElement = fixture.nativeElement;

    const type = (text: string) => {
      const box = el.querySelector('textarea')!;
      box.value = text;
      box.dispatchEvent(new Event('input'));
      fixture.detectChanges();
    };
    return { fixture, el, sent, messages, type, cancelled: () => cancelled };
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

  it('uploads an attached file and sends it, with or without a caption', () => {
    const { fixture, el, messages } = setup();
    const http = TestBed.inject(HttpTestingController);

    fixture.componentInstance.attach(
      new File(['%PDF-1.7'], 'plan.pdf', { type: 'application/pdf' }),
    );
    fixture.detectChanges();
    expect(el.querySelector('.file-name')?.textContent).toContain('plan.pdf');
    expect(el.querySelector<HTMLButtonElement>('button.send')!.disabled).toBe(true); // still uploading

    const attachment: Attachment = {
      id: 42,
      name: 'plan.pdf',
      contentType: 'application/pdf',
      size: 8,
      url: '/api/files/42?expires=1&signature=x',
      image: false,
      width: null,
      height: null,
    };
    http.expectOne('/api/files').flush(attachment);
    fixture.detectChanges();
    expect(el.querySelector('.file-size')?.textContent).toContain('ready to send');

    el.querySelector<HTMLButtonElement>('button.send')!.click();
    expect(messages).toEqual([{ content: '', attachmentId: 42 }]);
    http.verify();
  });

  it('refuses a file over the limit without uploading it', () => {
    const { fixture, el } = setup();
    const http = TestBed.inject(HttpTestingController);
    fixture.componentRef.setInput('maxFileBytes', 1024);

    fixture.componentInstance.attach(new File(['x'.repeat(2048)], 'big.zip'));
    fixture.detectChanges();

    expect(el.querySelector('.file-error')?.textContent).toContain('Files can be up to 1 KB');
    http.expectNone('/api/files');
  });

  it('shows why an upload failed and lets the user remove the file', () => {
    const { fixture, el } = setup();
    const http = TestBed.inject(HttpTestingController);

    fixture.componentInstance.attach(new File(['<html>'], 'page.html'));
    http
      .expectOne('/api/files')
      .flush(
        { title: 'Unsupported file type', status: 415, detail: "This file type isn't supported." },
        { status: 415, statusText: 'Unsupported Media Type' },
      );
    fixture.detectChanges();
    expect(el.querySelector('.file-error')?.textContent).toContain(
      "This file type isn't supported.",
    );

    el.querySelector<HTMLButtonElement>('button[aria-label="Remove page.html"]')!.click();
    fixture.detectChanges();
    expect(el.querySelector('.file-bar')).toBeNull();
  });
});

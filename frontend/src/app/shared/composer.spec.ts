import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { Attachment, ConversionJob, ConversionTarget } from '../core/api/models';
import { Composer, ComposerMessage, ConversionChoice, conversionChoices } from './composer';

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

  it('can be prefilled with a suggested question, ready to send', () => {
    const { fixture, el, sent } = setup();
    fixture.componentInstance.prefill('Quiz me on Java collections');
    fixture.detectChanges();

    const box = el.querySelector('textarea')!;
    expect(box.value).toBe('Quiz me on Java collections');
    expect(document.activeElement).toBe(box);
    expect(sent).toEqual([]); // nothing goes out until the user sends it

    el.querySelector<HTMLButtonElement>('button.send')!.click();
    expect(sent).toEqual(['Quiz me on Java collections']);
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
    http.expectOne('/api/files/42/conversions').flush([]); // nothing to convert to: no Convert button
    fixture.detectChanges();
    expect(el.querySelector('.file-size')?.textContent).toContain('ready to send');
    expect(el.querySelector('button.convert')).toBeNull();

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

  describe('converting the attached file', () => {
    const png: Attachment = {
      id: 42,
      name: 'photo.png',
      contentType: 'image/png',
      size: 2_400_000,
      url: '/api/files/42?expires=1&signature=a',
      image: true,
      width: 400,
      height: 300,
    };
    const jpg: Attachment = {
      id: 43,
      name: 'photo.jpg',
      contentType: 'image/jpeg',
      size: 380_000,
      url: '/api/files/43?expires=1&signature=b',
      image: true,
      width: 200,
      height: 150,
    };
    const imageTargets: ConversionTarget[] = [
      { format: 'png', label: 'PNG image', resize: true, quality: false },
      { format: 'jpg', label: 'JPEG image', resize: true, quality: true },
      { format: 'pdf', label: 'PDF document', resize: true, quality: true },
    ];
    const toJpeg = imageTargets[1];
    const smallFile = conversionChoices(toJpeg).find((c) => c.label === 'Small file')!;

    function job(
      status: ConversionJob['status'],
      result: Attachment | null = null,
      error: string | null = null,
    ): ConversionJob {
      return {
        id: 7,
        sourceFileId: 42,
        target: 'jpg',
        status,
        result,
        error,
        createdAt: '2026-12-07T10:00:00',
        finishedAt: null,
      };
    }

    /** A composer with photo.png uploaded and its formats loaded. */
    function uploaded(file = png, targets = imageTargets) {
      const context = setup();
      const http = TestBed.inject(HttpTestingController);
      context.fixture.componentInstance.attach(
        new File(['x'], file.name, { type: file.contentType }),
      );
      http.expectOne('/api/files').flush(file);
      http.expectOne(`/api/files/${file.id}/conversions`).flush(targets);
      context.fixture.detectChanges();
      const convert = (target: ConversionTarget, choice: ConversionChoice | null) => {
        (
          context.fixture.componentInstance as unknown as {
            convert(t: ConversionTarget, c: ConversionChoice | null): void;
          }
        ).convert(target, choice);
        context.fixture.detectChanges();
      };
      return { ...context, http, convert };
    }

    it('lists the formats the server offers in the Convert menu', () => {
      const { el, fixture } = uploaded();

      el.querySelector<HTMLButtonElement>('button.convert')!.click();
      fixture.detectChanges();

      const items = [...document.querySelectorAll('.convert-menu .mat-mdc-menu-item')].map((i) =>
        i.textContent?.trim(),
      );
      expect(items).toEqual(['Convert to', 'PNG image', 'JPEG image', 'PDF document']);
    });

    it('converts with the chosen preset, sends the result, and can undo', () => {
      const { el, fixture, http, messages, convert } = uploaded();

      convert(toJpeg, smallFile);
      const start = http.expectOne({ method: 'POST', url: '/api/files/42/conversions' });
      expect(start.request.body).toEqual({ target: 'jpg', maxDimension: 1280, quality: 'medium' });
      start.flush(job('DONE', jpg));
      fixture.detectChanges();

      expect(el.querySelector('.file-name')?.textContent).toContain('photo.jpg');
      expect(el.querySelector('.file-converted')?.textContent).toContain(
        'Converted from photo.png (2.3 MB)',
      );
      el.querySelector<HTMLButtonElement>('button.send')!.click();
      expect(messages.at(-1)).toEqual({ content: '', attachmentId: 43 });

      el.querySelector<HTMLButtonElement>('button.undo-convert')!.click();
      fixture.detectChanges();
      expect(el.querySelector('.file-name')?.textContent).toContain('photo.png');
      el.querySelector<HTMLButtonElement>('button.send')!.click();
      expect(messages.at(-1)).toEqual({ content: '', attachmentId: 42 });
      http.verify();
    });

    it("can't send while converting, and picks up the result when it's ready", () => {
      vi.useFakeTimers();
      try {
        const { el, fixture, http, convert } = uploaded();
        convert(toJpeg, null);
        http.expectOne({ method: 'POST', url: '/api/files/42/conversions' }).flush(job('PENDING'));
        fixture.detectChanges();

        expect(el.querySelector('.file-size')?.textContent).toContain('Converting to JPEG image');
        expect(el.querySelector<HTMLButtonElement>('button.send')!.disabled).toBe(true);

        vi.advanceTimersByTime(1500); // no WebSocket in this test: the composer polls
        http.expectOne('/api/conversions/7').flush(job('DONE', jpg));
        fixture.detectChanges();

        expect(el.querySelector('.file-name')?.textContent).toContain('photo.jpg');
        expect(el.querySelector<HTMLButtonElement>('button.send')!.disabled).toBe(false);
      } finally {
        vi.useRealTimers();
      }
    });

    it('says why a conversion failed and still sends the original', () => {
      const { el, fixture, http, messages, convert } = uploaded();

      convert(toJpeg, null);
      http
        .expectOne({ method: 'POST', url: '/api/files/42/conversions' })
        .flush(job('FAILED', null, 'This image is too large to convert (over 40 megapixels).'));
      fixture.detectChanges();

      expect(el.querySelector('.convert-error')?.textContent).toContain('too large to convert');
      el.querySelector<HTMLButtonElement>('button.send')!.click();
      expect(messages.at(-1)).toEqual({ content: '', attachmentId: 42 });
    });

    it('shows a refused start, e.g. too many conversions', () => {
      const { el, fixture, http, convert } = uploaded();

      convert(toJpeg, null);
      http.expectOne({ method: 'POST', url: '/api/files/42/conversions' }).flush(
        {
          title: 'Too Many Requests',
          status: 429,
          detail: "You're converting files too fast. Please wait a moment.",
        },
        { status: 429, statusText: 'Too Many Requests' },
      );
      fixture.detectChanges();

      expect(el.querySelector('.convert-error')?.textContent).toContain(
        'converting files too fast',
      );
    });

    it('converts formats without options in one click', () => {
      const pdf: Attachment = {
        ...png,
        id: 50,
        name: 'notes.pdf',
        contentType: 'application/pdf',
        image: false,
      };
      const { el, fixture, http } = uploaded(pdf, [
        { format: 'png', label: 'PNG images (one per page)', resize: true, quality: false },
        { format: 'txt', label: 'Text (extract the words)', resize: false, quality: false },
      ]);

      el.querySelector<HTMLButtonElement>('button.convert')!.click();
      fixture.detectChanges();
      const textItem = [
        ...document.querySelectorAll<HTMLButtonElement>('.convert-menu .mat-mdc-menu-item'),
      ].find((item) => item.textContent?.includes('Text'))!;
      textItem.click();

      const start = http.expectOne({ method: 'POST', url: '/api/files/50/conversions' });
      expect(start.request.body).toEqual({ target: 'txt', maxDimension: null, quality: null });
    });
  });

  it('offers size presets, and quality presets for JPEG-like formats', () => {
    expect(
      conversionChoices({ format: 'txt', label: 'Text', resize: false, quality: false }),
    ).toEqual([]);
    expect(
      conversionChoices({ format: 'png', label: 'PNG', resize: true, quality: false }).map(
        (c) => c.maxDimension,
      ),
    ).toEqual([null, 2048, 1280, 640]);
    expect(
      conversionChoices({ format: 'jpg', label: 'JPEG', resize: true, quality: true }).map(
        (c) => c.quality,
      ),
    ).toEqual(['high', 'high', 'medium', 'low']);
  });
});

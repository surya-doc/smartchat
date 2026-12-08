import { TestBed } from '@angular/core/testing';
import { MarkdownView, renderMarkdown } from './markdown';

describe('renderMarkdown', () => {
  it('renders the formatting answers use', () => {
    const html = renderMarkdown(
      '**Bold**, `code` and:\n\n- one\n- two\n\n```java\nint x = 1;\n```',
    );

    expect(html).toContain('<strong>Bold</strong>');
    expect(html).toContain('<code>code</code>');
    expect(html).toContain('<li>one</li>');
    expect(html).toContain('<pre><code class="language-java">int x = 1;');
  });

  it('keeps single line breaks', () => {
    expect(renderMarkdown('line one\nline two')).toContain('line one<br>line two');
  });

  it('shows HTML in an answer as text instead of running it', () => {
    const html = renderMarkdown('<script>alert(1)</script> <img src=x onerror=alert(1)>');

    expect(html).not.toContain('<script');
    expect(html).not.toContain('<img');
    expect(html).toContain('&lt;script&gt;');
  });

  it("doesn't load remote images", () => {
    expect(renderMarkdown('![tracker](https://evil.example/pixel.png)')).not.toContain('<img');
  });

  it('opens links in a new tab', () => {
    expect(renderMarkdown('[docs](https://angular.dev)')).toContain(
      '<a target="_blank" rel="noopener noreferrer" href="https://angular.dev">docs</a>',
    );
  });
});

describe('MarkdownView', () => {
  it('renders into the page, and Angular strips javascript: links', () => {
    const fixture = TestBed.createComponent(MarkdownView);
    fixture.componentRef.setInput('text', 'Hi **you**, [click](javascript:alert(1))');
    fixture.detectChanges();
    const el: HTMLElement = fixture.nativeElement;

    expect(el.querySelector('strong')?.textContent).toBe('you');
    expect(el.querySelector('a')?.getAttribute('href') ?? '').not.toMatch(/^javascript:/);
  });

  it('marks an answer still being written', () => {
    const fixture = TestBed.createComponent(MarkdownView);
    fixture.componentRef.setInput('text', 'Thinking');
    fixture.componentRef.setInput('streaming', true);
    fixture.detectChanges();

    expect(
      (fixture.nativeElement as HTMLElement).querySelector('.markdown.streaming'),
    ).not.toBeNull();
  });
});

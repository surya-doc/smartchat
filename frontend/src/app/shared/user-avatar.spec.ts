import { TestBed } from '@angular/core/testing';
import { UserAvatar } from './user-avatar';

describe('UserAvatar', () => {
  function render(name: string, url: string | null) {
    const fixture = TestBed.createComponent(UserAvatar);
    fixture.componentRef.setInput('name', name);
    fixture.componentRef.setInput('url', url);
    fixture.detectChanges();
    return fixture;
  }

  it('shows initials without a photo', () => {
    const el: HTMLElement = render('jane_doe', null).nativeElement;
    expect(el.textContent?.trim()).toBe('JD');
    expect(el.classList).toContain('avatar');
    expect(el.querySelector('img')).toBeNull();
  });

  it('shows the photo, and falls back to initials if it fails to load', () => {
    const fixture = render('alice', '/api/files/5?expires=1&signature=abc');
    const el: HTMLElement = fixture.nativeElement;
    const img = el.querySelector('img')!;
    expect(img.getAttribute('src')).toBe('/api/files/5?expires=1&signature=abc');

    img.dispatchEvent(new Event('error'));
    fixture.detectChanges();
    expect(el.querySelector('img')).toBeNull();
    expect(el.textContent?.trim()).toBe('AL');
  });
});

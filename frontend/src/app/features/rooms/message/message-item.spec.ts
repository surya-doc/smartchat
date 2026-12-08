import { TestBed } from '@angular/core/testing';
import { ChatMessage } from '../../../core/api/models';
import { toMessageItems } from '../message-list';
import { MessageItemComponent } from './message-item';

describe('MessageItemComponent', () => {
  function render(message: Partial<ChatMessage>) {
    const full: ChatMessage = {
      id: 1,
      content: '',
      roomId: 0,
      senderId: 9,
      senderUsername: 'someone',
      senderType: 'USER',
      sentAt: '2026-12-07T10:00:00',
      isEdited: false,
      isDeleted: false,
      replyToId: null,
      replyToContent: null,
      replyToSenderUsername: null,
      reactions: {},
      ...message,
    };
    const fixture = TestBed.createComponent(MessageItemComponent);
    fixture.componentRef.setInput('item', toMessageItems([full])[0]);
    fixture.componentRef.setInput('me', 'me');
    fixture.detectChanges();
    return fixture.nativeElement as HTMLElement;
  }

  it("shows SmartBot's answers as formatted Markdown with an AI badge and a copy button", () => {
    const el = render({
      senderUsername: 'smartbot',
      senderType: 'BOT',
      content: 'Use **Optional**:\n\n- `map`\n- `orElse`',
    });

    expect(el.querySelector('.ai-badge')?.textContent).toBe('AI');
    expect(el.querySelector('.bot-answer strong')?.textContent).toBe('Optional');
    expect(el.querySelectorAll('.bot-answer li')).toHaveLength(2);
    expect(el.querySelector('button[aria-label="Copy answer"]')).not.toBeNull();
    expect(el.querySelector('button[aria-label="Edit message"]')).toBeNull();
  });

  it("shows people's messages as plain text, even if they look like Markdown", () => {
    const el = render({ senderUsername: 'bob', content: 'not **bold** here' });

    expect(el.querySelector('.ai-badge')).toBeNull();
    expect(el.querySelector('strong')).toBeNull();
    expect(el.querySelector('.content .text')?.textContent).toBe('not **bold** here');
  });
});

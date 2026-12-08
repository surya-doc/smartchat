import { TestBed } from '@angular/core/testing';
import { Attachment, ChatMessage } from '../core/api/models';
import { PresenceStore } from '../features/presence/presence-store';
import { ChatDetails } from './chat-details';

function message(
  id: number,
  sender: string,
  senderId: number,
  attachment: Attachment | null = null,
): ChatMessage {
  return {
    id,
    content: `message ${id}`,
    roomId: 1,
    senderId,
    senderUsername: sender,
    senderType: 'USER',
    sentAt: '2026-12-08T10:00:00',
    isEdited: false,
    isDeleted: false,
    replyToId: null,
    replyToContent: null,
    replyToSenderUsername: null,
    reactions: null,
    attachment,
  };
}

function file(id: number, name: string): Attachment {
  return {
    id,
    name,
    contentType: 'application/pdf',
    size: 2048,
    url: `/api/files/${id}`,
    image: false,
    width: null,
    height: null,
  };
}

describe('ChatDetails', () => {
  function render(messages: ChatMessage[]) {
    TestBed.configureTestingModule({
      providers: [
        { provide: PresenceStore, useValue: { isOnline: (name: string) => name === 'bob' } },
      ],
    });
    const fixture = TestBed.createComponent(ChatDetails);
    fixture.componentRef.setInput('messages', messages);
    fixture.componentRef.setInput('me', 'surya');
    fixture.detectChanges();
    return fixture.nativeElement as HTMLElement;
  }

  it('lists who has been talking, most recent first, without me', () => {
    const el = render([
      message(1, 'alice', 2),
      message(2, 'surya', 1),
      message(3, 'bob', 3),
      message(4, 'alice', 2),
    ]);
    const names = [...el.querySelectorAll('.people .name')].map((n) => n.textContent?.trim());
    expect(names).toEqual(['alice', 'bob']);
    expect(el.querySelectorAll('.people .online-dot').length).toBe(1);
  });

  it('lists shared files, newest first', () => {
    const el = render([
      message(1, 'alice', 2, file(10, 'plan.pdf')),
      message(2, 'bob', 3, file(11, 'notes.pdf')),
    ]);
    const files = [...el.querySelectorAll('.file-name')].map((n) => n.textContent?.trim());
    expect(files).toEqual(['notes.pdf', 'plan.pdf']);
    expect(el.querySelector('.none')).toBeNull();
  });

  it('says where files will appear when there are none yet', () => {
    const el = render([message(1, 'alice', 2)]);
    expect(el.querySelector('.none')?.textContent).toContain('Files sent here');
  });
});

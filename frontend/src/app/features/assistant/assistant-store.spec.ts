import { TestBed } from '@angular/core/testing';
import { of } from 'rxjs';
import { AssistantApi } from '../../core/api/assistant-api';
import { AssistantInfo } from '../../core/api/models';
import { RealtimeService } from '../../core/realtime/realtime.service';
import { FakeRealtime } from '../../../testing/fake-realtime';
import { AssistantStore } from './assistant-store';

describe('AssistantStore', () => {
  const info: AssistantInfo = {
    botUserId: 1,
    botUsername: 'smartbot',
    connected: true,
    model: 'llama3.2:3b (localhost)',
    dailyLimit: 20,
    usedToday: 3,
    resetsAt: '2026-12-08T00:00:00',
  };

  function setup() {
    const realtime = new FakeRealtime();
    const api = { info: vi.fn(() => of(info)) };
    TestBed.configureTestingModule({
      providers: [
        AssistantStore,
        { provide: RealtimeService, useValue: realtime },
        { provide: AssistantApi, useValue: api },
      ],
    });
    return { store: TestBed.inject(AssistantStore), realtime, api };
  }

  const text = (requestMessageId: number, value: string) => ({
    requestMessageId,
    botId: 1,
    text: value,
    done: false,
  });

  it('knows who the bot is and how many questions are left today', () => {
    const { store } = setup();

    expect(store.botId()).toBe(1);
    expect(store.isBot(1)).toBe(true);
    expect(store.isBot(2)).toBe(false);
    expect(store.remaining()).toBe(17);
  });

  it('builds up an answer as it streams in, and drops it when done', () => {
    const { store, realtime } = setup();

    realtime.push('/user/queue/assistant', text(10, 'Hel'));
    realtime.push('/user/queue/assistant', text(10, 'lo **there**'));
    expect(store.drafts()).toEqual([{ requestId: 10, text: 'Hello **there**' }]);

    realtime.push('/user/queue/assistant', {
      requestMessageId: 10,
      botId: 1,
      text: null,
      done: true,
    });
    expect(store.drafts()).toEqual([]);
  });

  it('keeps answers to different questions apart', () => {
    const { store, realtime } = setup();

    realtime.push('/user/queue/assistant', text(10, 'A'));
    realtime.push('/user/queue/assistant', text(11, 'B'));

    expect(store.drafts().map((d) => d.text)).toEqual(['A', 'B']);
  });

  it('forgets half-written answers and reloads after a reconnect', () => {
    const { store, realtime, api } = setup();
    realtime.push('/user/queue/assistant', text(10, 'partial'));

    realtime.reconnect();

    expect(store.drafts()).toEqual([]);
    expect(api.info).toHaveBeenCalledTimes(2);
  });
});

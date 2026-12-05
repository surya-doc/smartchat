import { ChatMessage } from '../../core/api/models';

/** A message plus what the list needs to draw around it. */
export interface MessageItem {
  message: ChatMessage;
  sentAt: Date;
  /** "Today", "Yesterday" or a date, when this is the first message of a new day. */
  dayLabel: string | null;
  /** False when the same person sent the previous message a moment ago (grouped, no name/avatar). */
  showHeader: boolean;
}

const GROUP_WINDOW_MS = 5 * 60 * 1000;

/** Messages must already be oldest first. */
export function toMessageItems(messages: ChatMessage[], now = new Date()): MessageItem[] {
  const items: MessageItem[] = [];
  let previous: MessageItem | null = null;
  for (const message of messages) {
    const sentAt = new Date(message.sentAt);
    const newDay = !previous || !sameDay(previous.sentAt, sentAt);
    const grouped =
      !!previous &&
      !newDay &&
      previous.message.senderUsername === message.senderUsername &&
      sentAt.getTime() - previous.sentAt.getTime() < GROUP_WINDOW_MS;
    const item: MessageItem = {
      message,
      sentAt,
      dayLabel: newDay ? dayLabel(sentAt, now) : null,
      showHeader: !grouped,
    };
    items.push(item);
    previous = item;
  }
  return items;
}

function sameDay(a: Date, b: Date): boolean {
  return a.toDateString() === b.toDateString();
}

function dayLabel(date: Date, now: Date): string {
  const yesterday = new Date(now);
  yesterday.setDate(now.getDate() - 1);
  if (sameDay(date, now)) {
    return 'Today';
  }
  if (sameDay(date, yesterday)) {
    return 'Yesterday';
  }
  return date.toLocaleDateString(undefined, {
    weekday: 'long',
    day: 'numeric',
    month: 'long',
    year: date.getFullYear() === now.getFullYear() ? undefined : 'numeric',
  });
}

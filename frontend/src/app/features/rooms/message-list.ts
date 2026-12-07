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

/**
 * Inserts a new message or replaces an existing one with the same id (edits, deletes and
 * reactions arrive as the full updated message). Ids grow over time, so they keep the order.
 */
export function upsertMessage(messages: ChatMessage[], message: ChatMessage): ChatMessage[] {
  const index = messages.findIndex((m) => m.id === message.id);
  if (index >= 0) {
    const next = [...messages];
    next[index] = message;
    return next;
  }
  const last = messages[messages.length - 1];
  return !last || last.id < message.id
    ? [...messages, message]
    : [...messages, message].sort((a, b) => a.id - b.id);
}

/** Adds every message of `incoming` to `current`, newest version winning. */
export function mergeMessages(current: ChatMessage[], incoming: ChatMessage[]): ChatMessage[] {
  return incoming.reduce(upsertMessage, current);
}

/** "alice is typing…", "alice and bob are typing…", "Several people are typing…" */
export function typingLabel(usernames: string[]): string | null {
  if (usernames.length === 0) {
    return null;
  }
  if (usernames.length === 1) {
    return `${usernames[0]} is typing…`;
  }
  if (usernames.length === 2) {
    return `${usernames[0]} and ${usernames[1]} are typing…`;
  }
  return 'Several people are typing…';
}

/** A message's text for a reply quote: a file-only message shows its file name. */
export function previewText(message: ChatMessage): string {
  if (!message.content && message.attachment) {
    return `📎 ${message.attachment.name}`;
  }
  return message.content;
}

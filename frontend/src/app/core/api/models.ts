/** TypeScript mirrors of the backend DTOs. */

export interface AuthResponse {
  token: string;
  username: string;
  email: string;
  tier: string;
}

export interface LoginRequest {
  email: string;
  password: string;
}

export interface RegisterRequest {
  username: string;
  email: string;
  password: string;
}

export type RoomType = 'PUBLIC' | 'PRIVATE' | 'DIRECT';

export type RoomRole = 'ADMIN' | 'MEMBER';

export interface Room {
  id: number;
  name: string;
  description: string | null;
  type: RoomType;
  createdBy: string;
  /** The current user's role here; null/absent when they aren't a member. */
  role?: RoomRole | null;
}

export interface CreateRoomRequest {
  name: string;
  description: string;
  isPrivate: boolean;
}

export type JoinStatus = 'JOINED' | 'ALREADY_MEMBER' | 'REQUESTED' | 'REQUEST_PENDING';

export interface JoinRoomResponse {
  status: JoinStatus;
  message: string;
}

export interface InviteLink {
  url: string;
  token: string;
  expiresAt: string;
}

export interface ChatMessage {
  id: number;
  content: string;
  roomId: number;
  senderUsername: string;
  senderType: string;
  /** Server LocalDateTime, e.g. "2026-11-30T20:51:07.123" */
  sentAt: string;
  isEdited: boolean | null;
  isDeleted: boolean | null;
  replyToId: number | null;
  replyToContent: string | null;
  replyToSenderUsername: string | null;
  reactions: Record<string, number> | null;
}

/** Unread messages per room id. JSON object keys are strings, e.g. {"1": 3}. */
export type UnreadCounts = Record<string, number>;

/** /user/queue/unread: the user's new unread total for one room (0 after reading it). */
export interface UnreadUpdate {
  roomId: number;
  count: number;
}

/** /topic/room.{id}.typing */
export interface TypingEvent {
  roomId: number;
  username: string;
  typing: boolean;
}

/** /topic/presence */
export interface PresenceEvent {
  username: string;
  online: boolean;
}

export type NotificationType =
  'DIRECT_MESSAGE' | 'JOIN_REQUEST' | 'JOIN_APPROVED' | 'JOIN_REJECTED';

export interface AppNotification {
  id: number;
  type: NotificationType;
  message: string;
  /** Room id for join notifications, sender's user id for direct messages. */
  referenceId: number | null;
  isRead: boolean;
  createdAt: string;
}

export interface JoinRequest {
  id: number;
  userId: number;
  username: string;
  requestedAt: string;
}

/** Another user, as the API shows them to everyone (no email). */
export interface UserSummary {
  id: number;
  username: string;
}

export interface DirectMessage {
  id: number;
  senderId: number;
  senderUsername: string;
  receiverId: number;
  receiverUsername: string;
  content: string;
  isRead: boolean;
  sentAt: string;
  isEdited: boolean | null;
  isDeleted: boolean | null;
  replyToId: number | null;
  replyToContent: string | null;
  replyToSenderUsername: string | null;
  reactions: Record<string, number> | null;
}

/** /user/queue/dm-typing: the other person started or stopped typing to you. */
export interface DmTypingEvent {
  userId: number;
  username: string;
  typing: boolean;
}

/** One entry in the direct-messages list. */
export interface Conversation {
  userId: number;
  username: string;
  lastMessageId: number;
  lastMessage: string;
  lastSentAt: string;
  lastFromMe: boolean;
  unreadCount: number;
}

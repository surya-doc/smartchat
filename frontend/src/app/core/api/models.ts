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

export interface Room {
  id: number;
  name: string;
  description: string | null;
  type: RoomType;
  createdBy: string;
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

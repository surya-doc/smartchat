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

/** A file sent with a message. `url` is a signed, relative link that works for 1-2 hours. */
export interface Attachment {
  id: number;
  name: string;
  contentType: string;
  /** Bytes. */
  size: number;
  url: string;
  /** True for images the UI shows inline. */
  image: boolean;
  width: number | null;
  height: number | null;
}

export interface ChatMessage {
  id: number;
  /** Empty when the message is only a file. */
  content: string;
  roomId: number;
  senderId?: number | null;
  senderUsername: string;
  /** Signed avatar URL, or null for the initials avatar. */
  senderAvatarUrl?: string | null;
  senderPremium?: boolean | null;
  senderType: string;
  /** Server LocalDateTime, e.g. "2026-11-30T20:51:07.123" */
  sentAt: string;
  isEdited: boolean | null;
  isDeleted: boolean | null;
  replyToId: number | null;
  replyToContent: string | null;
  replyToSenderUsername: string | null;
  reactions: Record<string, number> | null;
  attachment?: Attachment | null;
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
  'DIRECT_MESSAGE' | 'JOIN_REQUEST' | 'JOIN_APPROVED' | 'JOIN_REJECTED' | 'PAYMENT_SUCCEEDED';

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
  avatarUrl?: string | null;
  bio?: string | null;
  premium?: boolean;
  memberSince?: string | null;
}

/** The signed-in user's own profile (GET /api/users/me). */
export interface UserProfile {
  id: number;
  username: string;
  email: string;
  tier: 'FREE' | 'PREMIUM';
  avatarUrl: string | null;
  bio: string | null;
  premiumUntil: string | null;
  /** False for accounts created with Google sign-in. */
  hasPassword: boolean;
  googleLinked: boolean;
  /** The largest file this user may attach right now. */
  uploadLimitBytes: number;
  createdAt: string;
}

/** GET /api/auth/providers */
export interface AuthProviders {
  /** Null when Google sign-in is turned off on the server. */
  googleClientId: string | null;
}

export interface DirectMessage {
  id: number;
  senderId: number;
  senderUsername: string;
  senderAvatarUrl?: string | null;
  senderPremium?: boolean | null;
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
  attachment?: Attachment | null;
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
  avatarUrl?: string | null;
  lastMessageId: number;
  lastMessage: string;
  lastSentAt: string;
  lastFromMe: boolean;
  unreadCount: number;
}

// ---------- billing ----------

export type PaymentStatus = 'PENDING' | 'COMPLETED' | 'FAILED' | 'EXPIRED';

export interface Plan {
  code: string;
  name: string;
  /** In paise: 19900 = ₹199.00. */
  amountMinor: number;
  currency: string;
  durationDays: number;
  perks: string[];
}

/** GET /api/billing */
export interface BillingOverview {
  provider: 'SIMULATED' | 'STRIPE';
  /** True when no real money can move. */
  testMode: boolean;
  premium: boolean;
  premiumUntil: string | null;
  plans: Plan[];
}

export interface CheckoutResponse {
  paymentId: number;
  checkoutUrl: string;
}

export interface Payment {
  id: number;
  plan: string;
  planName: string;
  amountMinor: number;
  currency: string;
  status: PaymentStatus;
  provider: string;
  /** The checkout session id. */
  reference: string;
  createdAt: string;
  paidAt: string | null;
  premiumFrom: string | null;
  premiumUntil: string | null;
}

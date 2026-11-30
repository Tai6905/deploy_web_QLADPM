import { apiRequest } from './httpClient';

export type VoucherInput = {
  code: string; title: string; discountType: 'PERCENTAGE' | 'FIXED_AMOUNT';
  discountValue: number; maxDiscountAmount: number | null; minOrderValue: number;
  maxUsagesTotal: number | null; maxUsagesPerUser: number;
  validFrom: string; validTo: string; status: 'ACTIVE' | 'INACTIVE';
};
export type ManagedVoucher = VoucherInput & { id: number; currentUsageCount: number };
export type ChatRoom = { id: number; customerId: number; customerName: string; subject: string; updatedAt: string; lastMessage: string | null };
export type ChatMessage = { id: number; roomId: number; senderId: number; senderName: string; body: string; createdAt: string; attachmentUrl?: string | null };
export const workspaceApi = {
  vouchers: () => apiRequest<ManagedVoucher[]>('/api/vouchers'),
  saveVoucher: (id: number | null, input: VoucherInput) => apiRequest<ManagedVoucher>(`/api/vouchers${id == null ? '' : '/' + id}`, { method: id == null ? 'POST' : 'PUT', body: JSON.stringify(input) }),
  rooms: () => apiRequest<ChatRoom[]>('/api/chat/rooms'),
  createRoom: (subject: string) => apiRequest<ChatRoom>('/api/chat/rooms', { method: 'POST', body: JSON.stringify({ subject }) }),
  messages: (id: number, afterId = 0, beforeId = 0) => apiRequest<ChatMessage[]>(`/api/chat/rooms/${id}/messages?afterId=${afterId}&beforeId=${beforeId}`),
  sendMessage: (id: number, body: string) => apiRequest<ChatMessage>(`/api/chat/rooms/${id}/messages`, { method: 'POST', body: JSON.stringify({ body }) }),
  sendImage: (id: number, image: File) => apiRequest<ChatMessage>(`/api/chat/rooms/${id}/media`, { method: 'POST', headers: { 'Content-Type': image.type }, body: image }),
  unread: () => apiRequest<{ count: number }>('/api/chat/unread'),
  markRead: (id: number, lastMessageId: number) => apiRequest<void>(`/api/chat/rooms/${id}/read`, { method: 'POST', body: JSON.stringify({ lastMessageId }) }),
};

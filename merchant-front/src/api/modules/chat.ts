import { request } from '@/api/request';
import type { PageVO } from '@/api/types/common';
import type { ChatMessageVO, ChatUserVO, ChatSendDto, Faq, Policy, RolloutReport } from '@/api/types/chat';

export const adminChatApi = {
  /** 聊天用户列表 */
  users: (params?: { filter?: string; keyword?: string; page?: number; size?: number }) =>
    request<PageVO<ChatUserVO>>({ url: '/api/admin/chat/users', params }),

  /** 某用户聊天记录 */
  messages: (userId: number, params?: { afterId?: number; beforeId?: number; page?: number; size?: number }) =>
    request<PageVO<ChatMessageVO>>({ url: '/api/admin/chat/messages', params: { userId, ...params } }),

  receipts: (userId:number,ids:number[]) => request<number[]>({url:'/api/admin/chat/receipts',params:{userId,ids:ids.join(',')}}),
  read: (userId: number, data: number[]) =>
    request<void>({url:'/api/admin/chat/read', method:'PUT', params:{userId}, data}),
  change: (userId: number, action: string, version: number, targetId?: number) =>
    request<string>({url:'/api/admin/chat/session', method:'POST', params:{userId}, data:{action, version, targetId}}),
  presence: (available:boolean) => request<void>({url:'/api/admin/chat/presence',method:'POST',params:{available}}),
  attachment: (userId:number,id:string) => request<string>({url:'/api/admin/chat/attachment/'+id,params:{userId}}),
  agents: () => request<{id:number;name:string}[]>({url:'/api/admin/chat/agents'}),
  rollout: () => request<RolloutReport>({url:'/api/admin/chat/rollout'}),
  configure: (data:Policy) => request<void>({url:'/api/admin/chat/rollout',method:'POST',data}),
  faq: () => request<Faq[]>({url:'/api/admin/chat/faq'}),
  draft: (data: Pick<Faq,'question'|'aliases'|'answer'|'source'|'validUntil'>) =>
    request<void>({url:'/api/admin/chat/faq', method:'POST', data}),
  review: (item: Faq, action: 'publish'|'withdraw') =>
    request<void>({url:`/api/admin/chat/faq/${item.id}/${action}`, method:'POST', params:{version:item.version}}),
  /** 回复消息 */
  reply: (userId: number, data: ChatSendDto) =>
    request<ChatMessageVO>({ url: '/api/admin/chat/reply', method: 'POST', params: { userId }, data }),
};

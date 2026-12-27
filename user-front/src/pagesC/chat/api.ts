import { request } from '@/api/request';
import type { PageVO } from '@/api/types/common';
import type { ChatMessageVO, ChatSendDto, ChatState } from '@/api/types/chat';

export const chatApi = {
  /** 发送消息 */
  send: (data: ChatSendDto) =>
    request<ChatMessageVO>({ url: '/api/u/chat/send', method: 'POST', data }),

  /** 聊天记录 */
  messages: (params?: { afterId?: number; beforeId?: number; page?: number; size?: number }) =>
    request<PageVO<ChatMessageVO>>({ url: '/api/u/chat/messages', params }),

  /** 未读消息数 */
  unreadCount: () =>
    request<number>({ url: '/api/u/chat/unread-count', silent: true }),

  attachment: (id:string) => request<string>({url:'/api/u/chat/attachment/'+id,silent:true}),
  session: () => request<{state:ChatState;version:number;offline:boolean;manualOnly:boolean}>({url:'/api/u/chat/session'}),
  receipts: (ids:number[]) => request<number[]>({url:'/api/u/chat/receipts',params:{ids:ids.join(',')},silent:true}),
  read: (data:number[]) => request<void>({url:'/api/u/chat/read',method:'PUT',data,silent:true}),
  /** 全部已读 */
  readAll: () =>
    request<void>({ url: '/api/u/chat/read-all', method: 'PUT' }),
};

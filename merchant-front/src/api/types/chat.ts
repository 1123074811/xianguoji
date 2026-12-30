export interface ChatMessageVO {
  id: number;
  actorKind: 'BUYER' | 'STAFF' | 'ASSISTANT' | 'SYSTEM';
  cards?: SupportCard[];
  senderType: 0 | 1;
  msgType: 'text' | 'product' | 'image';
  content: string;
  productCard?: ProductCardVO;
  images?: string[];
  isRead: 0 | 1;
  senderAvatar?: string;
  createdAt: string;
}

export interface ProductCardVO {
  skuId?: number;
  productId: number;
  name: string;
  mainImage: string;
  price: string;
  specName: string;
}

export interface ChatUserVO {
  userId: number;
  state: ChatState;
  version: number;
  mine: boolean;
  queuedAt?: string;
  reason?: string;
  orderNo?: string;
  nickname: string;
  avatar: string;
  lastMessage: string;
  lastTime: string;
  unreadCount: number;
}

export interface ChatSendDto {
  clientMessageId?: string;
  skuId?: number;
  orderNo?: string;
  version?: number;
  msgType: 'text' | 'product' | 'image';
  content?: string;
  productId?: number;
  images?: string[];
}

export type ChatState = 'AI_ACTIVE' | 'QUEUED' | 'HUMAN_ACTIVE' | 'CLOSED';
export interface SupportCard {
  kind: 'order' | 'orders' | 'sku' | 'faq' | 'coupons';
  title?: string;
  image?: string;
  skuId?: number;
  productId?: number;
  spec?: string;
  quantity?: number;
  price?: string;
  subtotal?: string;
  orderNo?: string;
  time?: string;
  state?: string;
  fulfilment?: string;
  select?: boolean;
}

export interface Faq {
  id: number;
  version: number;
  status: string;
  expired: number;
  question: string;
  aliases: string;
  source: string;
  answer: string;
  validUntil?: string;
}

export interface Policy {
  revision:number
  mode:'RULES'|'MODEL'|'HUMAN'
  percentage:number
  testers:string
}
export interface RolloutReport {
  planner:boolean
  published:number
  tools:{traceId:number;time:string;tool:string;outcome:string}[]
  configured:boolean
  editable:boolean
  dailyLimit:number
  minuteLimit:number
  policy:Policy
  today:{total:number;calls:number;matched:number;reused:number;errors:number;pending:number;suppressed:number;fallback:number;latency?:number}
  latest:{traceId:number;outcome:string;intent?:string;model?:string;elapsed?:number;time:string}[]
  history:(Pick<Policy,'revision'|'mode'|'percentage'> & {operatorId:number;time:string})[]
}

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

export interface ChatSendDto {
  clientMessageId?: string;
  skuId?: number;
  orderNo?: string;
  version?: number;
  replyToId?: number;
  msgType: 'text' | 'product' | 'image';
  content?: string;
  productId?: number;
  images?: string[];
}

export type ChatState = 'AI_ACTIVE' | 'QUEUED' | 'HUMAN_ACTIVE' | 'CLOSED';
export interface SupportCard {
  kind: 'order' | 'orders' | 'sku' | 'faq' | 'coupons' | 'requestStaff';
  request?: string;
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
  afterSale?: boolean;
}

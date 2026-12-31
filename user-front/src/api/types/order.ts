import type { GroupBuyInstanceVO } from './promo';

export interface OrderPreviewVO {
  items: OrderPreviewItemVO[];
  goodsAmount: string;
  minOrderAmount?: string | number;
  discountAmount: string;
  couponAmount: string;
  deliveryFee: string;
  payAmount: string;
  promotionTip: string;
  address: PreviewAddressVO | null;
  pickupPoint: PreviewPickupPointVO | null;
}
export interface OrderPreviewItemVO {
  productId: number;
  skuId: number;
  productName: string;
  specName: string;
  image: string;
  price: string;
  originalPrice: string;
  quantity: number;
  subtotal: string;
}
export interface PreviewAddressVO {
  id: number;
  consignee: string;
  phone: string;
  fullAddress: string;
}
export interface PreviewPickupPointVO {
  id: number;
  name: string;
  address: string;
}
export interface OrderSubmitDto {
  expectedAmount?: OrderPreviewVO['payAmount'];
  addressId?: number;
  pickupPointId?: number;
  deliveryType: 1 | 2;
  deliveryTime?: string;
  directBuy?: {skuId:number; quantity:number};
  cartItemIds?: number[];
  userCouponId?: number;
  userRemark?: string;
  payMethod?: 'wechat' | 'alipay' | 'mock' | 'offline' | 'reservation';
  groupBuyActivityId?: number;
  groupBuyInstanceId?: number;
}
export interface OrderVO {
  afterSales?:{refundNo:string;amount:number;status:number;reason:string;rejectReason?:string}[];
  replacements?:{id:number;kind:string;state:string;quantity:number;reason:string;reply?:string}[];
  courierName?:string;
  courierPhone?:string;
  delivery?:{eta?:string;proof?:string;signedBy?:string;signedAt?:string};
  refundNo?:string;
  refundAmount?:string;
  refundStatus?:number;
  refundReason?:string;
  rejectReason?:string;
  id: number;
  orderNo: string;
  status: number;
  payStatus: number;
  payMethod?: string;
  deliveryType: 1 | 2;
  deliveryTime?: string;
  consignee?: string;
  consigneePhone?: string;
  consigneeAddress?: string;
  updates?: {note:string;time:string;requested:boolean}[];
  pickupCode?: string;
  pickupPoint?: PreviewPickupPointVO;
  goodsAmount: string;
  couponAmount: string;
  discountAmount: string;
  deliveryFee: string;
  payAmount: string;
  userRemark?: string;
  cancelReason?: string;
  groupBuyInstanceId?: number;
  groupBuyInstance?: GroupBuyInstanceVO;
  payTime?: string;
  deliveredAt?: string;
  finishedAt?: string;
  createdAt: string;
  items: OrderItemVO[];
}
export interface OrderItemVO {
  availableQuantity?: number;
  id: number;
  productId: number;
  skuId: number;
  productName: string;
  specName: string;
  image: string;
  price: string;
  originalPrice?: string;
  quantity: number;
  subtotal: string;
  isReviewed: number;
}
export interface RefundVO {
  id: number;
  refundNo: string;
  orderNo: string;
  type: number;
  amount: string;
  reason: string;
  images: string[];
  status: number;
  rejectReason?: string;
  handledAt?: string;
  createdAt: string;
}
export interface RefundSubmitDto {
  orderItemId?:number;
  quantity?:number;
  type: 1 | 2;
  orderNo: string;
  reason: string;
  images?: string[];
}

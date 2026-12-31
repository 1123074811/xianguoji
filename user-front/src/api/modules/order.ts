import { request } from '@/api/request';
import type { PageVO } from '@/api/types/common';
import type {
  OrderPreviewVO, OrderSubmitDto, OrderVO, RefundVO, RefundSubmitDto,
} from '@/api/types/order';

export interface Cashier {
  methods: string[];
  status: number;
  payStatus: number;
  amount: string | number;
  remaining: number;
  deliveryType: number;
  state: string;
  group: number;
}

export const orderApi = {
  cashier: (no: string, refresh = false) => request<Cashier>({
    url: '/api/u/payment/' + encodeURIComponent(no) + (refresh ? '/query' : ''),
    method: refresh ? 'POST' : 'GET'
  }),
  fulfillment:(no:string,text:string)=>request<void>({url:'/api/u/order/'+no+'/fulfillment',method:'POST',data:{text}}),
  preview: (data: {
    addressId?: number;
    pickupPointId?: number;
    deliveryType: number;
    deliveryTime?: string;
    directBuy?: {skuId:number; quantity:number};
    cartItemIds?: number[];
    userCouponId?: number;
    userRemark?: string;
  }) =>
    request<OrderPreviewVO>({ url: '/api/u/order/preview', method: 'POST', data }),

  submit: (data: OrderSubmitDto) =>
    request<{ orderNo: string }>({ url: '/api/u/order/submit', method: 'POST', data }),

  pay: (orderNo: string, data: { payMethod: string }) =>
    request<{state: string; launch: Record<string, string>}>({ url: `/api/u/order/${orderNo}/pay`, method: 'POST', data }),

  page: (params: { page?: number; size?: number; tab?: string }) =>
    request<PageVO<OrderVO>>({ url: '/api/u/order/page', params }),

  detail: (orderNo: string) =>
    request<OrderVO>({ url: `/api/u/order/${orderNo}` }),

  cancel: (orderNo: string) =>
    request<void>({ url: `/api/u/order/${orderNo}/cancel`, method: 'POST' }),

  confirm: (orderNo: string) =>
    request<void>({ url: `/api/u/order/${orderNo}/confirm`, method: 'POST' }),

  remind: (orderNo: string) =>
    request<void>({ url: `/api/u/order/${orderNo}/remind`, method: 'POST' }),

  repurchase: (orderNo: string) =>
    request<void>({ url: `/api/u/order/${orderNo}/repurchase`, method: 'POST' }),

  submitRefund: (data: RefundSubmitDto) =>
    request<{ refundNo: string }>({ url: '/api/u/refund', method: 'POST', data }),

  refundDetail: (refundNo: string) =>
    request<RefundVO>({ url: `/api/u/refund/${refundNo}` }),
};

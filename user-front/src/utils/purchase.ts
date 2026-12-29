import type { SkuVO } from '@/api/types/catalog';

export function initialSku(list: SkuVO[], requested?: number) {
  return list.find(s => s.id === requested) ||
    list.find(s => s.isDefault === 1 && s.stock > 0) || list.find(s => s.stock > 0);
}

export function directPath(skuId: number, quantity: number) {
  return '/pagesB/checkout/index?skuId=' + skuId + '&quantity=' + quantity;
}

export function buyNow(skuId: number, quantity: number, loggedIn: boolean) {
  const url = loggedIn ? directPath(skuId, quantity)
    : '/pages/login/login?resume=buy&skuId=' + skuId + '&quantity=' + quantity;
  uni.navigateTo({url});
}

export function checkoutSource(options: Record<string, string>) {
  if (options.skuId !== undefined || options.quantity !== undefined) {
    const skuId = Number(options.skuId);
    const quantity = Number(options.quantity);
    if (options.cartItemIds !== undefined || !Number.isSafeInteger(skuId) || skuId <= 0 ||
        !Number.isInteger(quantity) || quantity < 1 || quantity > 9999) {
      throw new Error('购买信息无效，请重新选择');
    }
    return { directBuy: { skuId, quantity } };
  }
  const cartItemIds = options.cartItemIds?.split(',').map(Number);
  if (cartItemIds?.some(id => !Number.isSafeInteger(id) || id <= 0)) throw new Error('请重新选择购物袋商品');
  return { cartItemIds };
}

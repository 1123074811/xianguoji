import type { CouponVO } from '@/api/types/promo';

export function couponLabel(coupon?: Pick<CouponVO, 'amount' | 'type'>) {
  if (!coupon) return '';
  const amount = Number(coupon.amount);
  return coupon.type === 2 ? Number((amount * 10).toFixed(1)) + '折' : '¥' + amount;
}

export function couponValidity(coupon: Pick<CouponVO, 'validType' | 'validDays' | 'endTime'>) {
  if (coupon.validType === 2 && coupon.validDays) return '领取后' + coupon.validDays + '天有效';
  return coupon.endTime ? '有效期至' + coupon.endTime.slice(0, 10) : '';
}

export function couponCondition(coupon?: Pick<CouponVO, 'minAmount'>) {
  return coupon && Number(coupon.minAmount) > 0 ? '满' + Number(coupon.minAmount) + '元可用' : '无门槛';
}

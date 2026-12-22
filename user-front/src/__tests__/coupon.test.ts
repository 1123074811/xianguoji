import { describe, expect, it } from 'vitest';
import { couponCondition, couponLabel, couponValidity } from '@/utils/coupon';

describe('coupon display', () => {
  it('distinguishes discounts from fixed amounts', () => {
    expect(couponLabel({ type: 2, amount: '0.90' })).toBe('9折');
    expect(couponLabel({ type: 2, amount: '0.85' })).toBe('8.5折');
    expect(couponLabel({ type: 1, amount: '5.00' })).toBe('¥5');
    expect(couponCondition({ minAmount: '39.00' })).toBe('满39元可用');
  });

  it('shows relative validity without an absolute deadline', () => {
    expect(couponValidity({ validType: 2, validDays: 7 })).toBe('领取后7天有效');
    expect(couponValidity({ validType: 1, endTime: '2026-12-31T00:00' })).toBe('有效期至2026-12-31');
  });
});

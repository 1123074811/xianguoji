import { describe, expect, it } from 'vitest';
import { storeStatus } from '../utils/store-hours';

describe('自提点营业时间', () => {
  const now = new Date('2026-12-28T02:00:00Z'); // 北京时间 10:00
  it('缺失或无法解析的时间不推断营业状态', () => {
    expect(storeStatus(undefined, now)).toBe('暂未提供营业时间');
    expect(storeStatus('节假日另行通知', now)).toBe('');
    expect(storeStatus('24:30-26:00', now)).toBe('');
  });
  it('按门店时区计算，含开门时刻、不含闭店时刻', () => {
    expect(storeStatus('10:00-18:00', now)).toBe('营业中');
    expect(storeStatus('8:00 至 10:00', now)).toBe('休息中');
    expect(storeStatus('00:00-24:00', now)).toBe('营业中');
  });
  it('跨午夜的营业区间', () => {
    expect(storeStatus('21:00-02:00', now)).toBe('休息中');
    expect(storeStatus('21:00-02:00', new Date('2026-12-28T17:00:00Z'))).toBe('营业中');
  });
});

const STATUS_MAP: Record<number, { label: string; cls: string }> = {
  0: { label: '待付款', cls: 'bg-slate-100 text-slate-500 border-slate-200' },
  1: { label: '待接单', cls: 'bg-orange-50 text-orange-700 border-orange-200' },
  2: { label: '备货中', cls: 'bg-blue-50 text-blue-700 border-blue-200' },
  3: { label: '配送中', cls: 'bg-green-50 text-green-700 border-green-200' },
  4: { label: '待自提', cls: 'bg-green-50 text-green-700 border-green-200' },
  5: { label: '已完成', cls: 'bg-slate-100 text-slate-500 border-slate-200' },
  7: { label: '退款中', cls: 'bg-purple-50 text-purple-700 border-purple-200' },
  8: { label: '已退款', cls: 'bg-purple-100 text-purple-700 border-purple-300' },
  6: { label: '已取消', cls: 'bg-slate-100 text-slate-600 border-slate-200' },
};

export function statusBadge(s: number) {
  return STATUS_MAP[s] || { label: `状态${s}`, cls: 'bg-slate-100 text-slate-600 border-slate-200' };
}

export const orderTabs: { label: string; value?: number }[] = [
  { label: '全部' },
  ...Object.entries(STATUS_MAP).map(([value, { label }]) => ({ label, value: Number(value) })),
];

export function orderTime(value?: string) {
  return value?.replace('T', ' ').slice(0, 19) || '—';
}

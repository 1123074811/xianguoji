// 使用门店所在的北京时间，不依赖浏览器所在时区。
export function storeStatus(hours?: string, now = new Date()): string {
  if (!hours?.trim()) return '暂未提供营业时间';
  if (/^(24小时|全天)(营业)?$/.test(hours.trim())) return '营业中';
  const match = hours.trim().match(/^(\d{1,2}):(\d{2})\s*[-–—至]\s*(\d{1,2}):(\d{2})$/);
  if (!match) return '';
  const [sh, sm, eh, em] = match.slice(1).map(Number);
  if (sh > 23 || eh > 24 || sm > 59 || em > 59 || (eh === 24 && em !== 0)) return '';
  const start = sh * 60 + sm;
  const end = eh * 60 + em;
  if (start === end) return '';
  const minute = ((now.getUTCHours() + 8) % 24) * 60 + now.getUTCMinutes();
  const open = start < end ? minute >= start && minute < end : minute >= start || minute < end;
  return open ? '营业中' : '休息中';
}

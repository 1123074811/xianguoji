import { API_BASE_URL } from '@/config/env';
import { resolveSeedImage } from '../../../shared/seedImage';

const sameOrigin = import.meta.env.VITE_API_BASE === 'same-origin' && typeof window !== 'undefined';

/**
 * 将后端返回的图片路径转为完整 URL
 * - 同源部署优先使用内置示例图片，其余外链保持原样
 * - 以 /static/ 开头 → 拼接后端 BASE_URL（后端通过 ResourceHandler 提供）
 * - 其他 → 原样返回
 */
export function resolveImageUrl(path: string | undefined | null): string {
  if (!path) return '';
  if (path === '/static/images/logo.png') return '/images/logo.png';
  if (path.startsWith('/static/')) return `${API_BASE_URL}${path}`;
  return resolveSeedImage(path, sameOrigin);
}

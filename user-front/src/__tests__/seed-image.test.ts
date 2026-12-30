import { expect, it } from 'vitest';
import { resolveSeedImage } from '../../../shared/seedImage';

const base = 'https://ojc-xianguoji.oss-cn-beijing.aliyuncs.com/seed/product/';
const kiwi = base + 'kiwi.jpg';

it('serves bundled photos locally only on same-origin deployments', () => {
  expect(resolveSeedImage(kiwi, true)).toBe('/seed/product/kiwi.jpg');
  expect(resolveSeedImage(kiwi, false)).toBe(kiwi);
});

it('preserves uploads, unknown filenames, signed URLs and other domains', () => {
  for (const path of ['/uploads/kiwi.jpg', base + 'future.jpg', kiwi + '?signature=abc', 'https://example.org/seed/product/kiwi.jpg']) {
    expect(resolveSeedImage(path, true)).toBe(path);
  }
});

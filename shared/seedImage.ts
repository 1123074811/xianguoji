// Only the original, unsigned demo images shipped with both Docker frontends.
const source = 'https://ojc-xianguoji.oss-cn-beijing.aliyuncs.com/seed/product/';
const bundled = new Set([
  'apple.jpg', 'blueberry.jpg', 'carrot.jpg', 'cherry-2.jpg', 'cherry.jpg',
  'crab.jpg', 'crepe.jpg', 'duriancake.jpg', 'egg.jpg', 'giftbox.jpg',
  'grape-2.jpg', 'grape-3.jpg', 'grape-d1.jpg', 'grape.jpg', 'kiwi-2.jpg',
  'kiwi.jpg', 'mango.jpg', 'mangodry.jpg', 'mangosteen.jpg', 'nuts.jpg',
  'orange.jpg', 'orangejuice.jpg', 'peach.jpg', 'strawberry-2.jpg', 'strawberry.jpg',
  'tomato.jpg', 'watermelon.jpg',
]);

export function resolveSeedImage(url: string, sameOrigin: boolean): string {
  if (!sameOrigin || !url.startsWith(source)) return url;
  const filename = url.slice(source.length);
  return bundled.has(filename) ? '/seed/product/' + filename : url;
}

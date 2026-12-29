// 仅为原始种子图提供内置美术资源，商家上传图片始终优先。
const fruits=['mango','strawberry','blueberry','orange','peach','cherry'];
export function orchardImage(src?:string) {
  const match=src?.match(/^https:\/\/ojc-xianguoji\.oss-cn-beijing\.aliyuncs\.com\/seed\/product\/([a-z]+)\.jpg$/);
  if(!match)return null;
  const i=fruits.indexOf(match[1]);
  return i<0?null:{backgroundPosition:(i%3)*50+'% '+(i>2?100:0)+'%',
    backgroundColor:['#ffe9a6','#ffd9d5','#d9e6fe','#ffe4bb','#ffdcd5','#f4d9df'][i]};
}

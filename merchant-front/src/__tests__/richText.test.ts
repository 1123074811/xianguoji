// @vitest-environment jsdom
import { it, expect } from 'vitest'
import { cleanDescription } from '@/utils/richText'

it('保留商品排版，移除表单、内联样式及自定义属性', () => {
  expect(cleanDescription('<p style="color:red" data-demo="1"><strong>鲜果</strong></p><form>备注</form>'))
    .toBe('<p><strong>鲜果</strong></p>备注')
})
it('保留站内图片及 HTTPS 链接', () => {
  const html = '<img src="/static/fruit.png"><a href="https://example.org/">详情</a>'
  expect(cleanDescription(html)).toBe(html)
})

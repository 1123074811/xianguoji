import { describe, expect, it } from 'vitest'
import { checkoutSource, directPath, initialSku } from '@/utils/purchase'
import type { SkuVO } from '@/api/types/catalog'

describe('购买来源', () => {
  it('同款直接购买不带购物袋编号', () => {
    expect(directPath(3, 2)).toBe('/pagesB/checkout/index?skuId=3&quantity=2')
    expect(checkoutSource({ skuId:'3',quantity:'2' })).toEqual({directBuy:{skuId:3,quantity:2}})
    expect(checkoutSource({ cartItemIds:'5,6' })).toEqual({cartItemIds:[5,6]})
  })
  it('不把损坏的直购链接解释为购物袋全选', () => {
    for (const quantity of ['0','1.1','10000','']) {
      expect(() => checkoutSource({skuId:'2',quantity})).toThrow()
    }
    expect(() => checkoutSource({skuId:'2',quantity:'1',cartItemIds:'1'})).toThrow()
    expect(() => checkoutSource({cartItemIds:'0,1'})).toThrow()
  })
  it('首选有货默认规格，显式选中缺货规格仍可查看提醒', () => {
    const rows = [{id:1,isDefault:1,stock:0},{id:2,stock:3}] as SkuVO[]
    expect(initialSku(rows)?.id).toBe(2)
    expect(initialSku(rows,1)?.stock).toBe(0)
    expect(initialSku(rows.slice(0,1))).toBeUndefined()
    rows[0].stock=1
    expect(initialSku(rows)?.id).toBe(1)
  })
})

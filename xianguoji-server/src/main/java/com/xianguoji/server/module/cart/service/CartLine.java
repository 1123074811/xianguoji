package com.xianguoji.server.module.cart.service;

import com.xianguoji.server.common.exception.BizException;
import com.xianguoji.server.common.result.ResultCode;
import com.xianguoji.server.module.cart.entity.CartItem;
import com.xianguoji.server.module.catalog.entity.Product;
import com.xianguoji.server.module.catalog.entity.ProductSku;
import com.xianguoji.server.module.catalog.mapper.ProductMapper;
import com.xianguoji.server.module.catalog.mapper.ProductSkuMapper;

import java.util.HashMap;
import java.util.List;

/** 按购物袋原顺序关联实时商品和规格。失效的行保留给买家移除。 */
public record CartLine(CartItem item, ProductSku sku, Product product) {
    public static List<CartLine> load(List<CartItem> items, ProductSkuMapper skuMapper, ProductMapper productMapper) {
        if (items.isEmpty()) return List.of();
        var skus = new HashMap<Long, ProductSku>();
        var products = new HashMap<Long, Product>();
        skuMapper.selectBatchIds(items.stream().map(CartItem::getSkuId).distinct().toList())
                .forEach(s -> skus.put(s.getId(), s));
        productMapper.selectBatchIds(items.stream().map(CartItem::getProductId).distinct().toList())
                .forEach(p -> products.put(p.getId(), p));
        return items.stream().map(i -> new CartLine(i, skus.get(i.getSkuId()), products.get(i.getProductId()))).toList();
    }

    public boolean available() {
        return product != null && sku != null && Integer.valueOf(1).equals(sku.getStatus())
                && product.getId().equals(sku.getProductId()) && Integer.valueOf(1).equals(product.getStatus());
    }

    public void requireAvailable(int quantity) {
        if (!available()) throw new BizException(ResultCode.PRODUCT_OFF_SHELF);
        if (sku.getStock() < quantity) throw new BizException(ResultCode.STOCK_NOT_ENOUGH);
    }
}
